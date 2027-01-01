package ai.shyly.assistant.agent

import ai.shyly.assistant.service.ShylyAccessibilityService

/**
 * PhoneControlService (SHYLY AI 5.1) — Rakesh's Agent design, adapted.
 *
 * His pasted code expected a `PhoneControlService.instance` with
 * readScreen/labelAt/tap/type/scroll/press/confirm/isBlocked/showStop.
 * Shyly already has the real accessibility engine
 * ([ShylyAccessibilityService], Agent Hands 4.0/5.0), so this object is
 * the bridge: same surface, Shyly safety underneath. Banking, payment,
 * password and OTP screens stay blocked; risky taps ask first through
 * the confirmation handler ChatModel registers (Shyly premium UI).
 */
internal object PhoneControlService {

    /** Set by ChatModel while an agent turn runs; cleared after. */
    @Volatile
    var confirmHandler: (suspend (label: String, details: String) -> Boolean)? = null

    @Volatile
    private var stopHandler: (() -> Unit)? = null

    val instance: PhoneControlService?
        get() = if (ShylyAccessibilityService.isConnected()) this else null

    fun isConnected(): Boolean = ShylyAccessibilityService.isConnected()

    /** Indexed screen listing for the LLM: "[0] button: Search" lines. */
    fun readScreen(): String {
        val service = ShylyAccessibilityService.service()
            ?: return "Phone control is off. Ask the user to enable Agent Hands."
        if (service.isBlockedNow()) {
            return "Blocked: banking, payment, password or code screen. The user must do this themselves."
        }
        val elements = service.indexedElements()
        if (elements.isEmpty()) return "No readable items on this screen."
        val pkg = service.snapshot().packageName.orEmpty()
        return buildString {
            if (pkg.isNotBlank()) append("App: ").append(pkg).append('\n')
            elements.forEach { e ->
                append('[').append(e.index).append("] ").append(e.kind)
                if (e.label.isNotBlank()) append(": ").append(e.label)
                append('\n')
            }
        }.trim().take(6000)
    }

    fun labelAt(index: Int): String =
        ShylyAccessibilityService.service()?.labelAt(index).orEmpty()

    fun tap(index: Int): Boolean =
        ShylyAccessibilityService.service()?.tapIndex(index) ?: false

    fun type(index: Int, text: String): Boolean =
        ShylyAccessibilityService.service()?.typeAtIndex(index, text) ?: false

    fun longPress(index: Int): Boolean =
        ShylyAccessibilityService.service()?.longPressIndex(index) ?: false

    fun swipe(direction: String): Boolean =
        ShylyAccessibilityService.service()?.swipe(direction) ?: false

    fun scroll(down: Boolean): Boolean =
        ShylyAccessibilityService.service()?.scroll(down) ?: false

    fun press(button: String): Boolean = when (button.lowercase().trim()) {
        "back" -> ShylyAccessibilityService.back()
        "home" -> ShylyAccessibilityService.home()
        "recents" -> ShylyAccessibilityService.recents()
        "notifications" -> ShylyAccessibilityService.notifications()
        "quick_settings", "quick settings" -> ShylyAccessibilityService.quickSettings()
        else -> false
    }

    fun isBlocked(): Boolean =
        ShylyAccessibilityService.service()?.isBlockedNow() ?: true

    /** Ask the user in Shyly UI. No handler registered = deny (fail closed). */
    suspend fun confirm(message: String): Boolean {
        val handler = confirmHandler ?: return false
        return runCatching { handler("Shyly Agent", message) }.getOrDefault(false)
    }

    /** Floating Stop pill while the agent acts; tap = stop the loop. */
    fun showStop(show: Boolean, onStop: (() -> Unit)? = null) {
        val service = ShylyAccessibilityService.service() ?: return
        if (show) {
            stopHandler = onStop
            service.showStopPill()
        } else {
            stopHandler = null
            service.hideStopPill()
        }
    }

    fun requestStopFromPill() {
        AgentRuntime.requestStop()
        stopHandler?.invoke()
    }
}
