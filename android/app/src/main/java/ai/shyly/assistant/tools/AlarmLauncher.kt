package ai.shyly.assistant.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock

internal interface AlarmLauncher {
    sealed interface AlarmResult {
        /** Android accepted the startActivity request (clock UI opened/request accepted). */
        data class Accepted(val hour: Int, val minute: Int, val label: String?) : AlarmResult
        data class NotFound(val reason: String = "No clock application is available to set an alarm.") : AlarmResult
        data class Failed(val reason: String) : AlarmResult
    }

    fun canOpen(): Boolean
    fun open(hour: Int, minute: Int, label: String?): AlarmResult
}

/** Real Android implementation using AlarmClock.ACTION_SET_ALARM. */
internal class AndroidAlarmLauncher(private val context: Context) : AlarmLauncher {
    override fun canOpen(): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        return intent.resolveActivity(context.packageManager) != null
    }

    override fun open(hour: Int, minute: Int, label: String?): AlarmLauncher.AlarmResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            if (!label.isNullOrBlank()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return AlarmLauncher.AlarmResult.NotFound()
        }
        return try {
            context.startActivity(intent)
            AlarmLauncher.AlarmResult.Accepted(hour, minute, label?.takeIf { it.isNotBlank() })
        } catch (_: ActivityNotFoundException) {
            AlarmLauncher.AlarmResult.NotFound()
        } catch (_: SecurityException) {
            AlarmLauncher.AlarmResult.Failed("The alarm could not be created because permission was denied.")
        } catch (_: Exception) {
            AlarmLauncher.AlarmResult.Failed("The alarm could not be created.")
        }
    }
}
