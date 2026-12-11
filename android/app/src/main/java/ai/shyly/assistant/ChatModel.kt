package ai.shyly.assistant

import android.app.Application
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.shyly.assistant.data.chat.ChatDatabase
import ai.shyly.assistant.data.chat.ConversationEntity
import ai.shyly.assistant.data.chat.ConversationRepository
import ai.shyly.assistant.data.chat.LegacyHistoryMigrator
import ai.shyly.assistant.data.chat.MigrationResult
import ai.shyly.assistant.data.chat.conversationTitle
import ai.shyly.assistant.data.personalization.AssistantPersonalization
import ai.shyly.assistant.data.personalization.accountPreferencesName
import ai.shyly.assistant.data.personalization.accountStorageSlot
import java.io.IOException
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class ChatModel(app: Application) : AndroidViewModel(app) {
    private var prefs: SharedPreferences = app.getSharedPreferences("chat", 0)
    private val database = ChatDatabase.get(app)
    private val repository = ConversationRepository(database)
    private val persistenceMutex = Mutex()
    private var accountId: String? = null
    private var token = ""
    var signedIn by mutableStateOf(false); private set
    var userEmail by mutableStateOf(""); private set
    var signingIn by mutableStateOf(false); private set
    var loginError by mutableStateOf(""); private set
    var storageError by mutableStateOf(""); private set
    var conversations by mutableStateOf(emptyList<ConversationEntity>()); private set
    var activeConversationId by mutableStateOf<String?>(null); private set
    var messages by mutableStateOf(emptyList<Message>()); private set
    var assistantPersonalization by mutableStateOf(AssistantPersonalization()); private set
    private var loginCall: Call? = null
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).readTimeout(120, TimeUnit.SECONDS).build()
    private val authApi = FirebaseAuthApi(client, BuildConfig.FIREBASE_KEY)
    private var active: Call? = null
    private var lastPersistedStreamLength = 0
    private var lastPersistedStreamAt = 0L

    fun signIn(email: String, password: String) = authenticate(email, password, createAccount = false)
    fun signUp(email: String, password: String) = authenticate(email, password, createAccount = true)
    fun clearAuthError() { loginError = "" }

    private fun authenticate(email: String, password: String, createAccount: Boolean) {
        if (signingIn) return
        AuthValidation.error(email, password)?.let { loginError = it; return }
        if (BuildConfig.FIREBASE_KEY.isEmpty()) {
            loginError = "Firebase Authentication isn't configured for this app."
            return
        }
        signingIn = true
        loginError = ""
        lateinit var call: Call
        val callback: (FirebaseUserSession?, String?) -> Unit = { session, error ->
            main.post {
                if (loginCall !== call) return@post
                loginCall = null
                if (session == null) {
                    signingIn = false
                    loginError = error ?: "Authentication failed. Please try again."
                } else {
                    val slot = accountStorageSlot(session.localId)
                    val accountPrefs = getApplication<Application>().getSharedPreferences(accountPreferencesName(session.localId), 0)
                    loadAccount(slot, accountPrefs, email.trim(), session.idToken)
                }
            }
        }
        call = if (createAccount) authApi.signUp(email, password, callback)
        else authApi.signIn(email, password, callback)
        loginCall = call
    }

    private fun loadAccount(id: String, accountPreferences: SharedPreferences, email: String, idToken: String) {
        viewModelScope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { loadFromRoom(id, accountPreferences) }
            } catch (failure: Exception) {
                withContext(Dispatchers.IO) { loadFallback(id, accountPreferences, failure) }
            }
            accountId = id
            prefs = accountPreferences
            assistantPersonalization = AssistantPersonalization.decode(accountPreferences.getString(PERSONALIZATION_KEY, null))
            token = idToken
            userEmail = email
            activeConversationId = loaded.active.id
            messages = loaded.messages
            conversations = loaded.conversations
            storageError = loaded.notice
            prefs.edit().putString(ACTIVE_CONVERSATION_KEY, loaded.active.id).apply()
            signingIn = false
            signedIn = true
        }
    }

    private suspend fun loadFromRoom(id: String, accountPreferences: SharedPreferences): LoadedAccount {
        val migration = LegacyHistoryMigrator(database).migrate(id, accountPreferences)
        repository.recoverInterruptedMessages(id)
        var all = repository.conversations(id).toMutableList()
        val migrationFailure = migration as? MigrationResult.Failed
        if (migrationFailure != null && all.isEmpty()) throw IllegalStateException(migrationFailure.userMessage, migrationFailure.cause)

        val rememberedId = accountPreferences.getString(ACTIVE_CONVERSATION_KEY, null)
        var activeConversation = rememberedId?.let { wanted -> all.firstOrNull { it.id == wanted } }
        if (activeConversation == null && rememberedId != null) {
            val recovery = accountPreferences.getString(recoveryKey(rememberedId), null)
            val restored = recovery?.let { runCatching { Transcript.restore(it) }.getOrNull() }
            if (restored != null) {
                val now = System.currentTimeMillis()
                val title = restored.firstOrNull { it.role == "user" }?.content?.let(::conversationTitle) ?: "Recovered chat"
                activeConversation = ConversationEntity(rememberedId, id, title, false, now, now)
                repository.restoreSnapshot(activeConversation, restored)
                all.add(activeConversation)
            }
        }
        if (activeConversation == null) activeConversation = all.firstOrNull()
        if (activeConversation == null) {
            activeConversation = repository.createConversation(id)
            all.add(activeConversation)
        }
        val backupKey = recoveryKey(activeConversation.id)
        val backup = accountPreferences.getString(backupKey, null)
        if (backup != null) {
            val recovered = runCatching { Transcript.restore(backup) }.getOrNull()
            if (recovered != null) {
                repository.restoreSnapshot(activeConversation, recovered)
                val checked = repository.load(id, activeConversation.id).orEmpty()
                if (sameTranscript(checked, recovered)) accountPreferences.edit().remove(backupKey).commit()
            }
        }
        val restoredMessages = repository.load(id, activeConversation.id).orEmpty()
        all = repository.conversations(id).toMutableList()
        val currentActive = all.firstOrNull { it.id == activeConversation.id } ?: activeConversation
        val notice = migrationFailure?.userMessage.orEmpty()
        return LoadedAccount(currentActive, restoredMessages, all, notice)
    }

    private fun loadFallback(id: String, accountPreferences: SharedPreferences, failure: Exception): LoadedAccount {
        val rememberedId = accountPreferences.getString(ACTIVE_CONVERSATION_KEY, null)
        val recovery = rememberedId?.let { accountPreferences.getString(recoveryKey(it), null) }
        val legacyRaw = accountPreferences.getString("history", "[]") ?: "[]"
        val source = recovery ?: legacyRaw
        val recovered = runCatching { Transcript.restore(source) }.getOrElse { emptyList() }
        val conversationId = rememberedId ?: "fallback-${id.take(24)}"
        val firstPrompt = recovered.firstOrNull { it.role == "user" }?.content
        val now = System.currentTimeMillis()
        val conversation = ConversationEntity(
            conversationId,
            id,
            firstPrompt?.let(::conversationTitle) ?: "Local recovery chat",
            false,
            now,
            now,
        )
        return LoadedAccount(
            conversation,
            recovered,
            listOf(conversation),
            "Local chat storage is unavailable. Your existing history remains available as a recovery copy.",
        )
    }

    private data class LoadedAccount(
        val active: ConversationEntity,
        val messages: List<Message>,
        val conversations: List<ConversationEntity>,
        val notice: String,
    )

    fun createConversation(): String {
        stop()
        val owner = accountId ?: return ""
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val item = ConversationEntity(id, owner, "New chat", false, now, now)
        activeConversationId = id
        messages = emptyList()
        conversations = listOf(item) + conversations
        prefs.edit().putString(ACTIVE_CONVERSATION_KEY, id).apply()
        storageError = ""
        launchPersistence(emptyList(), id, refreshConversations = true) { repository.createConversation(owner, id, now) }
        return id
    }

    fun openConversation(id: String) {
        val owner = accountId ?: return
        if (id == activeConversationId) return
        stop()
        activeConversationId = id
        messages = emptyList()
        prefs.edit().putString(ACTIVE_CONVERSATION_KEY, id).apply()
        viewModelScope.launch {
            persistenceMutex.withLock {
                val loaded = runCatching { withContext(Dispatchers.IO) { repository.load(owner, id) } }
                if (accountId != owner || activeConversationId != id) return@withLock
                loaded.onSuccess { result ->
                    if (result == null) storageError = "That conversation is no longer available."
                    else { messages = result; storageError = "" }
                }.onFailure { storageError = "Couldn't open this conversation. Its saved data was left untouched." }
            }
        }
    }

    fun renameConversation(id: String, title: String) {
        val owner = accountId ?: return
        val clean = title.trim().take(80)
        if (clean.isEmpty()) return
        conversations = conversations.map { if (it.id == id) it.copy(title = clean, titleIsCustom = true) else it }
        launchPersistence(messages, id, refreshConversations = true) {
            check(repository.rename(owner, id, clean)) { "Conversation no longer exists" }
        }
    }

    fun deleteConversation(id: String) {
        val owner = accountId ?: return
        val accountPreferences = prefs
        val wasActive = activeConversationId == id
        if (wasActive) stop()
        viewModelScope.launch {
            persistenceMutex.withLock {
                val outcome = runCatching { withContext(Dispatchers.IO) {
                    check(repository.delete(owner, id)) { "Conversation no longer exists" }
                    repository.conversations(owner)
                } }
                if (accountId != owner) return@withLock
                outcome.onSuccess { remaining ->
                    conversations = remaining
                    if (id == "legacy-${owner.take(24)}") accountPreferences.edit().putBoolean("legacy_chat_deleted", true).apply()
                    if (wasActive) {
                        if (remaining.isEmpty()) createConversation()
                        else openConversation(remaining.first().id)
                    }
                }.onFailure { storageError = "Couldn't delete this conversation. It remains saved." }
            }
        }
    }

    fun signOut() {
        loginCall?.cancel(); loginCall = null; signingIn = false
        stop(); token = ""; userEmail = ""; accountId = null; activeConversationId = null
        signedIn = false; messages = emptyList(); conversations = emptyList(); storageError = ""
        assistantPersonalization = AssistantPersonalization()
    }

    fun updateAssistantPersonalization(value: AssistantPersonalization) {
        if (!signedIn || accountId == null) return
        val clean = value.sanitized()
        assistantPersonalization = clean
        prefs.edit().putString(PERSONALIZATION_KEY, clean.encode()).apply()
    }

    fun clearAssistantPersonalization() {
        if (!signedIn || accountId == null) return
        prefs.edit().remove(PERSONALIZATION_KEY).apply()
        assistantPersonalization = AssistantPersonalization()
    }

    fun send(text: String) {
        if (text.isBlank() || !signedIn) return
        requestReply(messages + Message("user", text.trim()))
    }

    fun retry() {
        val failed = messages.lastOrNull() ?: return
        if (failed.status == Status.INTERRUPTED && messages.getOrNull(messages.lastIndex - 1)?.role == "user") {
            requestReply(messages.dropLast(1), removeMessageId = failed.id)
        }
    }

    private fun requestReply(history: List<Message>, removeMessageId: String? = null) {
        val owner = accountId ?: return
        val conversationId = activeConversationId ?: return
        if (!signedIn || active != null || BuildConfig.CHAT_URL.isEmpty()) return
        val assistant = Message("assistant", "", Status.STREAMING)
        lastPersistedStreamLength = 0
        lastPersistedStreamAt = System.currentTimeMillis()
        messages = history + assistant
        val snapshot = messages
        launchPersistence(snapshot, conversationId, refreshConversations = true) {
            repository.beginTurn(owner, conversationId, history, assistant, removeMessageId)
        }
        val body = Transcript.request(history, assistantPersonalization.requestGuidance())
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val call = client.newCall(Request.Builder().url(BuildConfig.CHAT_URL).post(body)
            .header("Authorization", "Bearer $token").header("Accept", "application/x-ndjson").build())
        active = call
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = finish(call, conversationId, e.message ?: "Connection failed")
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (it.code == 401) {
                            main.post { if (active === call) { signOut(); loginError = "Session expired. Sign in again." } }
                            return
                        }
                        if (!it.isSuccessful) throw IOException("Gateway returned HTTP ${it.code}")
                        val source = it.body?.source() ?: throw IOException("Empty response")
                        readStream(source) { chunk -> main.post {
                            if (active === call && activeConversationId == conversationId && messages.isNotEmpty()) {
                                replaceLast(messages.last().copy(content = messages.last().content + chunk))
                            }
                        } }
                    }
                    finish(call, conversationId, null)
                } catch (e: Exception) {
                    finish(call, conversationId, e.message ?: "Invalid gateway response")
                }
            }
        })
    }

    private fun replaceLast(message: Message) {
        if (messages.isEmpty()) return
        messages = messages.dropLast(1) + message
        val conversationId = activeConversationId ?: return
        val snapshot = messages
        if (message.status == Status.STREAMING) {
            val now = System.currentTimeMillis()
            if (message.content.length - lastPersistedStreamLength < 96 && now - lastPersistedStreamAt < 600L) return
            lastPersistedStreamLength = message.content.length
            lastPersistedStreamAt = now
        }
        launchPersistence(snapshot, conversationId) {
            repository.saveMessage(conversationId, snapshot.lastIndex, message, touch = message.status != Status.STREAMING)
        }
    }

    private fun finish(call: Call, conversationId: String, error: String?) {
        main.post {
            if (active === call && activeConversationId == conversationId && messages.isNotEmpty()) {
                active = null
                replaceLast(messages.last().copy(
                    status = if (error == null) Status.COMPLETE else Status.INTERRUPTED,
                    note = error.orEmpty(),
                ))
            }
        }
    }

    fun stop() {
        val call = active ?: return
        active = null
        call.cancel()
        if (messages.isNotEmpty()) replaceLast(messages.last().copy(status = Status.INTERRUPTED, note = ""))
    }

    private fun launchPersistence(
        snapshot: List<Message>,
        conversationId: String?,
        refreshConversations: Boolean = false,
        operation: suspend () -> Unit,
    ) {
        val owner = accountId ?: return
        val prefsForAccount = prefs
        val id = conversationId ?: activeConversationId ?: return
        viewModelScope.launch {
            persistenceMutex.withLock {
                val error = withContext(Dispatchers.IO) {
                    try {
                        operation()
                        if (prefsForAccount.contains(recoveryKey(id))) prefsForAccount.edit().remove(recoveryKey(id)).commit()
                        null
                    } catch (failure: Exception) {
                        prefsForAccount.edit().putString(recoveryKey(id), Transcript.save(snapshot)).commit()
                        failure
                    }
                }
                if (accountId == owner) {
                    if (error == null) {
                        if (refreshConversations) {
                            conversations = runCatching { withContext(Dispatchers.IO) { repository.conversations(owner) } }.getOrDefault(conversations)
                        }
                        storageError = ""
                    } else {
                        storageError = "A local storage error occurred. A recovery copy of this conversation was kept."
                    }
                }
            }
        }
    }

    private fun sameTranscript(left: List<Message>, right: List<Message>): Boolean =
        left.size == right.size && left.zip(right).all { (a, b) ->
            a.id == b.id && a.role == b.role && a.content == b.content && a.status == b.status && a.note == b.note
        }

    override fun onCleared() {
        loginCall?.cancel(); loginCall = null; stop()
        super.onCleared()
    }

    private companion object {
        const val ACTIVE_CONVERSATION_KEY = "active_conversation_id"
        const val PERSONALIZATION_KEY = "assistant_personalization_v1"
        fun recoveryKey(conversationId: String) = "room_recovery_$conversationId"
    }
}
