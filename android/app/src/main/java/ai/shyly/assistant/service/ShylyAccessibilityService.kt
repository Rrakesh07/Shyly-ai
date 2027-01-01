package ai.shyly.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import ai.shyly.assistant.agent.AgentRuntime
import ai.shyly.assistant.agent.AgentSafety
import ai.shyly.assistant.agent.ScreenSnapshot
import kotlin.math.max
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.view.Display
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Shyly Agent Hands (5.0, vision + OCR fallback). Opt-in only: the user enables this service in
 * Settings > Accessibility and turns Agent Hands on in Shyly settings.
 *
 * It reads the visible window tree only to find/tap/type what the user
 * asked for, verifies after acting, and refuses banking/payment/password
 * screens (see AgentSafety). Password fields are never read or typed into.
 * A floating Stop pill is shown while a task runs.
 */
class ShylyAccessibilityService : AccessibilityService() {

    private var stopPill: View? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No passive collection: the tree is read only during a user task.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        hideStopPill()
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideStopPill()
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ snapshot

    internal fun snapshot(): ScreenSnapshot {
        val root = rootInActiveWindow ?: return ScreenSnapshot(null, emptyList())
        val texts = mutableListOf<String>()
        collectTexts(root, texts, depth = 0)
        return ScreenSnapshot(root.packageName?.toString(), texts.distinct().take(120))
    }

