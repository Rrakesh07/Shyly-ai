package ai.shyly.assistant.data.chat

import ai.shyly.assistant.tools.ActionExecutionHandle
import ai.shyly.assistant.tools.ToolCallRequest
import ai.shyly.assistant.tools.ToolOutcomeKind
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionExecutionJournalTest {
    @Test
    fun everyPersistedStatusConservativelyCountsAsMayHaveRun() {
        for (status in listOf(
            ActionExecutionStatus.STARTED,
            ActionExecutionStatus.COMPLETED,
            ActionExecutionStatus.FAILED,
            ActionExecutionStatus.TIMEOUT,
            ActionExecutionStatus.CANCELLED,
        )) {
            assertTrue(status, ActionExecutionStatus.mayHaveRun(status))
        }
    }

    @Test
    fun onlyAnExplicitNotStartedRecordIsTreatedAsSafe() {
        assertFalse(ActionExecutionStatus.mayHaveRun(ActionExecutionStatus.NOT_STARTED))
    }

    @Test
    fun unknownFutureStatusIsTreatedAsMayHaveRun() {
        assertTrue(ActionExecutionStatus.mayHaveRun("SOMETHING_NEW"))
        assertTrue(ActionExecutionStatus.mayHaveRun(""))
    }

    @Test
    fun outcomeKindsMapToStoredStatuses() {
        assertEquals(ActionExecutionStatus.COMPLETED, ActionExecutionStatus.fromOutcome(ToolOutcomeKind.COMPLETED))
        assertEquals(ActionExecutionStatus.FAILED, ActionExecutionStatus.fromOutcome(ToolOutcomeKind.FAILED))
        assertEquals(ActionExecutionStatus.TIMEOUT, ActionExecutionStatus.fromOutcome(ToolOutcomeKind.UNCERTAIN))
        assertEquals(ActionExecutionStatus.CANCELLED, ActionExecutionStatus.fromOutcome(ToolOutcomeKind.CANCELLED))
        assertEquals(ActionExecutionStatus.STARTED, ActionExecutionStatus.fromOutcome(ToolOutcomeKind.NOT_STARTED))
    }

    @Test
    fun restorationAllowsRetryOnlyWhenTheTurnHasNoJournalRows() {
        assertTrue(ActionRestorationPolicy.mayRetry(emptyList()))
        for (status in listOf(
            ActionExecutionStatus.STARTED,
            ActionExecutionStatus.COMPLETED,
            ActionExecutionStatus.FAILED,
            ActionExecutionStatus.TIMEOUT,
            ActionExecutionStatus.CANCELLED,
        )) {
            assertFalse(status, ActionRestorationPolicy.mayRetry(listOf(record(status))))
        }
    }

    @Test
    fun recorderWritesStartedBeforeOutcomeAndPersistsFinalStatus() = runBlocking {
        val dao = FakeDao()
        val recorder = RoomActionExecutionRecorder(dao, { "conversation" }, { "turn" })
        val handle = recorder.recordStarted(call(), "do_thing", """{"value":"x"}""")
        val started = dao.byId(handle.id)!!
        assertEquals(ActionExecutionStatus.STARTED, started.status)
        assertEquals("conversation", started.conversationId)
        assertEquals("turn", started.turnMessageId)

        recorder.recordOutcome(handle, ToolOutcomeKind.COMPLETED, "done")
        val done = dao.byId(handle.id)!!
        assertEquals(ActionExecutionStatus.COMPLETED, done.status)
        assertEquals("done", done.resultMessage)
    }

    @Test
    fun recorderTruncatesStoredArgumentsAndResults() = runBlocking {
        val dao = FakeDao()
        val recorder = RoomActionExecutionRecorder(dao, { "conversation" }, { "turn" })
        val handle = recorder.recordStarted(call(), "do_thing", "x".repeat(RoomActionExecutionRecorder.MAX_ARGUMENTS_JSON_CHARS + 100))
        assertEquals(
            RoomActionExecutionRecorder.MAX_ARGUMENTS_JSON_CHARS,
            dao.byId(handle.id)!!.argumentsJson.length,
        )
        recorder.recordOutcome(handle, ToolOutcomeKind.FAILED, "y".repeat(RoomActionExecutionRecorder.MAX_RESULT_MESSAGE_CHARS + 100))
        assertEquals(
            RoomActionExecutionRecorder.MAX_RESULT_MESSAGE_CHARS,
            dao.byId(handle.id)!!.resultMessage.length,
        )
    }

    @Test
    fun outcomeAfterALostStartedRowStillWritesAConservativeRecord() = runBlocking {
        val dao = FakeDao()
        val recorder = RoomActionExecutionRecorder(dao, { "conversation" }, { "turn" })
        val handle = ActionExecutionHandle("journal_1", "call_1", "conversation", "turn")
        recorder.recordOutcome(handle, ToolOutcomeKind.COMPLETED, "done")
        val row = dao.byId("journal_1")!!
        assertEquals(ActionExecutionStatus.COMPLETED, row.status)
        assertEquals("call_1", row.callId)
        assertEquals("conversation", row.conversationId)
        assertEquals("turn", row.turnMessageId)
        assertEquals(false, ActionRestorationPolicy.mayRetry(listOf(row)))
    }

    @Test
    fun aReusedModelCallIdInANewTurnCannotOverwriteTheEarlierRow() = runBlocking {
        val dao = FakeDao()
        var turn = "turn_1"
        val recorder = RoomActionExecutionRecorder(dao, { "conversation" }, { turn })
        val first = recorder.recordStarted(call(), "do_thing", "{}")
        turn = "turn_2"
        val second = recorder.recordStarted(call(), "do_thing", "{}")

        assertNotEquals(first.id, second.id)
        assertEquals(1, dao.forTurn("conversation", "turn_1").size)
        assertEquals(1, dao.forTurn("conversation", "turn_2").size)

        // Completing the later turn must leave the earlier turn conservative.
        recorder.recordOutcome(second, ToolOutcomeKind.COMPLETED, "done")
        assertEquals(
            false,
            ActionRestorationPolicy.mayRetry(dao.forTurn("conversation", "turn_1")),
        )
    }

    @Test
    fun outcomeUsesTheCapturedHandleEvenAfterTheActiveTurnChanges() = runBlocking {
        val dao = FakeDao()
        var turn: String? = "turn_1"
        val recorder = RoomActionExecutionRecorder(dao, { "conversation" }, { turn })
        val handle = recorder.recordStarted(call(), "do_thing", "{}")
        // Simulates sign-out/new turn unwinding while a cancelled tool finishes.
        turn = null
        recorder.recordOutcome(handle, ToolOutcomeKind.CANCELLED, "interrupted")
        val row = dao.byId(handle.id)!!
        assertEquals(ActionExecutionStatus.CANCELLED, row.status)
        assertEquals("turn_1", row.turnMessageId)
        assertEquals(false, ActionRestorationPolicy.mayRetry(listOf(row)))
    }

    @Test(expected = IllegalStateException::class)
    fun recorderRefusesToStartWithoutAConversationId() = runBlocking<Unit> {
        val recorder = RoomActionExecutionRecorder(FakeDao(), { null }, { "turn" })
        recorder.recordStarted(call(), "do_thing", "{}")
    }

    @Test(expected = IllegalStateException::class)
    fun recorderRefusesToStartWithoutATurnId() = runBlocking<Unit> {
        val recorder = RoomActionExecutionRecorder(FakeDao(), { "conversation" }, { "" })
        recorder.recordStarted(call(), "do_thing", "{}")
    }

    private fun call() = ToolCallRequest("call_1", "do_thing", JSONObject().put("value", "x"))

    private fun record(status: String) = ActionExecutionRecord(
        id = "journal_1",
        callId = "call_1",
        conversationId = "conversation",
        turnMessageId = "turn",
        toolName = "do_thing",
        argumentsJson = "{}",
        status = status,
    )

    private class FakeDao : ActionExecutionDao {
        private val rows = linkedMapOf<String, ActionExecutionRecord>()

        override suspend fun upsert(record: ActionExecutionRecord) {
            rows[record.id] = record
        }

        override suspend fun forTurn(conversationId: String, turnMessageId: String): List<ActionExecutionRecord> =
            rows.values.filter { it.conversationId == conversationId && it.turnMessageId == turnMessageId }

        override suspend fun byId(id: String): ActionExecutionRecord? = rows[id]

        override suspend fun turnMessageIdsWithActions(conversationId: String): List<String> =
            rows.values.filter { it.conversationId == conversationId }.map { it.turnMessageId }.distinct()

        override suspend fun clearForConversation(conversationId: String) {
            rows.entries.removeAll { it.value.conversationId == conversationId }
        }

        override suspend fun pruneReadOnlyTerminal(cutoffMs: Long): Int {
            val before = rows.size
            rows.entries.removeAll {
                it.value.executedAt < cutoffMs &&
                    it.value.status in setOf("COMPLETED", "FAILED") &&
                    it.value.toolName in setOf("get_weather", "translate_text", "web_search")
            }
            return before - rows.size
        }
    }
}
