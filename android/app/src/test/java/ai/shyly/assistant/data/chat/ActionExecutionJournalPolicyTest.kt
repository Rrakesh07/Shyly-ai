package ai.shyly.assistant.data.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure restoration policy (Room-free): a turn whose journal contains any
 * may-have-run row is never offered an automatic retry. This is the decision
 * applied after process death, when only the durable rows remain.
 */
class ActionExecutionJournalPolicyTest {

    private fun record(status: String) = ActionExecutionRecord(
        id = "journal_1",
        callId = "call_1",
        conversationId = "conv_1",
        turnMessageId = "turn_1",
        toolName = "do_thing",
        argumentsJson = "{}",
        status = status,
    )

    @Test
    fun noJournalRowsMeansRetryAllowedByJournal() {
        assertTrue(ActionRestorationPolicy.mayRetry(emptyList()))
    }

    @Test
    fun startedOnlyRowBlocksRetry() {
        // Interruption after STARTED, before/during execution.
        assertFalse(ActionRestorationPolicy.mayRetry(listOf(record(ActionExecutionStatus.STARTED))))
    }

    @Test
    fun timeoutRowBlocksRetry() {
        assertFalse(ActionRestorationPolicy.mayRetry(listOf(record(ActionExecutionStatus.TIMEOUT))))
    }

    @Test
    fun cancelledRowBlocksRetry() {
        assertFalse(ActionRestorationPolicy.mayRetry(listOf(record(ActionExecutionStatus.CANCELLED))))
    }

    @Test
    fun completedAndFailedRowsBlockRetry() {
        assertFalse(ActionRestorationPolicy.mayRetry(listOf(record(ActionExecutionStatus.COMPLETED))))
        assertFalse(ActionRestorationPolicy.mayRetry(listOf(record(ActionExecutionStatus.FAILED))))
    }

    @Test
    fun mayHaveRunCoversEveryPersistedStatus() {
        for (status in listOf("STARTED", "COMPLETED", "FAILED", "TIMEOUT", "CANCELLED")) {
            assertTrue(status, ActionExecutionStatus.mayHaveRun(status))
        }
        assertFalse(ActionExecutionStatus.mayHaveRun("NOT_STARTED"))
        // Unknown statuses are treated conservatively: they may describe a row
        // written by a newer version whose outcome is uncertain.
        assertTrue(ActionExecutionStatus.mayHaveRun("BOGUS"))
    }

    @Test
    fun unknownStatusBlocksRetryConservatively() {
        assertFalse(ActionRestorationPolicy.mayRetry(listOf(record("FUTURE_STATUS"))))
    }

    @Test
    fun onlyOldTerminalReadOnlyRowsArePruned() {
        val now = 100L * 24 * 60 * 60 * 1000
        val old = now - JournalRetentionPolicy.READ_ONLY_RETENTION_MS - 1
        val recent = now - 1000
        assertTrue(JournalRetentionPolicy.shouldPrune("get_weather", "COMPLETED", old, now))
        assertTrue(JournalRetentionPolicy.shouldPrune("translate_text", "FAILED", old, now))
        assertTrue(JournalRetentionPolicy.shouldPrune("web_search", "COMPLETED", old, now))
        // Recent read-only rows stay.
        assertFalse(JournalRetentionPolicy.shouldPrune("get_weather", "COMPLETED", recent, now))
        // Uncertain rows are never pruned by age.
        assertFalse(JournalRetentionPolicy.shouldPrune("get_weather", "STARTED", old, now))
        assertFalse(JournalRetentionPolicy.shouldPrune("get_weather", "TIMEOUT", old, now))
        // Side-effecting rows are the no-repeat record: never age-pruned.
        assertFalse(JournalRetentionPolicy.shouldPrune("set_alarm", "COMPLETED", old, now))
        assertFalse(JournalRetentionPolicy.shouldPrune("launch_app", "FAILED", old, now))
    }
}