    private fun collectTexts(node: AccessibilityNodeInfo, out: MutableList<String>, depth: Int) {
        if (depth > 14 || out.size > 160) return
        if (!node.isPassword) {
            node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
            node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectTexts(it, out, depth + 1) }
        }
    }

    private fun allNodes(): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 14 || out.size > 400) return
            out.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return out
    }

    // ------------------------------------------------- indexed elements (5.1)
    // Rakesh's Agent design: read_screen lists items with index numbers,
    // tap/type_text act on an index. Elements are re-collected on every
    // read; the cached bounds+label are used only until the next read.

    internal data class IndexedElement(
        val index: Int,
        val label: String,
        val kind: String,
        val centerX: Int,
        val centerY: Int,
        val editable: Boolean,
    )

    @Volatile
    private var lastIndexed: List<IndexedElement> = emptyList()

    /** Visible labelled / clickable / editable elements, numbered. */
    internal fun indexedElements(): List<IndexedElement> {
        if (safetyBlock() != null) {
            lastIndexed = emptyList()
            return emptyList()
        }
        val out = mutableListOf<IndexedElement>()
        for (node in allNodes()) {
            if (out.size >= 80) break
            if (node.isPassword) continue
            val text = label(node)
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            if (bounds.isEmpty || bounds.width() <= 0 || bounds.height() <= 0) continue
            val interesting = text.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable
            if (!interesting) continue
            val kind = when {
                node.isEditable -> "input"
                node.isScrollable -> "scrollable"
                node.isClickable -> "button"
                else -> "text"
            }
            out += IndexedElement(
                index = out.size,
                label = text.take(90),
                kind = kind,
                centerX = bounds.centerX(),
                centerY = bounds.centerY(),
                editable = node.isEditable,
            )
        }
        // De-duplicate identical label+centre rows (parent/child mirrors).
        val deduped = out.distinctBy { it.label.lowercase() + "@" + it.centerX + "," + it.centerY }
            .mapIndexed { i, e -> e.copy(index = i) }
        lastIndexed = deduped
        return deduped
    }

    internal fun labelAt(index: Int): String =
        lastIndexed.firstOrNull { it.index == index }?.label.orEmpty()

    internal fun tapIndex(index: Int): Boolean {
        if (safetyBlock() != null) return false
        val element = lastIndexed.firstOrNull { it.index == index } ?: return false
        // Prefer a fresh node tap by label; fall back to the cached centre.
        if (element.label.isNotBlank() && tapText(element.label)) return true
        return gestureTap(element.centerX.toFloat(), element.centerY.toFloat(), 90L)
    }

    internal fun typeAtIndex(index: Int, text: String): Boolean {
        if (safetyBlock() != null) return false
        val element = lastIndexed.firstOrNull { it.index == index } ?: return false
        if (!element.editable) return false
        gestureTap(element.centerX.toFloat(), element.centerY.toFloat(), 90L)
        return typeText(text)
    }

    internal fun isBlockedNow(): Boolean = safetyBlock() != null

    private fun safetyBlock(): String? {
        val snap = snapshot()
        return AgentSafety.blockReason(snap.packageName, snap.texts)
    }

    private fun label(node: AccessibilityNodeInfo): String =
        (node.text?.toString() ?: node.contentDescription?.toString() ?: "").trim()

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(6) {
            val c = current ?: return null
            if (c.isClickable && c.isEnabled) return c
            current = c.parent
        }
        return null
    }

    // -------------------------------------------------------------- actions

    /** Tap the best node whose text/content-desc matches [text]. */
    internal fun tapText(text: String, longPress: Boolean = false): Boolean {
        if (safetyBlock() != null) return false
        val query = text.lowercase().trim()
        val candidates = allNodes().filter { !it.isPassword && label(it).isNotEmpty() }
        val match = candidates.firstOrNull { label(it).equals(text, ignoreCase = true) }
            ?: candidates.firstOrNull { label(it).lowercase().contains(query) }
            ?: return false
        val target = clickableAncestor(match) ?: match
        val action = if (longPress) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (target.performAction(action)) return true
        val bounds = Rect().also { target.getBoundsInScreen(it) }
        if (bounds.isEmpty) return false
        return gestureTap(bounds.centerX().toFloat(), bounds.centerY().toFloat(), if (longPress) 650L else 90L)
    }

    /** Tap first large clickable result (video row) below the search header. */
    internal fun tapFirstResult(): Boolean {
        if (safetyBlock() != null) return false
        val skip = listOf("search", "home", "shorts", "subscriptions", "library", "you", "sign in")
        val height = resources.displayMetrics.heightPixels
        val candidates = allNodes().filter { node ->
            if (!node.isClickable || !node.isEnabled || node.isPassword) return@filter false
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            val text = label(node).lowercase()
            bounds.top > height / 6 && bounds.width() > resources.displayMetrics.widthPixels / 2 &&
                bounds.height() > 90 && skip.none { text == it }
        }.sortedBy { Rect().also { r -> it.getBoundsInScreen(r) }.top }
        val target = candidates.firstOrNull() ?: return false
        if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val bounds = Rect().also { target.getBoundsInScreen(it) }
        return gestureTap(bounds.centerX().toFloat(), bounds.centerY().toFloat(), 90L)
    }

    /** Type into the focused / first editable non-password field. */
    internal fun typeText(text: String): Boolean {
        if (safetyBlock() != null) return false
        val field = allNodes().firstOrNull { it.isEditable && !it.isPassword && it.isFocused }
            ?: allNodes().firstOrNull { it.isEditable && !it.isPassword }
            ?: return false
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    internal fun scroll(down: Boolean): Boolean {
        if (safetyBlock() != null) return false
        val scrollable = allNodes().firstOrNull { it.isScrollable }
        if (scrollable != null) {
            val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (scrollable.performAction(action)) return true
        }
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        return if (down) gestureSwipe(x, m.heightPixels * 0.75f, x, m.heightPixels * 0.3f)
        else gestureSwipe(x, m.heightPixels * 0.3f, x, m.heightPixels * 0.75f)
    }

    internal fun swipe(direction: String): Boolean {
        if (safetyBlock() != null) return false
        val m = resources.displayMetrics
        val cx = m.widthPixels / 2f; val cy = m.heightPixels / 2f
        return when (direction.lowercase()) {
            "left" -> gestureSwipe(m.widthPixels * 0.85f, cy, m.widthPixels * 0.15f, cy)
            "right" -> gestureSwipe(m.widthPixels * 0.15f, cy, m.widthPixels * 0.85f, cy)
            "up" -> gestureSwipe(cx, m.heightPixels * 0.8f, cx, m.heightPixels * 0.25f)
            else -> gestureSwipe(cx, m.heightPixels * 0.25f, cx, m.heightPixels * 0.8f)
        }
    }

    private fun gestureTap(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, max(50L, durationMs)))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    private fun gestureSwipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320L))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    /** Tap an exact screen point (OCR/vision element centre). Safety-gated. */
    internal fun tapPoint(x: Int, y: Int, longPress: Boolean = false): Boolean {
        if (safetyBlock() != null) return false
        if (x < 0 || y < 0) return false
        return gestureTap(x.toFloat(), y.toFloat(), if (longPress) 650L else 90L)
    }

    /**
     * Screenshot for on-device OCR (Android 11+ accessibility API).
     * The bitmap never leaves the phone. Null when unavailable/blocked.
     */
    internal suspend fun screenshotBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (safetyBlock() != null) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    Executors.newSingleThreadExecutor(),
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val buffer: HardwareBuffer = result.hardwareBuffer
                            val bitmap = runCatching {
                                Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                    ?.copy(Bitmap.Config.ARGB_8888, false)
                            }.getOrNull()
                            runCatching { buffer.close() }
                            if (cont.isActive) cont.resume(bitmap)
                        }
                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    // ------------------------------------------------------------- stop pill

    internal fun showStopPill() {
        if (stopPill != null) return
        runCatching {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val pill = TextView(this).apply {
                text = "✦ SHYLY  ·  ■ Stop"
                textSize = 15f
                setTextColor(0xFFFFFFFF.toInt())
                setPadding(44, 26, 44, 26)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 60f
                    setColor(0xE60B1226.toInt())
                    setStroke(3, 0xFF35E0FF.toInt())
                }
                setOnClickListener { ai.shyly.assistant.agent.PhoneControlService.requestStopFromPill() }
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 90
            }
            wm.addView(pill, params)
            stopPill = pill
        }
    }

    internal fun hideStopPill() {
        val pill = stopPill ?: return
        stopPill = null
        runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(pill) }
    }

    companion object {
        @Volatile
        private var instance: ShylyAccessibilityService? = null

        fun isConnected(): Boolean = instance != null
        fun service(): ShylyAccessibilityService? = instance

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                )
            }.getOrNull() ?: return false
            val expected = ComponentName(context, ShylyAccessibilityService::class.java)
            return enabled.split(':').any { entry ->
                val component = ComponentName.unflattenFromString(entry) ?: return@any false
                component.packageName == expected.packageName &&
                    (component.className == expected.className ||
                        component.className == ".service.ShylyAccessibilityService" ||
                        component.className.endsWith(".ShylyAccessibilityService"))
            }
        }

        fun back(): Boolean = perform(AccessibilityService.GLOBAL_ACTION_BACK)
        fun home(): Boolean = perform(AccessibilityService.GLOBAL_ACTION_HOME)
        fun recents(): Boolean = perform(AccessibilityService.GLOBAL_ACTION_RECENTS)
        fun notifications(): Boolean = perform(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        fun quickSettings(): Boolean = perform(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
        fun lockScreen(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            } else false

        private fun perform(action: Int): Boolean =
            runCatching { instance?.performGlobalAction(action) ?: false }.getOrDefault(false)
    }
}
