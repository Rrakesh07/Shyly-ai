package ai.shyly.assistant.assistant

import ai.shyly.assistant.Status

/**
 * Retry is only safe for a turn that never ran a device action. Re-sending a
 * prompt after an action could repeat a real side effect, so those turns are
 * never offered an automatic retry.
 */
internal object TurnRetryPolicy {
    fun canRetry(status: Status, previousRole: String?, actionAlreadyRan: Boolean): Boolean =
        status == Status.INTERRUPTED && previousRole == "user" && !actionAlreadyRan

    /**
     * What stop() may do to the last visible row. Stopping while idle must not
     * rewrite completed history; stopping after an action ran must not offer a
     * retry that could repeat the side effect.
     */
    fun stopDisposition(wasRunning: Boolean, actionAlreadyRan: Boolean): StopDisposition = when {
        !wasRunning -> StopDisposition.LEAVE_UNCHANGED
        actionAlreadyRan -> StopDisposition.COMPLETE_WITH_ACTION_NOTE
        else -> StopDisposition.INTERRUPT
    }
}

internal enum class StopDisposition {
    LEAVE_UNCHANGED,
    INTERRUPT,
    COMPLETE_WITH_ACTION_NOTE,
}
