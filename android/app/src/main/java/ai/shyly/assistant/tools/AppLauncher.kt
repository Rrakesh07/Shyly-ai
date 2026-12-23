package ai.shyly.assistant.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/**
 * Abstraction over Android app launching so the tool can be unit-tested
 * without a real Android framework. Production uses [AndroidAppLauncher].
 */
internal interface AppLauncher {
    /** Result of attempting to launch an app by package name. */
    sealed interface LaunchResult {
        /** Android accepted the launch request (startActivity did not throw). */
        data class Accepted(val packageName: String) : LaunchResult

        /** The package is not installed or has no launchable main activity. */
        data class NotFound(val packageName: String) : LaunchResult

        /** The launch intent existed but Android refused to start it. */
        data class Failed(val packageName: String, val reason: String) : LaunchResult
    }

    fun launch(packageName: String): LaunchResult

    /** Display label for confirmation UI, or null if it cannot be resolved. */
    fun appLabel(packageName: String): String? = null
}

/** Real Android implementation. Must only be called from the tool execution path. */
internal class AndroidAppLauncher(private val context: Context) : AppLauncher {
    override fun appLabel(packageName: String): String? = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            .trim().takeIf { it.isNotBlank() }
    }.getOrNull()

    override fun launch(packageName: String): AppLauncher.LaunchResult {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return AppLauncher.LaunchResult.NotFound(packageName)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            AppLauncher.LaunchResult.Accepted(packageName)
        } catch (_: ActivityNotFoundException) {
            AppLauncher.LaunchResult.NotFound(packageName)
        } catch (_: SecurityException) {
            AppLauncher.LaunchResult.Failed(packageName, "The app could not be launched because permission was denied.")
        } catch (_: Exception) {
            AppLauncher.LaunchResult.Failed(packageName, "The app could not be launched.")
        }
    }
}
