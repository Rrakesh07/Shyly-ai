package ai.shyly.assistant.data.chat

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import ai.shyly.assistant.tools.ActionExecutionHandle
import ai.shyly.assistant.tools.ActionExecutionRecorder
import ai.shyly.assistant.tools.ToolCallRequest
import ai.shyly.assistant.tools.ToolOutcomeKind

/**
 * Durable record of a device action execution attempt. Room database v2
 * (migration 1 -> 2 in [ChatDatabase]); conversation data is preserved.
 *
 * Lifecycle:
 * 1. STARTED - persisted BEFORE tool.execute() is called (write-ahead commit).
 *    If the process dies between this write and the tool call, restoration
 *    assumes the action may have run.
 * 2. COMPLETED - tool returned a Success result.
 * 3. FAILED - tool threw or returned Failure.
 * 4. TIMEOUT - the per-call timeout elapsed; the outcome is uncertain.
 * 5. CANCELLED - the turn was cancelled while running; the outcome is uncertain.
 *
 * On restoration, records in STARTED, TIMEOUT or CANCELLED state are treated
 * conservatively: the action may have executed, so the owning turn must never
 * be automatically retried. Android cannot guarantee exactly-once execution
 * for device actions; this journal only guarantees that a possibly-executed
 * action is never silently repeated.
 *
 * The primary key is [id], a value generated here, not the model's call id.
 * A model call id is only unique within one response; using it as the key would
 * let a later turn's `call_1` replace an earlier uncertain row, erasing the
 * record that a possibly-executed action must not be retried.
 */
@Entity(
    tableName = "action_executions",
    // Not unique on (conversationId, turnMessageId): one turn may run several
    // calls. No foreign key: journal rows must survive even if message
    // bookkeeping changes.
    indices = [Index("conversationId"), Index("turnMessageId"), Index("callId")],
)
data class ActionExecutionRecord(
    @PrimaryKey val id: String,
    val callId: String,
    val conversationId: String,
    val turnMessageId: String,
    val toolName: String,
    val argumentsJson: String,
    val status: String,
    val resultMessage: String = "",
    val executedAt: Long = System.currentTimeMillis(),
)

/** Storage strings avoid enum renumbering surprises in the persisted table. */
internal object ActionExecutionStatus {
    /**
     * Never persisted: a tool that did not start has no journal row. Present so
     * [mayHaveRun] can express "only an explicit not-started record is safe".
     */
    const val NOT_STARTED = "NOT_STARTED"
    const val STARTED = "STARTED"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val TIMEOUT = "TIMEOUT"
    const val CANCELLED = "CANCELLED"

    /**
     * True unless the record explicitly says the tool never started. Every
     * status this journal writes means the tool may have run: STARTED/TIMEOUT/
     * CANCELLED are uncertain and COMPLETED/FAILED definitely ran. An unknown
     * status (for example a row written by a newer version) is treated
     * conservatively as "may have run" so it is never auto-retried.
     */
    fun mayHaveRun(status: String): Boolean = status != NOT_STARTED

    /** Maps a pipeline outcome to its stored status. NOT_STARTED is never journaled. */
    fun fromOutcome(kind: ToolOutcomeKind): String = when (kind) {
        ToolOutcomeKind.COMPLETED -> COMPLETED
        ToolOutcomeKind.FAILED -> FAILED
        ToolOutcomeKind.UNCERTAIN -> TIMEOUT
        ToolOutcomeKind.CANCELLED -> CANCELLED
        ToolOutcomeKind.NOT_STARTED -> STARTED
    }
}

@Dao
interface ActionExecutionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: ActionExecutionRecord)

    @Query("SELECT * FROM action_executions WHERE conversationId = :conversationId AND turnMessageId = :turnMessageId")
    suspend fun forTurn(conversationId: String, turnMessageId: String): List<ActionExecutionRecord>

    @Query("SELECT * FROM action_executions WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): ActionExecutionRecord?

    /** Turn message ids that may have run an action and must never auto-retry. */
    @Query("SELECT DISTINCT turnMessageId FROM action_executions WHERE conversationId = :conversationId")
    suspend fun turnMessageIdsWithActions(conversationId: String): List<String>

    @Query("DELETE FROM action_executions WHERE conversationId = :conversationId")
    suspend fun clearForConversation(conversationId: String)

    /**
     * Age-based pruning for read-only tools only (DATA-2). Keep the tool
     * list in sync with [JournalRetentionPolicy.READ_ONLY_TOOL_NAMES].
     */
    @Query("DELETE FROM action_executions WHERE executedAt < :cutoffMs AND status IN ('COMPLETED', 'FAILED') AND toolName IN ('get_weather', 'translate_text', 'web_search')")
    suspend fun pruneReadOnlyTerminal(cutoffMs: Long): Int
}

