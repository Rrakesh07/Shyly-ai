package ai.shyly.assistant.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

internal interface DialerLauncher {
    sealed interface DialResult {
        data class Accepted(val number: String) : DialResult
        data class NotFound(val number: String) : DialResult
        data class Failed(val number: String, val reason: String) : DialResult
    }
    fun canOpen(number: String): Boolean
    fun open(number: String): DialResult
}

/** Real Android implementation using ACTION_DIAL (never ACTION_CALL). */
internal class AndroidDialerLauncher(private val context: Context) : DialerLauncher {
    override fun canOpen(number: String): Boolean {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
        return intent.resolveActivity(context.packageManager) != null
    }

    override fun open(number: String): DialerLauncher.DialResult {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return DialerLauncher.DialResult.NotFound(number)
        }
        return try {
            context.startActivity(intent)
            DialerLauncher.DialResult.Accepted(number)
        } catch (_: ActivityNotFoundException) {
            DialerLauncher.DialResult.NotFound(number)
        } catch (_: SecurityException) {
            DialerLauncher.DialResult.Failed(number, "The dialer could not be opened because permission was denied.")
        } catch (_: Exception) {
            DialerLauncher.DialResult.Failed(number, "The dialer could not be opened.")
        }
    }
}
