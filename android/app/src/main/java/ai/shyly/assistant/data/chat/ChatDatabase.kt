package ai.shyly.assistant.data.chat

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(
    tableName = "conversations",
    indices = [Index(value = ["accountId", "updatedAt"])],
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val title: String,
    val titleIsCustom: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(
        entity = ConversationEntity::class,
        parentColumns = ["id"],
        childColumns = ["conversationId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("conversationId"), Index(value = ["conversationId", "position"], unique = true)],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val position: Int,
    val role: String,
    val content: String,
    val status: String,
    val note: String,
    val createdAt: Long,
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations WHERE accountId = :accountId ORDER BY updatedAt DESC")
    suspend fun conversations(accountId: String): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE accountId = :accountId ORDER BY updatedAt DESC")
    fun observeConversations(accountId: String): kotlinx.coroutines.flow.Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id AND accountId = :accountId LIMIT 1")
    suspend fun conversation(accountId: String, id: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConversationIfAbsent(conversation: ConversationEntity)

    @Upsert
    suspend fun saveConversation(conversation: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :id AND accountId = :accountId")
    suspend fun deleteConversation(accountId: String, id: String): Int

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY position ASC")
    suspend fun messages(conversationId: String): List<MessageEntity>

    @Query("UPDATE conversations SET updatedAt = :updatedAt WHERE id = :conversationId")
    suspend fun touchConversation(conversationId: String, updatedAt: Long)

    @Query("UPDATE messages SET status = 'INTERRUPTED', note = 'App closed before the reply finished.' WHERE status = 'STREAMING' AND conversationId IN (SELECT id FROM conversations WHERE accountId = :accountId)")
    suspend fun markAccountStreamingInterrupted(accountId: String)

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :conversationId")
    suspend fun messageCount(conversationId: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessagesIfAbsent(messages: List<MessageEntity>)

    @Upsert
    suspend fun saveMessage(message: MessageEntity)

    @Query("DELETE FROM messages WHERE id = :messageId AND conversationId = :conversationId")
    suspend fun deleteMessage(conversationId: String, messageId: String)

    @Query("UPDATE messages SET status = 'INTERRUPTED', note = 'App closed before the reply finished.' WHERE conversationId = :conversationId AND status = 'STREAMING'")
    suspend fun markStreamingInterrupted(conversationId: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun clearMessages(conversationId: String)
}

internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `action_executions` (
                `id` TEXT NOT NULL,
                `callId` TEXT NOT NULL,
                `conversationId` TEXT NOT NULL,
                `turnMessageId` TEXT NOT NULL,
                `toolName` TEXT NOT NULL,
                `argumentsJson` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `resultMessage` TEXT NOT NULL,
                `executedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_action_executions_conversationId` ON `action_executions` (`conversationId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_action_executions_turnMessageId` ON `action_executions` (`turnMessageId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_action_executions_callId` ON `action_executions` (`callId`)")
    }
}

@Database(entities = [ConversationEntity::class, MessageEntity::class, ActionExecutionRecord::class], version = 2, exportSchema = true)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun actionExecutionDao(): ActionExecutionDao

    companion object {
        @Volatile private var instance: ChatDatabase? = null

        fun get(context: Context): ChatDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ChatDatabase::class.java, "shyly_chats.db")
                .addMigrations(MIGRATION_1_2)
                .build()
                .also { instance = it }
        }

        internal fun inMemory(context: Context): ChatDatabase = Room.inMemoryDatabaseBuilder(
            context,
            ChatDatabase::class.java,
        ).allowMainThreadQueries().build()
    }
}