/**
 * Which journal rows may be pruned by age. Only terminal rows for read-only
 * tools: they carry no side effect to protect against repeating, and their
 * arguments (cities, translated text, search queries) should not be kept
 * forever. STARTED/TIMEOUT/CANCELLED and every side-effecting tool row are
 * retained until the conversation is deleted.
 */
internal object JournalRetentionPolicy {
    const val READ_ONLY_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    val READ_ONLY_TOOL_NAMES = setOf("get_weather", "translate_text", "web_search")

    fun shouldPrune(toolName: String, status: String, executedAtMs: Long, nowMs: Long): Boolean =
        toolName in READ_ONLY_TOOL_NAMES &&
            (status == ActionExecutionStatus.COMPLETED || status == ActionExecutionStatus.FAILED) &&
            executedAtMs < nowMs - READ_ONLY_RETENTION_MS
}

/**
 * Room-backed [ActionExecutionRecorder] used in production. [turnMessageId]
 * is the assistant message id of the owning turn; [conversationId] scopes the
 * rows. The started marker is a committed upsert issued before the tool runs.
 */
internal class RoomActionExecutionRecorder(
    private val dao: ActionExecutionDao,
    private val conversationId: () -> String?,
    private val turnMessageId: () -> String?,
) : ActionExecutionRecorder {

    override suspend fun recordStarted(
        call: ToolCallRequest,
        toolName: String,
        argumentsJson: String,
    ): ActionExecutionHandle {
        // Fail closed: an orphaned row would not be found by the conversation
        // scoped restoration query and could allow a repeat. Refusing to record
        // makes the pipeline skip execution instead.
        val conversation = conversationId()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("An action cannot run without a conversation id.")
        val turn = turnMessageId()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("An action cannot run without a turn message id.")
        val id = java.util.UUID.randomUUID().toString()
        dao.upsert(
            ActionExecutionRecord(
                id = id,
                callId = call.id,
                conversationId = conversation,
                turnMessageId = turn,
                toolName = toolName,
                argumentsJson = argumentsJson.take(MAX_ARGUMENTS_JSON_CHARS),
                status = ActionExecutionStatus.STARTED,
            ),
        )
        return ActionExecutionHandle(
            id = id,
            callId = call.id,
            conversationId = conversation,
            turnMessageId = turn,
        )
    }

    override suspend fun recordOutcome(handle: ActionExecutionHandle, kind: ToolOutcomeKind, message: String) {
        val status = ActionExecutionStatus.fromOutcome(kind)
        val result = message.take(MAX_RESULT_MESSAGE_CHARS)
        val existing = dao.byId(handle.id)
        if (existing != null) {
            dao.upsert(existing.copy(status = status, resultMessage = result))
            return
        }
        // The STARTED row was lost (storage fault). We still know the tool may
        // have run, so write a conservative row using the identity captured at
        // STARTED time rather than the mutable current-turn fields.
        dao.upsert(
            ActionExecutionRecord(
                id = handle.id,
                callId = handle.callId,
                conversationId = handle.conversationId,
                turnMessageId = handle.turnMessageId,
                toolName = "",
                argumentsJson = "",
                status = status,
                resultMessage = result,
            ),
        )
    }

    companion object {
        const val MAX_ARGUMENTS_JSON_CHARS = 8192
        const val MAX_RESULT_MESSAGE_CHARS = 512
    }
}

/** Pure decision used on restoration: whether a turn with these journal rows may offer Retry. */
internal object ActionRestorationPolicy {
    fun mayRetry(records: List<ActionExecutionRecord>): Boolean =
        records.none { ActionExecutionStatus.mayHaveRun(it.status) }
}
