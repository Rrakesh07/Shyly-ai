package ai.shyly.assistant.service

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import ai.shyly.assistant.MainActivity
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Creates the assist session. The session is deliberately thin: it opens
 * [MainActivity] as an overlay-style launch (extra [EXTRA_OVERLAY] = true so
 * the UI can present the assistant surface) and immediately finishes, rather
 * than rendering its own window. All voice/UI logic stays in the activity.
 */
class AssistantSessionService : VoiceInteractionSessionService() {

    override fun onNewSession(args: Bundle?): VoiceInteractionSession =
        AssistantSession(this)

    private class AssistantSession(context: Context) : VoiceInteractionSession(context) {

        private val launched = AtomicBoolean(false)

        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            launchAssistant()
        }

        // AssistStructure/AssistContent carry screen content. SHYLY does
        // not read them; the user asked for an assistant, not scraping.
        // The AtomicBoolean guard makes double callbacks launch only once.
        override fun onHandleAssist(
            data: Bundle?,
            structure: AssistStructure?,
            content: AssistContent?,
        ) {
            launchAssistant()
        }

        private fun launchAssistant() {
            if (!launched.compareAndSet(false, true)) return
            val intent = Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_OVERLAY, true)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            runCatching { context.startActivity(intent) }
            finish()
        }
    }

    companion object {
        /** Boolean extra read by MainActivity to show the assistant overlay UI. */
        const val EXTRA_OVERLAY = "shyly_overlay"
    }
}
