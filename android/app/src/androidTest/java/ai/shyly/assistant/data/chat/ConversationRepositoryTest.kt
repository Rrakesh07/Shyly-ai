package ai.shyly.assistant.data.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import ai.shyly.assistant.Message
import ai.shyly.assistant.Status
import ai.shyly.assistant.Transcript
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ConversationRepositoryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var database: ChatDatabase
    private lateinit var repository: ConversationRepository

    @Before fun createDatabase() {
        database = ChatDatabase.inMemory(context)
        repository = ConversationRepository(database)
    }

    @After fun closeDatabase() { database.close() }

    @Test fun conversationsCanBeCreatedOpenedRenamedDeletedAndScoped() = runBlocking {
        val first = repository.createConversation("firebase-user-a", now = 10L)
        val secondAccount = repository.createConversation("firebase-user-b", now = 20L)
        repository.beginTurn("firebase-user-a", first.id, listOf(Message("user", "Plan a weekend in Kyoto.")),
            Message("assistant", "", Status.STREAMING), now = 30L)

        assertEquals("Plan a weekend in Kyoto.", repository.conversations("firebase-user-a").first().title)
        assertEquals(2, repository.load("firebase-user-a", first.id)?.size)
        assertNull(repository.load("firebase-user-a", secondAccount.id))
        repository.rename("firebase-user-a", first.id, "Kyoto weekend")
        assertEquals("Kyoto weekend", repository.conversations("firebase-user-a").first().title)
        repository.delete("firebase-user-a", first.id)
        assertTrue(repository.conversations("firebase-user-a").isEmpty())
        assertEquals(1, repository.conversations("firebase-user-b").size)
    }

    @Test fun legacyHistoryMigratesAndLeavesSharedPreferencesCopyIntact() = runBlocking {
        val prefs = context.getSharedPreferences("chat-migration-test", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("history", Transcript.save(listOf(
            Message("user", "Keep my old conversation"),
            Message("assistant", "A saved partial answer", Status.STREAMING),
        ))).commit()
        val original = prefs.getString("history", null)

        val result = LegacyHistoryMigrator(database).migrate("firebase-user-a", prefs)
        assertTrue(result is MigrationResult.Migrated)
        val conversation = repository.conversations("firebase-user-a").single()
        val migrated = repository.load("firebase-user-a", conversation.id).orEmpty()
        assertEquals("Keep my old conversation", conversation.title)
        assertEquals("A saved partial answer", migrated.last().content)
        assertEquals(Status.INTERRUPTED, migrated.last().status)
        assertEquals(original, prefs.getString("history", null))
        assertTrue(prefs.getBoolean("room_chat_migration_v1", false))
        assertEquals(MigrationResult.AlreadyComplete, LegacyHistoryMigrator(database).migrate("firebase-user-a", prefs))
    }

    @Test fun roomDatabaseReopenRecoversPersistedMessages() = runBlocking {
        val name = "room-reopen-${System.nanoTime()}.db"
        val first = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        val repo = ConversationRepository(first)
        val conversation = repo.createConversation("firebase-user-a")
        repo.beginTurn("firebase-user-a", conversation.id, listOf(Message("user", "Persistent prompt")),
            Message("assistant", "Partial", Status.STREAMING))
        first.close()

        val reopened = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            val restored = ConversationRepository(reopened).load("firebase-user-a", conversation.id).orEmpty()
            assertEquals("Persistent prompt", restored.first().content)
            assertEquals(Status.INTERRUPTED, restored.last().status)
        } finally {
            reopened.close()
            context.getDatabasePath(name).delete()
        }
    }
}
