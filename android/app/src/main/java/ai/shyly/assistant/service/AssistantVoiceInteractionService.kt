package ai.shyly.assistant.service

import android.service.voice.VoiceInteractionService

/**
 * Entry point that lets the user pick SHYLY AI as the device's default
 * digital assistant (Settings > Apps > Default apps > Digital assistant app).
 *
 * This service itself does no work beyond existing: the system binds to it
 * when SHYLY is the selected assistant and asks [AssistantSessionService]
 * for a session whenever the assist gesture/button is used. No wake-word
 * detection is claimed or performed here.
 */
class AssistantVoiceInteractionService : VoiceInteractionService() {

    @Volatile
    var isReady: Boolean = false
        private set

    override fun onReady() {
        super.onReady()
        isReady = true
    }

    override fun onShutdown() {
        isReady = false
        super.onShutdown()
    }
}
