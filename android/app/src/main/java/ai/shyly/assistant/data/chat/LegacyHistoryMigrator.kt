package ai.shyly.assistant.data.chat

import android.content.SharedPreferences
import androidx.room.withTransaction
import ai.shyly.assistant.Message
import ai.shyly.assistant.Transcript

/** Imports the old per-account transcript transactionally and only marks it migrated after verification. */
class LegacyHistoryMigrator(private val database: ChatDatabase) {
    suspend fun migrate(accountId: String, preferences: SharedPreferences): MigrationResult {
        val marker = "room_chat_migration_v1"
        val wasMarked = preferences.getBoolean(marker, false)
        val raw = preferences.getString("history", "[]") ?: "[]"
        val decoded = try {
            Transcript.restore(raw)
        } catch (error: Exception) {
            return MigrationResult.Failed("The saved chat history could not be read. The original copy was kept.", error)
        }
        val legacyConversationId = "legacy-${accountId.take(24)}"
        if (wasMarked && (decoded.isEmpty() || preferences.getBoolean("legacy_chat_deleted", false) ||
                database.chatDao().conversation(accountId, legacyConversationId) != null)) {
            // DATA-2 cleanup for installs migrated before the legacy copy was
            // removed: the verified Room copy (or the user's deletion) is the
            // record now, so the plaintext legacy transcript must not linger.
            if (preferences.contains("history")) preferences.edit().remove("history").commit()
            return MigrationResult.AlreadyComplete
        }
        val now = System.currentTimeMillis()
        val stableMessages = decoded.mapIndexed { index, message ->
            message.copy(id = "legacy-${accountId.take(16)}-$index", createdAt = now + index)
        }
        val firstPrompt = stableMessages.firstOrNull { it.role == "user" }?.content
        val conversationId = legacyConversationId
        val legacy = ConversationEntity(
            id = conversationId,
            accountId = accountId,
            title = firstPrompt?.let(::conversationTitle) ?: "Imported conversation",
            titleIsCustom = false,
            createdAt = now,
            updatedAt = now,
        )

        val verified = try {
            database.withTransaction {
                val dao = database.chatDao()
                if (stableMessages.isEmpty()) true
                else {
                    dao.insertConversationIfAbsent(legacy)
                    dao.insertMessagesIfAbsent(stableMessages.mapIndexed { index, message ->
                        MessageEntity(
                            id = message.id,
                            conversationId = conversationId,
                            position = index,
                            role = message.role,
                            content = message.content,
                            status = message.status.name,
                            note = message.note,
                            createdAt = message.createdAt,
                        )
                    })
                    val stored = dao.messages(conversationId)
                    stored.size == stableMessages.size && stored.zip(stableMessages).all { (row, expected) ->
                        row.id == expected.id && row.role == expected.role && row.content == expected.content &&
                            row.status == expected.status.name && row.note == expected.note
                    } && dao.conversation(accountId, conversationId) != null
                }
            }
        } catch (error: Exception) {
            return MigrationResult.Failed("Chat history could not be moved into local storage. The original copy was kept.", error)
        }

        if (!verified) return MigrationResult.Failed("Chat history verification did not match. The original copy was kept.")
        // Verified in Room: remove the legacy plaintext copy in the same
        // durable edit that records the migration (DATA-2), so deleting the
        // imported conversation later cannot leave the transcript behind.
        if (!preferences.edit().putBoolean(marker, true).remove("history").commit()) {
            return MigrationResult.Failed("Chat history was copied, but its migration marker could not be saved. The original copy was kept.")
        }
        return MigrationResult.Migrated(conversationId, stableMessages.size)
    }
}

sealed interface MigrationResult {
    data object AlreadyComplete : MigrationResult
    data class Migrated(val conversationId: String, val messageCount: Int) : MigrationResult
    data class Failed(val userMessage: String, val cause: Throwable? = null) : MigrationResult
}
