package ai.shyly.assistant.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Abstraction over Android URL opening so the tool can be unit-tested
 * without a real Android framework. Production uses [AndroidUrlOpener].
 */
internal interface UrlOpener {
    sealed interface OpenResult {
        /** Android accepted the startActivity request. */
        data class Accepted(val url: String) : OpenResult

        /** No app can handle the intent. */
        data class NotFound(val url: String) : OpenResult

        /** The intent could not be launched. */
        data class Failed(val url: String, val reason: String) : OpenResult
    }

    /** Returns true if there is an activity that can handle this URL. */
    fun canOpen(url: String): Boolean

    /** Attempts to open the URL. Caller must validate the URL first. */
    fun open(url: String): OpenResult
}

/** Real Android implementation. Must only be called from the tool execution path. */
internal class AndroidUrlOpener(private val context: Context) : UrlOpener {
    override fun canOpen(url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        return intent.resolveActivity(context.packageManager) != null
    }

    override fun open(url: String): UrlOpener.OpenResult {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return UrlOpener.OpenResult.NotFound(url)
        }
        return try {
            context.startActivity(intent)
            UrlOpener.OpenResult.Accepted(url)
        } catch (_: ActivityNotFoundException) {
            UrlOpener.OpenResult.NotFound(url)
        } catch (_: SecurityException) {
            UrlOpener.OpenResult.Failed(url, "The website could not be opened because permission was denied.")
        } catch (_: Exception) {
            UrlOpener.OpenResult.Failed(url, "The website could not be opened.")
        }
    }
}
