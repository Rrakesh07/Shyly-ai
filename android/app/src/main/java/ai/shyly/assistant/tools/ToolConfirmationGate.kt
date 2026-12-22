package ai.shyly.assistant.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Shared confirmation timing used by both the tool pipeline and the voice
 * layer. A prompt gets one 300-second decision window; 600 seconds is the
 * absolute safety cap for keeping a voice deadline suspended.
 */
internal object ToolConfirmationDeadlines {
    const val DECISION_WINDOW_MS: Long = 300_000L
    const val HARD_CAP_MS: Long = 600_000L
}

/** Immutable UI snapshot of one pending confirmation request. */
internal data class PendingToolConfirmation(
    val id: Long,
    val request: ToolConfirmationRequest,
)

/**
 * Coordinates a single live confirmation prompt between the tool pipeline and
 * the UI. Decisions are checked against the request id, consumed exactly once,
 * and never inferred: an unknown, duplicate, superseded or invalidated prompt
 * resolves false (deny), and cancellation clears the prompt without approval.
 */
internal class ToolConfirmationCoordinator {
    private val lock = Any()
    private var nextId = 0L
    private var pending: Pending? = null

    private data class Pending(
        val prompt: PendingToolConfirmation,
        val decision: CompletableDeferred<Boolean>,
    )

    /**
     * Starts a new prompt. If an older prompt is somehow still pending it is
     * resolved false before being replaced, so only the new id can be approved.
     */
    fun begin(request: ToolConfirmationRequest): PendingToolConfirmation {
        var superseded: CompletableDeferred<Boolean>? = null
        val prompt = synchronized(lock) {
            superseded = pending?.decision
            val id = ++nextId
            PendingToolConfirmation(id, request).also {
                pending = Pending(it, CompletableDeferred())
            }
        }
        superseded?.complete(false)
        return prompt
    }

    /**
     * Suspends until this exact prompt is approved or denied. A missing or
     * superseded prompt resolves false. Cancellation removes the prompt (if it
     * is still current) and propagates; it can never become approval.
     */
    suspend fun awaitDecision(promptId: Long): Boolean {
        val decision = synchronized(lock) {
            val current = pending
            if (current == null || current.prompt.id != promptId) return false
            current.decision
        }
        return try {
            decision.await()
        } catch (cancelled: CancellationException) {
            clearIfCurrent(promptId)
            throw cancelled
        }
    }

    fun approve(promptId: Long): Boolean = resolve(promptId, approved = true)

    fun deny(promptId: Long): Boolean = resolve(promptId, approved = false)

    /** Fail-closed shutdown: resolves a pending prompt false and removes it. */
    fun invalidatePending(): Boolean {
        val current = synchronized(lock) {
            val current = pending ?: return false
            pending = null
            current
        }
        current.decision.complete(false)
        return true
    }

    /** Clears [promptId] only if it is still the active prompt. */
    fun clearIfCurrent(promptId: Long): Boolean {
        val current = synchronized(lock) {
            val current = pending ?: return false
            if (current.prompt.id != promptId) return false
            pending = null
            current
        }
        current.decision.complete(false)
        return true
    }

    fun currentPrompt(): PendingToolConfirmation? = synchronized(lock) { pending?.prompt }

    private fun resolve(promptId: Long, approved: Boolean): Boolean {
        val current = synchronized(lock) {
            val current = pending ?: return false
            if (current.prompt.id != promptId) return false
            pending = null
            current
        }
        current.decision.complete(approved)
        return true
    }
}
