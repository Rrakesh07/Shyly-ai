package ai.shyly.assistant.data.chat

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Genuine Room schema-migration test for version 1 -> version 2.
 *
 * Uses [MigrationTestHelper] with the exported v1 schema (`1.json`) to create a
 * real version-1 database, inserts representative conversation/message rows
 * using the v1 columns, then runs the actual production [MIGRATION_1_2] and
 * validates the result against the exported v2 schema (`2.json`).
 *
 * Requires the exported schemas to be packaged into the androidTest assets
 * (see `sourceSets { getByName("androidTest").assets.srcDir(...) }` in
 * `app/build.gradle.kts`) and `androidx.room:room-testing` on the
 * androidTest classpath.
 */
@RunWith(AndroidJUnit4::class)
class RoomMigrationVerificationTest {

    private val testDb = "room-migration-verification.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ChatDatabase::class.java,
    )

    @After
    fun tearDown() {
        InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(testDb)
    }

    @Test
    fun migrate1To2_preservesConversationsAndMessages_andCreatesActionExecutions() {
        // 1. Create a real version-1 database from the exported v1 schema.
        helper.createDatabase(testDb, 1).apply {
            execSQL(
                "INSERT INTO conversations " +
                    "(id, accountId, title, titleIsCustom, createdAt, updatedAt) " +
                    "VALUES ('conv-1', 'acct-1', 'Weekend trip', 1, 1234567890000, 1234567900000)"
            )
            execSQL(
                "INSERT INTO messages " +
                    "(id, conversationId, position, role, content, status, note, createdAt) " +
                    "VALUES ('msg-1', 'conv-1', 0, 'user', 'Plan a weekend in Kyoto', 'COMPLETE', '', 1234567891000)"
            )
            execSQL(
                "INSERT INTO messages " +
                    "(id, conversationId, position, role, content, status, note, createdAt) " +
                    "VALUES ('msg-2', 'conv-1', 1, 'assistant', 'A saved partial answer', 'STREAMING', '', 1234567892000)"
            )
            close()
        }

        // 2. Migrate the same database using the actual production migration.
        val migrated = helper.runMigrationsAndValidate(testDb, 2, true, MIGRATION_1_2)

        // 3. The pre-existing conversation is intact, field for field.
        migrated.query(
            "SELECT id, accountId, title, titleIsCustom, createdAt, updatedAt " +
                "FROM conversations WHERE id = 'conv-1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("conv-1", c.getString(c.getColumnIndexOrThrow("id")))
            assertEquals("acct-1", c.getString(c.getColumnIndexOrThrow("accountId")))
            assertEquals("Weekend trip", c.getString(c.getColumnIndexOrThrow("title")))
            assertEquals(1, c.getInt(c.getColumnIndexOrThrow("titleIsCustom")))
            assertEquals(1234567890000L, c.getLong(c.getColumnIndexOrThrow("createdAt")))
            assertEquals(1234567900000L, c.getLong(c.getColumnIndexOrThrow("updatedAt")))
        }

        // 4. Both messages survive, in order, still linked to the conversation.
        migrated.query(
            "SELECT id, conversationId, position, role, content, status, note, createdAt " +
                "FROM messages WHERE conversationId = 'conv-1' ORDER BY position"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("msg-1", c.getString(c.getColumnIndexOrThrow("id")))
            assertEquals("conv-1", c.getString(c.getColumnIndexOrThrow("conversationId")))
            assertEquals(0, c.getInt(c.getColumnIndexOrThrow("position")))
            assertEquals("user", c.getString(c.getColumnIndexOrThrow("role")))
            assertEquals("Plan a weekend in Kyoto", c.getString(c.getColumnIndexOrThrow("content")))
            assertEquals("COMPLETE", c.getString(c.getColumnIndexOrThrow("status")))
            assertEquals(1234567891000L, c.getLong(c.getColumnIndexOrThrow("createdAt")))

            assertTrue(c.moveToNext())
            assertEquals("msg-2", c.getString(c.getColumnIndexOrThrow("id")))
            assertEquals("conv-1", c.getString(c.getColumnIndexOrThrow("conversationId")))
            assertEquals(1, c.getInt(c.getColumnIndexOrThrow("position")))
            assertEquals("assistant", c.getString(c.getColumnIndexOrThrow("role")))
            assertEquals("A saved partial answer", c.getString(c.getColumnIndexOrThrow("content")))
            assertEquals("STREAMING", c.getString(c.getColumnIndexOrThrow("status")))
            assertEquals(1234567892000L, c.getLong(c.getColumnIndexOrThrow("createdAt")))

            assertFalse(c.moveToNext())
        }

        // 5. The new action_executions table exists and is usable.
        migrated.execSQL(
            "INSERT INTO action_executions " +
                "(id, callId, conversationId, turnMessageId, toolName, argumentsJson, status, resultMessage, executedAt) " +
                "VALUES ('ae-1', 'call-1', 'conv-1', 'msg-2', 'send_message', '{\"to\":\"friend\"}', 'COMPLETED', 'Action succeeded', 1234567893000)"
        )
        migrated.query(
            "SELECT id, callId, conversationId, turnMessageId, toolName, status " +
                "FROM action_executions WHERE id = 'ae-1'"
        ).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ae-1", c.getString(c.getColumnIndexOrThrow("id")))
            assertEquals("call-1", c.getString(c.getColumnIndexOrThrow("callId")))
            assertEquals("conv-1", c.getString(c.getColumnIndexOrThrow("conversationId")))
            assertEquals("msg-2", c.getString(c.getColumnIndexOrThrow("turnMessageId")))
            assertEquals("send_message", c.getString(c.getColumnIndexOrThrow("toolName")))
            assertEquals("COMPLETED", c.getString(c.getColumnIndexOrThrow("status")))
        }

        // 6. All three indexes created by MIGRATION_1_2 exist.
        migrated.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND name IN " +
                "('index_action_executions_conversationId', " +
                "'index_action_executions_turnMessageId', " +
                "'index_action_executions_callId')"
        ).use { c ->
            val found = mutableSetOf<String>()
            while (c.moveToNext()) found += c.getString(0)
            assertEquals(
                setOf(
                    "index_action_executions_conversationId",
                    "index_action_executions_turnMessageId",
                    "index_action_executions_callId",
                ),
                found,
            )
        }

        // 7. The migrated database reports schema version 2.
        migrated.query("PRAGMA user_version").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(2, c.getInt(0))
        }
        migrated.close()

        // 8. Close, reopen the migrated database through Room, and verify persistence.
        val reopened = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ChatDatabase::class.java,
            testDb,
        ).addMigrations(MIGRATION_1_2).build()
        try {
            runBlocking {
                val conversation = reopened.chatDao().conversation("acct-1", "conv-1")
                assertNotNull(conversation)
                assertEquals("Weekend trip", conversation!!.title)

                val messages = reopened.chatDao().messages("conv-1")
                assertEquals(2, messages.size)
                assertEquals("msg-1", messages[0].id)
                assertEquals("msg-2", messages[1].id)

                val action = reopened.actionExecutionDao().byId("ae-1")
                assertNotNull(action)
                assertEquals("call-1", action!!.callId)
                assertEquals("send_message", action.toolName)
                assertEquals("COMPLETED", action.status)
            }
        } finally {
            reopened.close()
        }
    }
}