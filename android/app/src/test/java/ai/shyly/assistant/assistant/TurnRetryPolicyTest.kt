package ai.shyly.assistant.assistant

import ai.shyly.assistant.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnRetryPolicyTest {
    @Test
    fun ordinaryInterruptedTurnsMayRetry() {
        assertTrue(TurnRetryPolicy.canRetry(Status.INTERRUPTED, "user", actionAlreadyRan = false))
    }

    @Test
    fun completedStreamingOrNonUserTurnsDoNotRetry() {
        assertFalse(TurnRetryPolicy.canRetry(Status.COMPLETE, "user", actionAlreadyRan = false))
        assertFalse(TurnRetryPolicy.canRetry(Status.STREAMING, "user", actionAlreadyRan = false))
        assertFalse(TurnRetryPolicy.canRetry(Status.INTERRUPTED, "assistant", actionAlreadyRan = false))
        assertFalse(TurnRetryPolicy.canRetry(Status.INTERRUPTED, null, actionAlreadyRan = false))
    }

    @Test
    fun turnsThatRanAnActionNeverRetry() {
        assertFalse(TurnRetryPolicy.canRetry(Status.INTERRUPTED, "user", actionAlreadyRan = true))
    }

    @Test
    fun stoppingWhileIdleNeverRewritesHistory() {
        assertEquals(StopDisposition.LEAVE_UNCHANGED, TurnRetryPolicy.stopDisposition(false, false))
        assertEquals(StopDisposition.LEAVE_UNCHANGED, TurnRetryPolicy.stopDisposition(false, true))
    }

    @Test
    fun stoppingARunningTurnIsInterruptedOrACompletedActionNote() {
        assertEquals(StopDisposition.INTERRUPT, TurnRetryPolicy.stopDisposition(true, false))
        assertEquals(StopDisposition.COMPLETE_WITH_ACTION_NOTE, TurnRetryPolicy.stopDisposition(true, true))
    }
}
