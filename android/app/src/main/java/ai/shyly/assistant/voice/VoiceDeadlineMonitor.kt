package ai.shyly.assistant.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Polls [VoiceAssistantController.checkResponseTimeout] while a voice request
 * still has an outstanding deadline. Polling is driven by coroutine delay, not
 * by observable state changes, so a request that stops producing updates still
 * reaches its 120s response timeout, 300s confirmation soft window or 600s
 * confirmation hard cap.
 *
 * The owning screen starts the monitor when a voice turn enters PROCESSING and
 * stops it when that turn ends. [start] is idempotent for an active job, so
 * recomposition or repeated state updates cannot create parallel loops.
 */
internal class VoiceDeadlineMonitor(
    private val controller: VoiceAssistantController,
    private val scope: CoroutineScope,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val nowMs: () -> Long = ::defaultMonotonicMillis,
    private val delayFor: suspend (Long) -> Unit = { delay(it) },
) {
    @Volatile
    private var job: Job? = null
    @Volatile
    private var activeToken: Any? = null

    val isPolling: Boolean
        get() = job?.isActive == true

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        // Monitor if either a response deadline OR a confirmation deadline is active.
        val responseDeadline = controller.hasPendingResponseDeadline
        val confirmationDeadline = controller.isConfirmingWaitActive()
        if (!responseDeadline && !confirmationDeadline) return
        val token = Any()
        activeToken = token
        val launched = scope.launch {
            while (isActive && activeToken === token &&
                (controller.hasPendingResponseDeadline || controller.isConfirmingWaitActive())) {
                controller.checkResponseTimeout(nowMs())
                val responseActive = controller.hasPendingResponseDeadline
                val confirmationActive = controller.isConfirmingWaitActive()
                if (!isActive || activeToken !== token ||
                    (!responseActive && !confirmationActive)
                ) {
                    return@launch
                }
                delayFor(pollIntervalMs)
            }
        }
        if (activeToken === token) {
            job = launched
        } else {
            launched.cancel()
        }
    }

    @Synchronized
    fun stop() {
        activeToken = null
        job?.cancel()
        job = null
    }

    companion object {
        /** Frequent enough for prompt deadlines, cheap enough to leave running. */
        const val DEFAULT_POLL_INTERVAL_MS = 250L
    }
}
