package ai.shyly.assistant.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility service used ONLY for system global actions (back, home,
 * recents, notifications, quick settings, lock screen) when the user
 * explicitly asks SHYLY to perform them.
 *
 * Privacy contract, mirrored in res/xml/accessibility_service_config.xml:
 * `canRetrieveWindowContent=false`, and [onAccessibilityEvent] deliberately
 * ignores every event. This service never reads screen content, text,
 * passwords, or other apps' windows.
 *
 * The user must enable it manually in Settings > Accessibility > Installed
 * apps > SHYLY AI. Until then every action helper returns false.
 */
class ShylyAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally ignored: global actions only, no content reading.
    }

    override fun onInterrupt() {
        // Nothing to interrupt; no feedback is produced.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: ShylyAccessibilityService? = null

        /** True while the system has this service bound and connected. */
        fun isConnected(): Boolean = instance != null

        /**
         * True if the user has enabled SHYLY in Accessibility settings,
         * whether or not the service process is currently connected.
         */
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

        /** Locking needs API 28+; returns false on older devices. */
        fun lockScreen(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            } else {
                false
            }

        private fun perform(action: Int): Boolean =
            runCatching { instance?.performGlobalAction(action) ?: false }
                .getOrDefault(false)
    }
}
