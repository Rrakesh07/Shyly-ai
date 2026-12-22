package ai.shyly.assistant.data.chat

import androidx.room.withTransaction
import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class ConversationRepository(private val database: ChatDatabase) {
    private val dao = database.chatDao()
    private val actionDao = database.actionExecutionDao()

    fun observeConversations(accountId: String): Flow<List<ConversationEntity>> = dao.observeConversations(accountId)
    suspend fun conversations(accountId: String): List<ConversationEntity> = dao.conversations(accountId)

    suspend fun recoverInterruptedMessages(accountId: String) = dao.markAccountStreamingInterrupted(accountId)
    suspend fun conversation(accountId: String, id: String): ConversationEntity? = dao.conversation(accountId, id)

    suspend fun messages(conversationId: String): List<Message> {
        dao.markStreamingInterrupted(conversationId)
        return dao.messages(conversationId).map(MessageEntity::toMessage)
    }

    suspend fun createConversation(
        accountId: String,
        id: String = UUID.randomUUID().toString(),
        now: Long = System.currentTimeMillis(),
    ): ConversationEntity {
        val conversation = ConversationEntity(id, accountId, "New chat", false, now, now)
        dao.saveConversation(conversation)
        return conversation
    }

    suspend fun beginTurn(
        accountId: String,
        conversationId: String,
        history: List<Message>,
        streamingReply: Message,
        removeMessageId: String? = null,
        now: Long = System.currentTimeMillis(),
    ) = database.withTransaction {
        val current = dao.conversation(accountId, conversationId)
        val firstPrompt = history.firstOrNull { it.role == "user" }?.content
        val title = if (current == null || (!current.titleIsCustom && dao.messageCount(conversationId) == 0 && firstPrompt != null)) {
            firstPrompt?.let(::conversationTitle) ?: current?.title ?: "New chat"
        } else current.title
        val conversation = current?.copy(
            title = title,
            updatedAt = now,
        ) ?: ConversationEntity(conversationId, accountId, title, false, now, now)
        dao.saveConversation(conversation)
        if (removeMessageId != null) dao.deleteMessage(conversationId, removeMessageId)
        dao.insertMessagesIfAbsent(history.mapIndexed { index, message -> message.toEntity(conversationId, index) })
        dao.saveMessage(streamingReply.toEntity(conversationId, history.size))
    }

    suspend fun saveMessage(conversationId: String, position: Int, message: Message, touch: Boolean = false) {
        dao.saveMessage(message.toEntity(conversationId, position))
        if (touch) dao.touchConversation(conversationId, System.currentTimeMillis())
    }

    /** Journal rows for one turn; empty when no action was ever started for it. */
    suspend fun actionExecutions(conversationId: String, turnMessageId: String): List<ActionExecutionRecord> =
        actionDao.forTurn(conversationId, turnMessageId)

    /** Turn message ids in this conversation that may have run an action. */
    suspend fun actionTurnMessageIds(conversationId: String): Set<String> =
        actionDao.turnMessageIdsWithActions(conversationId).toSet()

    /** True when this turn may have run an action and must never auto-retry after restoration. */
    suspend fun turnMayHaveRunAction(conversationId: String, turnMessageId: String): Boolean =
        actionDao.forTurn(conversationId, turnMessageId).any { ActionExecutionStatus.mayHaveRun(it.status) }

    suspend fun rename(accountId: String, id: String, title: String): Boolean {
        val existing = dao.conversation(accountId, id) ?: return false
        dao.saveConversation(existing.copy(title = title.trim().take(80), titleIsCustom = true))
        return true
    }

    /**
     * Deletes the conversation (messages cascade) and its action journal in
     * one transaction (DATA-2): a crash between the two must not leave
     * orphan journal rows holding tool arguments for a deleted chat.
     */
    suspend fun delete(accountId: String, id: String): Boolean = database.withTransaction {
        val deleted = dao.deleteConversation(accountId, id) > 0
        if (deleted) actionDao.clearForConversation(id)
        deleted
    }

    /**
     * Prunes old terminal journal rows for read-only tools (DATA-2). Rows
     * for side-effecting tools are never pruned by age: they are the record
     * that stops an interrupted turn being retried into a repeated action.
     */
    suspend fun pruneReadOnlyJournal(nowMs: Long = System.currentTimeMillis()): Int =
        actionDao.pruneReadOnlyTerminal(nowMs - JournalRetentionPolicy.READ_ONLY_RETENTION_MS)

    suspend fun load(accountId: String, id: String): List<Message>? {
        if (dao.conversation(accountId, id) == null) return null
        return messages(id)
    }

    suspend fun restoreSnapshot(conversation: ConversationEntity, messages: List<Message>) = database.withTransaction {
        dao.saveConversation(conversation)
        dao.clearMessages(conversation.id)
        dao.insertMessagesIfAbsent(messages.mapIndexed { index, message -> message.toEntity(conversation.id, index) })
    }

}

internal fun conversationTitle(text: String): String {
    val clean = text.replace(Regex("\\s+"), " ").trim()
    if (clean.isEmpty()) return "New chat"
    val sentenceEnd = Regex("[.!?](?:\\s|$)").find(clean)?.range?.last
    val title = if (sentenceEnd != null) clean.substring(0, sentenceEnd + 1).trim() else clean
    return if (title.length <= 52) title else title.take(49).trimEnd() + "…"
}

private fun Message.toEntity(conversationId: String, position: Int) = MessageEntity(
    id = id,
    conversationId = conversationId,
    position = position,
    role = role,
    content = content,
    status = status.name,
    note = note,
    createdAt = createdAt,
)

private fun MessageEntity.toMessage() = Message(
    role = role,
    content = content,
    status = runCatching { Status.valueOf(status) }.getOrDefault(Status.INTERRUPTED),
    note = note,
    id = id,
    createdAt = createdAt,
)
