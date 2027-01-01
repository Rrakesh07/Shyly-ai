package ai.shyly.assistant

import android.Manifest
import android.app.Application
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.shyly.assistant.data.chat.ActionRestorationPolicy
import ai.shyly.assistant.data.chat.ChatDatabase
import ai.shyly.assistant.data.chat.ConversationEntity
import ai.shyly.assistant.data.chat.ConversationRepository
import ai.shyly.assistant.data.chat.LegacyHistoryMigrator
import ai.shyly.assistant.data.chat.MigrationResult
import ai.shyly.assistant.data.chat.RoomActionExecutionRecorder
import ai.shyly.assistant.data.chat.conversationTitle
import ai.shyly.assistant.assistant.AssistantUiState
import ai.shyly.assistant.assistant.GatewayHttpClass
import ai.shyly.assistant.assistant.OrbEmotion
import ai.shyly.assistant.assistant.OrbStateResolver
import ai.shyly.assistant.assistant.StopDisposition
import ai.shyly.assistant.assistant.TurnExecutionPolicy
import ai.shyly.assistant.assistant.TurnRetryPolicy
import ai.shyly.assistant.data.auth.SecureSessionStore
import ai.shyly.assistant.data.auth.StoredSession
import ai.shyly.assistant.data.memory.AssistantMemory
import ai.shyly.assistant.data.personalization.AssistantPersonalization
import ai.shyly.assistant.data.personalization.accountPreferencesName
import ai.shyly.assistant.data.personalization.accountStorageSlot
import ai.shyly.assistant.language.AssistantLanguage
import ai.shyly.assistant.language.LanguageDetector
import ai.shyly.assistant.tools.ToolActivity
import ai.shyly.assistant.tools.ToolCallRequest
import ai.shyly.assistant.tools.ToolConfirmationCoordinator
import ai.shyly.assistant.tools.ToolConfirmationDeadlines
import ai.shyly.assistant.tools.ToolExecutionPhase
import ai.shyly.assistant.tools.ToolOutcomeKind
import ai.shyly.assistant.tools.ToolPipeline
import ai.shyly.assistant.tools.ToolProtocol
import ai.shyly.assistant.tools.ToolRegistry
import ai.shyly.assistant.tools.ToolDependencies
import ai.shyly.assistant.tools.ToolPermission
import ai.shyly.assistant.tools.AndroidAppLauncher
import ai.shyly.assistant.tools.AndroidUrlOpener
import ai.shyly.assistant.tools.AndroidDialerLauncher
import ai.shyly.assistant.tools.AndroidAlarmLauncher
import ai.shyly.assistant.tools.DeviceActionExecutor
import ai.shyly.assistant.agent.AgentExecutor
import ai.shyly.assistant.agent.AgentPlanner
import ai.shyly.assistant.agent.AgentRuntime
import ai.shyly.assistant.agent.AgentTask
import ai.shyly.assistant.agent.AgentBrainStore
import ai.shyly.assistant.agent.AgentLang
import ai.shyly.assistant.agent.GatewayBrain
import ai.shyly.assistant.agent.OpenRouterBrain
import ai.shyly.assistant.agent.PhoneControlService
import ai.shyly.assistant.agent.ShylyAgent
import ai.shyly.assistant.agent.ShylyAgentTools
import ai.shyly.assistant.data.preferences.AssistantPrefsRepository
import ai.shyly.assistant.service.ShylyAccessibilityService
import ai.shyly.assistant.tools.CommandParser
import ai.shyly.assistant.tools.ToolConfirmationRequest
import ai.shyly.assistant.tools.ParsedCommand
import ai.shyly.assistant.tools.OpenMeteoWeatherClient
import ai.shyly.assistant.tools.GatewayTranslationClient
import ai.shyly.assistant.tools.UnavailableWebSearchClient
import ai.shyly.assistant.voice.VoiceState
import java.io.IOException
import java.net.Proxy
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class ChatModel(app: Application) : AndroidViewModel(app) {
    private var prefs: SharedPreferences = app.getSharedPreferences("chat", 0)
    private val database = ChatDatabase.get(app)
    private val repository = ConversationRepository(database)
    private val persistenceMutex = Mutex()
    private var accountId: String? = null
    private var token = ""
    private var refreshToken = ""
    private var tokenExpiresAtMs = 0L
    var signedIn by mutableStateOf(false); private set
    var userEmail by mutableStateOf(""); private set
    var signingIn by mutableStateOf(false); private set
    /** True while a persisted session is being restored on start (AUTH-1). */
    var restoringSession by mutableStateOf(false); private set
    /**
     * Incremented whenever the conversation context changes under the voice
     * layer (open/create/sign-out) so it can stop listening/playback and drop
     * any stale transcript or reply (H5). UI wiring: observe this in a
     * LaunchedEffect and call voiceController.stopAll() when it changes.
     */
    var voiceResetSignal by mutableStateOf(0L); private set
    /** Memory facts left out of the most recent request by the guidance budget (GW-2). */
    var memoryFactsOmitted by mutableStateOf(0); private set
    var loginError by mutableStateOf(""); private set
    var authNotice by mutableStateOf(""); private set
    var storageError by mutableStateOf(""); private set
    /** True when the active conversation failed to load: sending is blocked so a new turn can never overwrite its saved history. */
    var conversationLoadFailed by mutableStateOf(false); private set
    var conversations by mutableStateOf(emptyList<ConversationEntity>()); private set
    var activeConversationId by mutableStateOf<String?>(null); private set
    var messages by mutableStateOf(emptyList<Message>()); private set
    internal var assistantPersonalization by mutableStateOf(AssistantPersonalization()); private set
    internal var assistantMemory by mutableStateOf(AssistantMemory()); private set
    /**
     * Language of the current conversation, exposed for TTS wiring: speak
     * replies with this language (falling back to the voice preference when
     * UNKNOWN). Also mirrored into [uiState].
     */
    internal var currentLanguage by mutableStateOf(AssistantLanguage.UNKNOWN); private set
    internal var uiState by mutableStateOf(AssistantUiState()); private set
    private var voiceStateForUi = VoiceState.IDLE
    private var audioLevelForUi = 0f
    private var voiceErrorForUi = ""
    private var responseTextForUi = ""
    private var loginCall: Call? = null
    private val sessionStore = SecureSessionStore(app)
    private val refreshMutex = Mutex()
    private var refreshJob: Job? = null
    private var restoreJob: Job? = null
    private val main = Handler(Looper.getMainLooper())
    // Bounded transport timeouts: the gateway bounds auth (~5s) and
    // upstream streaming (60s), so silence beyond these limits is a hang,
    // not a slow reply. The per-round call timeout is capped separately.
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(75, TimeUnit.SECONDS).build()
    private val authApi = FirebaseAuthApi(client, BuildConfig.FIREBASE_KEY)
    private var active: Call? = null
    private var activeTurn: Job? = null
    private var turnToken = 0L
    private var toolActivityForUi: ToolActivity? = null
    // Fast-path cache only. The durable source of truth is the Room
    // action_executions journal (write-ahead STARTED before every tool run);
    // this set is rehydrated from it on account load and conversation open so
    // a process death can no longer erase the "action may have run" record.
    private val actionRanMessageIds = mutableSetOf<String>()
    private var activeActionTurnId: String? = null
    private val toolRegistry = ToolRegistry.production(
        ToolDependencies(
            launcher = AndroidAppLauncher(app),
            urlOpener = AndroidUrlOpener(app),
            webSearch = UnavailableWebSearchClient(),
            weather = OpenMeteoWeatherClient(),
            translation = GatewayTranslationClient(
                endpoint = BuildConfig.CHAT_URL,
                tokenProvider = { token.ifBlank { null } },
                client = client,
            ),
            dialer = AndroidDialerLauncher(app),
            alarm = AndroidAlarmLauncher(app),
            device = DeviceActionExecutor(app),
        )
    )
    private val confirmationCoordinator = ToolConfirmationCoordinator()
    private var lastPersistedStreamLength = 0
    private var lastPersistedStreamAt = 0L

    init {
        restorePersistedSession()
    }

    fun signIn(email: String, password: String) = authenticate(email, password, createAccount = false)
    fun signUp(email: String, password: String) = authenticate(email, password, createAccount = true)
    fun clearAuthError() { loginError = ""; authNotice = "" }
    fun showAuthNotice(message: String) { authNotice = message; loginError = "" }
    fun showAuthError(message: String) { loginError = message; authNotice = "" }

    /** Exchanges a Google/GitHub/Facebook credential for a Firebase session. */
    fun signInWithSocial(provider: SocialProvider, credential: String) {
        if (signingIn) return
        if (BuildConfig.FIREBASE_KEY.isEmpty()) {
            loginError = "Firebase Authentication isn't configured for this app."; return
        }
        restoreJob?.cancel(); restoringSession = false
        signingIn = true; loginError = ""; authNotice = "Signing in with ${provider.label}…"
        lateinit var call: Call
        call = authApi.signInWithIdp(provider, credential) { session, error ->
            main.post {
                if (loginCall !== call) return@post
                loginCall = null; authNotice = ""
                if (session == null) {
                    signingIn = false
                    loginError = error ?: "${provider.label} sign-in failed. Please try again."
                } else {
                    val email = session.email.ifBlank { "${provider.label} account" }
                    persistSession(email, session)
                    val slot = accountStorageSlot(session.localId)
                    val accountPrefs = getApplication<Application>()
                        .getSharedPreferences(accountPreferencesName(session.localId), 0)
                    loadAccount(slot, accountPrefs, email, session)
                }
            }
        }
        loginCall = call
    }

    /** Sends a Firebase password-reset email for [email]. */
    fun forgotPassword(email: String) {
        val clean = email.trim()
        if (clean.isEmpty() || !clean.contains('@')) {
            loginError = "Enter your email above, then tap Forgot password."
            return
        }
        if (BuildConfig.FIREBASE_KEY.isEmpty()) {
            loginError = "Firebase Authentication isn't configured for this app."
            return
        }
        loginError = ""
        authNotice = "Sending password-reset email…"
        authApi.sendPasswordReset(clean) { error ->
            main.post {
                if (error == null) {
                    authNotice = "If an account exists for $clean, a password-reset email is on its way. Check your inbox and spam folder."
                } else {
                    authNotice = ""
                    loginError = error
                }
            }
        }
    }

    private fun authenticate(email: String, password: String, createAccount: Boolean) {
        if (signingIn) return
        restoreJob?.cancel(); restoringSession = false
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
                    persistSession(email.trim(), session)
                    val slot = accountStorageSlot(session.localId)
                    val accountPrefs = getApplication<Application>().getSharedPreferences(accountPreferencesName(session.localId), 0)
                    loadAccount(slot, accountPrefs, email.trim(), session)
                }
            }
        }
        call = if (createAccount) authApi.signUp(email, password, callback)
        else authApi.signIn(email, password, callback)
        loginCall = call
    }


    /** Persists the session encrypted (AUTH-1); never logs or plain-stores tokens. */
    private fun persistSession(email: String, session: FirebaseUserSession) {
        if (session.refreshToken.isBlank()) return
        sessionStore.save(
            StoredSession(
                email = email,
                localId = session.localId,
                idToken = session.idToken,
                refreshToken = session.refreshToken,
                expiresAtEpochMs = session.expiresAtEpochMs,
            ),
        )
    }

    private enum class RefreshOutcome { FRESH, REFRESHED, TRANSIENT_FAILURE, PERMANENT_FAILURE, NO_REFRESH_TOKEN }

    /**
     * Restores a persisted session on start (AUTH-1): an unexpired ID token
     * is used directly, an expired/near-expiry one is refreshed first. A
     * permanent refresh failure discards the stored session; a transient
     * (network) failure keeps it for the next launch and lets the user sign
     * in manually meanwhile.
     */
    private fun restorePersistedSession() {
        if (BuildConfig.FIREBASE_KEY.isEmpty()) return
        val stored = runCatching { sessionStore.load() }.getOrNull() ?: return
        restoringSession = true
        // Do not set signingIn: manual sign-in stays available and supersedes restore.
        restoreJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val session = if (stored.idToken.isNotBlank() &&
                !SessionRefreshPolicy.needsRefresh(stored.expiresAtEpochMs, now)
            ) {
                FirebaseUserSession(stored.idToken, stored.localId, stored.refreshToken, stored.expiresAtEpochMs)
            } else {
                when (val outcome = refreshSession(stored.refreshToken)) {
                    is RefreshAttempt.Success -> outcome.session
                    RefreshAttempt.PermanentFailure -> {
                        sessionStore.clear()
                        restoringSession = false
                        loginError = "Your session has expired. Sign in again."
                        return@launch
                    }
                    RefreshAttempt.TransientFailure -> {
                        restoringSession = false
                        loginError = "Couldn't restore your session. Check your connection, or sign in again."
                        return@launch
                    }
                }
            }
            // The user may have signed in manually (or out) while restoring.
            if (signedIn || accountId != null) {
                restoringSession = false
                return@launch
            }
            persistSession(stored.email, session)
            val slot = accountStorageSlot(session.localId)
            val accountPrefs = getApplication<Application>()
                .getSharedPreferences(accountPreferencesName(session.localId), 0)
            loadAccount(slot, accountPrefs, stored.email, session)
        }
    }

    private sealed interface RefreshAttempt {
        data class Success(val session: FirebaseUserSession) : RefreshAttempt
        object TransientFailure : RefreshAttempt
        object PermanentFailure : RefreshAttempt
    }

    /** One secure-token exchange; cancellation cancels the HTTP call. */
    private suspend fun refreshSession(currentRefreshToken: String): RefreshAttempt =
        suspendCancellableCoroutine { continuation ->
            val call = authApi.refresh(currentRefreshToken) { session, _, permanent ->
                if (!continuation.isActive) return@refresh
                continuation.resume(
                    when {
                        session != null -> RefreshAttempt.Success(
                            // Firebase may omit a rotated refresh token; keep the old one then.
                            if (session.refreshToken.isBlank()) {
                                session.copy(refreshToken = currentRefreshToken)
                            } else session,
                        )
                        permanent -> RefreshAttempt.PermanentFailure
                        else -> RefreshAttempt.TransientFailure
                    },
                )
            }
            continuation.invokeOnCancellation { call.cancel() }
        }

    /**
     * Ensures the ID token is fresh, refreshing proactively when it is near
     * expiry (or unconditionally when [force] after a gateway 401).
     * Concurrent callers share one refresh via [refreshMutex].
     */
    private suspend fun ensureFreshToken(force: Boolean): RefreshOutcome = refreshMutex.withLock {
        if (!force && !SessionRefreshPolicy.needsRefresh(tokenExpiresAtMs, System.currentTimeMillis())) {
            return@withLock RefreshOutcome.FRESH
        }
        val currentRefreshToken = refreshToken
        if (currentRefreshToken.isBlank()) return@withLock RefreshOutcome.NO_REFRESH_TOKEN
        when (val outcome = refreshSession(currentRefreshToken)) {
            is RefreshAttempt.Success -> {
                token = outcome.session.idToken
                refreshToken = outcome.session.refreshToken
                tokenExpiresAtMs = outcome.session.expiresAtEpochMs
                if (userEmail.isNotBlank()) persistSession(userEmail, outcome.session)
                scheduleProactiveRefresh()
                RefreshOutcome.REFRESHED
            }
            RefreshAttempt.TransientFailure -> RefreshOutcome.TRANSIENT_FAILURE
            RefreshAttempt.PermanentFailure -> RefreshOutcome.PERMANENT_FAILURE
        }
    }

    /** Schedules a refresh shortly before the ID token expires (AUTH-1). */
    private fun scheduleProactiveRefresh() {
        refreshJob?.cancel()
        if (refreshToken.isBlank() || tokenExpiresAtMs <= 0L) return
        val delayMs = SessionRefreshPolicy.refreshDelayMs(tokenExpiresAtMs, System.currentTimeMillis())
        refreshJob = viewModelScope.launch {
            delay(delayMs)
            if (!signedIn) return@launch
            when (ensureFreshToken(force = false)) {
                RefreshOutcome.PERMANENT_FAILURE, RefreshOutcome.NO_REFRESH_TOKEN -> {
                    signOut()
                    loginError = TurnExecutionPolicy.SESSION_EXPIRED_MESSAGE
                }
                RefreshOutcome.TRANSIENT_FAILURE -> {
                    // Retry once a minute later; the gateway-401 path and the
                    // next turn's ensureFreshToken remain as backstops.
                    delay(60_000L)
                    if (signedIn) scheduleProactiveRefresh()
                }
                else -> scheduleProactiveRefresh() // REFRESHED already rescheduled; harmless to re-arm.
            }
        }
    }

    private fun loadAccount(id: String, accountPreferences: SharedPreferences, email: String, session: FirebaseUserSession) {
        viewModelScope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { loadFromRoom(id, accountPreferences) }
            } catch (failure: Exception) {
                withContext(Dispatchers.IO) { loadFallback(id, accountPreferences, failure) }
            }
            accountId = id
            prefs = accountPreferences
            actionRanMessageIds.clear()
            runCatching { withContext(Dispatchers.IO) { repository.actionTurnMessageIds(loaded.active.id) } }
                .onSuccess { actionRanMessageIds.addAll(it) }
            // DATA-2: old read-only journal rows (weather/translation/search
            // arguments) are pruned; side-effecting rows are kept.
            runCatching { withContext(Dispatchers.IO) { repository.pruneReadOnlyJournal() } }
            assistantPersonalization = AssistantPersonalization.decode(accountPreferences.getString(PERSONALIZATION_KEY, null))
            assistantMemory = AssistantMemory.decode(accountPreferences.getString(MEMORY_KEY, null))
            currentLanguage = assistantMemory.preferredLanguage()
            token = session.idToken
            refreshToken = session.refreshToken
            tokenExpiresAtMs = session.expiresAtEpochMs
            userEmail = email
            activeConversationId = loaded.active.id
            messages = loaded.messages
            conversations = loaded.conversations
            storageError = loaded.notice
            loginError = ""
            prefs.edit().putString(ACTIVE_CONVERSATION_KEY, loaded.active.id).apply()
            signingIn = false
            restoringSession = false
            signedIn = true
            scheduleProactiveRefresh()
            refreshUiState()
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
            if (!recovered.isNullOrEmpty()) {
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
        conversationLoadFailed = false
        responseTextForUi = ""
        voiceResetSignal++
        refreshUiState()
        launchPersistence(emptyList(), id, refreshConversations = true) { repository.createConversation(owner, id, now) }
        return id
    }

    fun openConversation(id: String) {
        val owner = accountId ?: return
        if (id == activeConversationId) return
        stop()
        activeConversationId = id
        messages = emptyList()
        // A repeat control must not replay the previous conversation's reply.
        responseTextForUi = ""
        voiceResetSignal++
        refreshUiState()
        prefs.edit().putString(ACTIVE_CONVERSATION_KEY, id).apply()
        viewModelScope.launch {
            persistenceMutex.withLock {
                val loaded = runCatching { withContext(Dispatchers.IO) { repository.load(owner, id) } }
                if (accountId != owner || activeConversationId != id) return@withLock
                loaded.onSuccess { result ->
                    if (result == null) { conversationLoadFailed = true; storageError = "That conversation is no longer available." }
                    else { messages = result; storageError = ""; conversationLoadFailed = false }
                }.onFailure { conversationLoadFailed = true; storageError = "Couldn't open this conversation. Its saved data was left untouched. Open another conversation or start a new one." }
                // Rehydrate the durable "action may have run" record so a turn
                // interrupted by process death is never offered a retry that
                // could repeat a side effect.
                runCatching { withContext(Dispatchers.IO) { repository.actionTurnMessageIds(id) } }
                    .onSuccess { turnIds -> if (accountId == owner && activeConversationId == id) actionRanMessageIds.addAll(turnIds) }
                // M3: the loaded messages/error must reach uiState, not just
                // the raw fields, or the orb/error line stays stale.
                if (accountId == owner && activeConversationId == id) refreshUiState()
            }
        }
    }

    fun renameConversation(id: String, title: String) {
        val owner = accountId ?: return
        val clean = title.trim().take(80)
        if (clean.isEmpty()) return
        conversations = conversations.map { if (it.id == id) it.copy(title = clean, titleIsCustom = true) else it }
        // No recovery snapshot for rename: the active conversation's messages
        // must never be restored over the renamed conversation.
        launchPersistence(emptyList(), id, refreshConversations = true) {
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
                    // DATA-2: a deleted conversation must not survive in the
                    // recovery snapshot or the legacy history copy.
                    val editor = accountPreferences.edit().remove(recoveryKey(id))
                    if (id == "legacy-${owner.take(24)}") {
                        editor.putBoolean("legacy_chat_deleted", true).remove("history")
                    }
                    editor.commit()
                    repository.conversations(owner)
                } }
                if (accountId != owner) return@withLock
                outcome.onSuccess { remaining ->
                    conversations = remaining
                    if (wasActive) {
                        if (remaining.isEmpty()) createConversation()
                        else openConversation(remaining.first().id)
                    }
                    refreshUiState()
                }.onFailure { storageError = "Couldn't delete this conversation. It remains saved."; refreshUiState() }
            }
        }
    }

    fun signOut() {
        loginCall?.cancel(); loginCall = null; signingIn = false
        restoreJob?.cancel(); restoreJob = null
        refreshJob?.cancel(); refreshJob = null
        restoringSession = false
        // AUTH-2: forget the persisted refresh token (ciphertext + Keystore
        // key) so sign-out cannot be silently undone by a restart restore.
        sessionStore.clear()
        refreshToken = ""; tokenExpiresAtMs = 0L
        voiceResetSignal++
        stop(); token = ""; userEmail = ""; accountId = null; activeConversationId = null
        signedIn = false; messages = emptyList(); conversations = emptyList(); storageError = ""
        // Do not carry one account's action history into another account.
        actionRanMessageIds.clear()
        activeActionTurnId = null
        assistantPersonalization = AssistantPersonalization()
        assistantMemory = AssistantMemory()
        currentLanguage = AssistantLanguage.UNKNOWN
        // Do not leave a previous account's or voice session's UI state behind:
        // the voice Compose effect may leave composition before reporting idle.
        voiceStateForUi = VoiceState.IDLE
        audioLevelForUi = 0f
        voiceErrorForUi = ""
        responseTextForUi = ""
        toolActivityForUi = null
        confirmationCoordinator.invalidatePending()
        refreshUiState(partialTranscript = "")
    }

    /** Called by the voice layer whenever its observable state changes. */
    internal fun onVoiceUiStateChanged(
        state: VoiceState,
        audioLevel: Float,
        partialTranscript: String = "",
        voiceError: String = "",
        responseText: String = "",
    ) {
        voiceStateForUi = state
        audioLevelForUi = audioLevel
        voiceErrorForUi = voiceError
        responseTextForUi = responseText
        // A voice error (including confirmation deadline expiry) must not leave
        // a stale prompt that could still approve a later action.
        if (state == VoiceState.ERROR) confirmationCoordinator.invalidatePending()
        refreshUiState(partialTranscript = partialTranscript)
    }

    internal fun approveToolConfirmation(requestId: Long) {
        if (confirmationCoordinator.approve(requestId)) refreshUiState()
    }

    internal fun denyToolConfirmation(requestId: Long) {
        if (confirmationCoordinator.deny(requestId)) refreshUiState()
    }

    private suspend fun awaitToolConfirmation(request: ToolConfirmationRequest): Boolean {
        val prompt = confirmationCoordinator.begin(request)
        refreshUiState()
        return try {
            confirmationCoordinator.awaitDecision(prompt.id)
        } finally {
            confirmationCoordinator.clearIfCurrent(prompt.id)
            refreshUiState()
        }
    }

    /**
     * Checks whether an Android permission required by a tool is both declared
     * in the manifest and currently granted at runtime. Failing closed: if the
     * permission isn't declared or isn't granted, the tool cannot run.
     *
     * SET_ALARM is a normal Android permission (protectionLevel=normal), auto-
     * granted at install time when declared in the manifest. checkSelfPermission
     * still verifies that declaration, so a missing manifest entry fails closed.
     */
    private fun permissionGranted(permission: ToolPermission): Boolean {
        val app = getApplication<Application>()
        return when (permission) {
            ToolPermission.NONE -> true
            ToolPermission.SET_ALARM -> {
                ContextCompat.checkSelfPermission(
                    app,
                    SET_ALARM_PERMISSION,
                ) == PackageManager.PERMISSION_GRANTED
            }
            ToolPermission.MICROPHONE -> {
                val manifestPermission = Manifest.permission.RECORD_AUDIO
                ContextCompat.checkSelfPermission(app, manifestPermission) == PackageManager.PERMISSION_GRANTED
            }
            ToolPermission.CALL_PHONE -> {
                // No production tool uses CALL_PHONE any more (open_dialer uses
                // ACTION_DIAL and needs no call permission); fail closed if a
                // tool ever declares it without the manifest permission.
                val manifestPermission = Manifest.permission.CALL_PHONE
                ContextCompat.checkSelfPermission(app, manifestPermission) == PackageManager.PERMISSION_GRANTED
            }
            ToolPermission.READ_CONTACTS -> {
                val manifestPermission = Manifest.permission.READ_CONTACTS
                ContextCompat.checkSelfPermission(app, manifestPermission) == PackageManager.PERMISSION_GRANTED
            }
            ToolPermission.READ_EXTERNAL_STORAGE -> {
                val manifestPermission = Manifest.permission.READ_EXTERNAL_STORAGE
                ContextCompat.checkSelfPermission(app, manifestPermission) == PackageManager.PERMISSION_GRANTED
            }
            ToolPermission.WRITE_EXTERNAL_STORAGE -> {
                val manifestPermission = Manifest.permission.WRITE_EXTERNAL_STORAGE
                ContextCompat.checkSelfPermission(app, manifestPermission) == PackageManager.PERMISSION_GRANTED
            }
            ToolPermission.WRITE_SETTINGS -> {
                // Special grant, not a runtime permission: the user allows
                // "modify system settings" on a dedicated settings screen.
                android.provider.Settings.System.canWrite(app)
            }
        }
    }

    internal fun updateAssistantMemory(value: AssistantMemory) {
        if (!signedIn || accountId == null) return
        val clean = value.sanitized()
        assistantMemory = clean
        // DATA-4: commit(), not apply(), so a delete-all (or any memory edit)
        // survives immediate process death. A fully cleared memory removes
        // the key instead of leaving an encoded empty object behind.
        if (clean == AssistantMemory()) prefs.edit().remove(MEMORY_KEY).commit()
        else prefs.edit().putString(MEMORY_KEY, clean.encode()).commit()
        // Clearing the preference resets the active language too: detection
        // on the next send decides again from scratch.
        currentLanguage = clean.preferredLanguage()
        refreshUiState()
    }

    private fun refreshUiState(partialTranscript: String = uiState.partialTranscript) {
        val last = messages.lastOrNull()
        val emotion = OrbStateResolver.resolve(
            voiceState = voiceStateForUi,
            isStreaming = last?.status == Status.STREAMING,
            lastMessageNote = last?.note.orEmpty(),
            lastAssistantText = last?.content.orEmpty(),
            recentlyCompleted = last?.status == Status.COMPLETE,
            toolActivity = toolActivityForUi,
        )
        uiState = uiState.copy(
            orbEmotion = emotion,
            voiceState = voiceStateForUi,
            audioLevel = audioLevelForUi,
            partialTranscript = partialTranscript,
            isStreaming = last?.status == Status.STREAMING,
            currentLanguage = currentLanguage,
            preferredLanguage = assistantMemory.preferredLanguage(),
            toolActivity = toolActivityForUi,
            pendingConfirmation = confirmationCoordinator.currentPrompt(),
            // One channel for the UI: a voice error wins over a message note.
            lastError = voiceErrorForUi.ifBlank { last?.note.orEmpty() },
            responseText = responseTextForUi,
        )
    }

    fun updateAssistantPersonalization(value: AssistantPersonalization) {
        if (!signedIn || accountId == null) return
        val clean = value.sanitized()
        assistantPersonalization = clean
        prefs.edit().putString(PERSONALIZATION_KEY, clean.encode()).commit()
    }

    fun clearAssistantPersonalization() {
        if (!signedIn || accountId == null) return
        prefs.edit().remove(PERSONALIZATION_KEY).commit()
        assistantPersonalization = AssistantPersonalization()
    }

    fun send(text: String): Boolean {
        if (text.isBlank() || !signedIn || conversationLoadFailed || active != null || activeTurn?.isActive == true) return false
        val clean = text.trim()
        // H4: a stale voice error must not keep showing once the user sends.
        voiceErrorForUi = ""
        currentLanguage = LanguageDetector.resolvePreferred(
            preferred = assistantMemory.preferredLanguage(),
            detected = LanguageDetector.detect(clean),
        )
        refreshUiState()
        // On-device phone commands run locally first: they work even when
        // the AI provider is down, and confirmation still goes through the
        // same pipeline gate as gateway tool calls.
        // Agent Hands fast-paths (YouTube tap-to-play, WhatsApp send,
        // call + SIM, tap/type/scroll) run only when the user turned
        // Agent Hands on AND enabled the accessibility service.
        val agentTask = AgentPlanner.parse(clean)
        if (agentTask != null && agentHandsReady()) return runAgentTask(clean, agentTask)
        if (agentTask is AgentTask.TapText || agentTask is AgentTask.TypeText ||
            agentTask is AgentTask.Scroll || agentTask is AgentTask.Swipe ||
            agentTask is AgentTask.ReadScreen || agentTask is AgentTask.Global ||
            agentTask is AgentTask.TranslateText || agentTask is AgentTask.DetectLanguage ||
            agentTask is AgentTask.SmartReplies || agentTask is AgentTask.LearnedSkills) {
            return runAgentTask(clean, agentTask)
        }
        val parsed = CommandParser.parse(clean)
        if (parsed != null) return runLocalCommand(clean, parsed)
        // 5.1 Shyly Agent loop (Rakesh's Agent code): explicit "agent …"
        // or multi-step in-app tasks run the 20-step LLM tool loop when
        // Agent Hands is on. Deterministic fast-paths above win first.
        if (agentHandsReady() && ShylyAgentTools.looksLikeAgentTask(clean)) {
            return runAgentLoop(clean)
        }
        return requestReply(messages + Message("user", clean))
    }


    private fun agentHandsReady(): Boolean {
        val app = getApplication<Application>()
        if (!ShylyAccessibilityService.isConnected()) return false
        // DataStore value is mirrored synchronously for the send() gate.
        return runCatching {
            app.getSharedPreferences("shyly_agent_gate", 0).getBoolean("agent_hands", false)
        }.getOrDefault(false)
    }

    private fun runAgentTask(clean: String, task: AgentTask): Boolean {
        val owner = accountId ?: return false
        val conversationId = activeConversationId ?: return false
        val assistant = Message("assistant", "", Status.STREAMING)
        responseTextForUi = ""
        messages = messages + Message("user", clean) + assistant
        refreshUiState()
        val snapshot = messages
        launchPersistence(snapshot, conversationId, refreshConversations = true) {
            repository.beginTurn(owner, conversationId, snapshot.dropLast(1), assistant, null)
        }
        val token = ++turnToken
        activeActionTurnId = assistant.id
        activeTurn = viewModelScope.launch {
            try {
                val executor = AgentExecutor(getApplication<Application>()) { label, details ->
                    awaitToolConfirmation(ToolConfirmationRequest("agent_hands", label, details))
                }
                val brainOnly = task is AgentTask.TranslateText || task is AgentTask.DetectLanguage ||
                    task is AgentTask.SmartReplies || task is AgentTask.LearnedSkills
                val text = if (!agentHandsReady() && task !is AgentTask.Global && !brainOnly) {
                    "Turn on Agent Hands first: Shyly Settings > Agent Hands on, then Accessibility settings > Installed apps > SHYLY AI > On. Then ask again."
                } else {
                    executor.run(task)
                }
                if (turnToken == token) {
                    replaceLast(assistant.copy(content = text, status = Status.COMPLETE, note = ""))
                }
            } catch (cancelled: CancellationException) {
                AgentRuntime.requestStop()
                throw cancelled
            } catch (failure: Exception) {
                if (turnToken == token) {
                    replaceLast(assistant.copy(
                        content = "Agent task failed: " + (failure.message ?: "unknown error"),
                        status = Status.COMPLETE, note = "",
                    ))
                }
            } finally {
                if (turnToken == token) activeTurn = null
            }
        }
        return true
    }

    /**
     * 5.1 agent loop turn: Gemini gateway brain by default, optional
     * OpenRouter brain from Settings (encrypted key). Confirmations go
     * through the same premium Shyly dialog as every sensitive action.
     */
    private fun runAgentLoop(clean: String): Boolean {
        val owner = accountId ?: return false
        val conversationId = activeConversationId ?: return false
        val assistant = Message("assistant", "", Status.STREAMING)
        responseTextForUi = ""
        messages = messages + Message("user", clean) + assistant
        refreshUiState()
        val snapshot = messages
        launchPersistence(snapshot, conversationId, refreshConversations = true) {
            repository.beginTurn(owner, conversationId, snapshot.dropLast(1), assistant, null)
        }
        val token = ++turnToken
        activeActionTurnId = assistant.id
        activeTurn = viewModelScope.launch {
            PhoneControlService.confirmHandler = { label, details ->
                awaitToolConfirmation(ToolConfirmationRequest("shyly_agent", label, details))
            }
            try {
                val app = getApplication<Application>()
                val store = AgentBrainStore(app)
                val brain = if (store.openRouterReady()) {
                    OpenRouterBrain(store.url, store.model, store.loadKey().orEmpty())
                } else {
                    ensureFreshToken(force = false)
                    GatewayBrain(tokenProvider = { this@ChatModel.token.takeIf { it.isNotBlank() } })
                }
                val agent = ShylyAgent(
                    context = app,
                    brain = brain,
                    lang = AgentLang.from(currentLanguage),
                )
                val text = agent.run(clean)
                if (turnToken == token) {
                    responseTextForUi = text
                    replaceLast(assistant.copy(content = text, status = Status.COMPLETE, note = ""))
                }
            } catch (cancelled: CancellationException) {
                AgentRuntime.requestStop()
                throw cancelled
            } catch (failure: Exception) {
                if (turnToken == token) {
                    replaceLast(assistant.copy(
                        content = "Agent task failed: " + (failure.message ?: "unknown error"),
                        status = Status.COMPLETE, note = "",
                    ))
                }
            } finally {
                PhoneControlService.confirmHandler = null
                if (turnToken == token) activeTurn = null
            }
        }
        return true
    }

    private fun runLocalCommand(clean: String, parsed: ParsedCommand): Boolean {
        val owner = accountId ?: return false
        val conversationId = activeConversationId ?: return false
        val assistant = Message("assistant", "", Status.STREAMING)
        responseTextForUi = ""
        messages = messages + Message("user", clean) + assistant
        refreshUiState()
        val snapshot = messages
        launchPersistence(snapshot, conversationId, refreshConversations = true) {
            repository.beginTurn(owner, conversationId, snapshot.dropLast(1), assistant, null)
        }
        val token = ++turnToken
        activeActionTurnId = assistant.id
        activeTurn = viewModelScope.launch {
            try {
                val pipeline = ToolPipeline(
                    registry = toolRegistry,
                    hasPermission = { perm -> permissionGranted(perm) },
                    confirm = { request -> awaitToolConfirmation(request) },
                    confirmationTimeoutMs = ToolConfirmationDeadlines.DECISION_WINDOW_MS,
                    recorder = RoomActionExecutionRecorder(
                        dao = database.actionExecutionDao(),
                        conversationId = { conversationId },
                        turnMessageId = { assistant.id },
                    ),
                )
                val args = org.json.JSONObject()
                parsed.args.forEach { (k, v) -> args.put(k, v) }
                val result = pipeline.execute(
                    listOf(ToolCallRequest("local-" + assistant.id, parsed.toolName, args)),
                ) { activity ->
                    toolActivityForUi = activity
                    refreshUiState()
                }
                val text = result.fatalReason
                    ?: result.outcomes.firstOrNull()?.message
                    ?: "I couldn't run that command."
                if (turnToken == token) {
                    toolActivityForUi = null
                    replaceLast(assistant.copy(content = text, status = Status.COMPLETE, note = ""))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (turnToken == token) {
                    toolActivityForUi = null
                    replaceLast(assistant.copy(
                        content = "That command failed: " + (failure.message ?: "unknown error"),
                        status = Status.COMPLETE, note = "",
                    ))
                }
            } finally {
                if (turnToken == token) {
                    activeTurn = null
                    if (toolActivityForUi != null) { toolActivityForUi = null; refreshUiState() }
                }
            }
        }
        return true
    }

    fun retry() {
        val failed = messages.lastOrNull() ?: return
        val previousRole = messages.getOrNull(messages.lastIndex - 1)?.role
        // Durable-first check: after a process restart the in-memory set is
        // empty, so consult the journal-derived cache is not enough on its own;
        // the cache is rehydrated on load/open, and this guard also refuses
        // when the journal was never consulted for this conversation.
        if (!TurnRetryPolicy.canRetry(failed.status, previousRole, actionRanMessageIds.contains(failed.id))) return
        val conversationId = activeConversationId ?: return
        val owner = accountId ?: return
        viewModelScope.launch {
            // Fail closed: if the durable journal cannot be read we cannot prove
            // no action ran, so no retry is offered. The in-memory set is only a
            // fast path and is never trusted on its own after a restart.
            val mayHaveRun = runCatching {
                withContext(Dispatchers.IO) { repository.turnMayHaveRunAction(conversationId, failed.id) }
            }.getOrDefault(true)
            if (mayHaveRun) {
                actionRanMessageIds += failed.id
                return@launch
            }
            if (accountId != owner || activeConversationId != conversationId) return@launch
            if (messages.lastOrNull()?.id != failed.id) return@launch
            voiceErrorForUi = ""
            requestReply(messages.dropLast(1), removeMessageId = failed.id)
        }
    }

    private data class TurnState(
        val token: Long,
        val conversationId: String,
        val history: List<Message>,
        val assistantId: String,
        val guidance: String,
        // GW-1 budgets shared across the turn's gateway rounds.
        var remainingGatewayMs: Long = TurnExecutionPolicy.MAX_TURN_GATEWAY_MS,
        var streamedChars: Int = 0,
        var separatorPending: Boolean = false,
    )

    private sealed interface RoundResult {
        /** Gateway returned 401: the session was cleared and the user must sign in again. */
        object SignedOut : RoundResult

        /** Gateway or transport failed before a usable round completed. */
        data class Failed(val message: String, val retryable: Boolean = true) : RoundResult

        /** One streamed gateway response completed. Tool outcomes are handled by [runTurn]. */
        data class Completed(val text: String, val toolCalls: List<ToolCallRequest>) : RoundResult
    }

    private fun requestReply(history: List<Message>, removeMessageId: String? = null): Boolean {
        val owner = accountId ?: return false
        val conversationId = activeConversationId ?: return false
        if (!signedIn || active != null || activeTurn?.isActive == true || BuildConfig.CHAT_URL.isEmpty()) return false
        val assistant = Message("assistant", "", Status.STREAMING)
        lastPersistedStreamLength = 0
        lastPersistedStreamAt = System.currentTimeMillis()
        // A new turn supersedes any previous spoken reply: hide the old Repeat
        // control immediately, including when this is a voice-submitted turn
        // (the voice layer repopulates responseText when it starts speaking).
        responseTextForUi = ""
        messages = history + assistant
        refreshUiState()
        val snapshot = messages
        launchPersistence(snapshot, conversationId, refreshConversations = true) {
            repository.beginTurn(owner, conversationId, history, assistant, removeMessageId)
        }
        // GW-2: budget guidance explicitly instead of concatenating and
        // letting it be silently truncated. The language instruction leads
        // and is never cut; personalization is small and fixed; memory facts
        // get whatever budget remains, whole facts only, with the omitted
        // count exposed for the UI.
        val languageInstruction = LanguageDetector.replyInstruction(currentLanguage)
        val personalization = assistantPersonalization.requestGuidance()
        val memoryBudget = Transcript.GUIDANCE_CHAR_BUDGET -
            languageInstruction.length - personalization.length - 2
        val memory = assistantMemory.guidance(memoryBudget.coerceAtLeast(0))
        memoryFactsOmitted = memory.omitted
        val guidance = listOf(languageInstruction, personalization, memory.text)
            .filter { it.isNotBlank() }.joinToString(" ")
        val token = ++turnToken
        val turn = TurnState(token, conversationId, history, assistant.id, guidance)
        activeTurn = viewModelScope.launch {
            try {
                runTurn(turn)
            } catch (cancelled: CancellationException) {
                // Cancellation while a tool was running leaves an UNCERTAIN
                // journal row (recorded by the pipeline); the durable record,
                // not this in-memory set, protects the turn after restart.
                throw cancelled
            } catch (failure: Exception) {
                if (failure is IOException) {
                    val gatewayFailure = TurnExecutionPolicy.transportFailure(failure)
                    failTurn(turn, gatewayFailure.displayMessage, retryable = gatewayFailure.retryable)
                } else {
                    failTurn(turn, "Something went wrong while answering. Please try again.")
                }
            } finally {
                if (turnToken == token) {
                    activeTurn = null
                    active = null
                    if (toolActivityForUi != null) {
                        toolActivityForUi = null
                        refreshUiState()
                    }
                }
            }
        }
        return true
    }

    /**
     * A turn is at most four gateway responses: up to three tool rounds, then a
     * natural-language answer. Tool protocol rows stay in [protocol] only and
     * are never shown or persisted.
     */
    private suspend fun runTurn(turn: TurnState) {
        // AUTH-1: refresh proactively if the ID token is near expiry. A
        // transient failure still attempts the turn (the 401 path retries
        // the refresh once); a permanent failure ends the session honestly.
        when (ensureFreshToken(force = false)) {
            RefreshOutcome.PERMANENT_FAILURE -> {
                postAndAwait {
                    if (turnToken == turn.token) {
                        signOut()
                        loginError = TurnExecutionPolicy.SESSION_EXPIRED_MESSAGE
                    }
                }
                return
            }
            else -> Unit
        }
        val definitions = toolRegistry.definitions()
        val tools = definitions.takeIf { it.length() > 0 }
        activeActionTurnId = turn.assistantId
        val pipeline = ToolPipeline(
            registry = toolRegistry,
            // Step 2: real Android permission wiring. Fail-closed: a tool can
            // only run when its required Android permission is both declared in
            // the manifest and currently granted at runtime.
            hasPermission = { perm -> permissionGranted(perm) },
            confirm = { request -> awaitToolConfirmation(request) },
            confirmationTimeoutMs = ToolConfirmationDeadlines.DECISION_WINDOW_MS,
            // Write-ahead journal: a durable STARTED row is committed before
            // any tool runs, so process death cannot lose the record.
            recorder = RoomActionExecutionRecorder(
                dao = database.actionExecutionDao(),
                conversationId = { turn.conversationId },
                turnMessageId = { activeActionTurnId },
            ),
        )
        val protocol = mutableListOf<JSONObject>()
        while (true) {
            if (turn.remainingGatewayMs <= 0L) {
                failTurn(turn, TurnExecutionPolicy.TURN_DEADLINE_MESSAGE)
                return
            }
            val body = try {
                Transcript.request(turn.history, turn.guidance, tools, protocol)
                    .toRequestBody("application/json; charset=utf-8".toMediaType())
            } catch (_: Exception) {
                failTurn(turn, "This conversation is too long to send safely. Start a new chat to continue.", retryable = false)
                return
            }
            when (val round = performRound(turn, body)) {
                RoundResult.SignedOut -> return
                is RoundResult.Failed -> { failTurn(turn, round.message, retryable = round.retryable); return }
                is RoundResult.Completed -> {
                    if (round.toolCalls.isEmpty()) {
                        completeTurn(turn)
                        return
                    }
                    if (tools == null) {
                        completeTurn(turn, "I couldn't use that action.")
                        return
                    }
                    if (!pipeline.canExecuteRound()) {
                        completeTurn(turn, ToolPipeline.ROUND_LIMIT)
                        return
                    }
                    val result = pipeline.execute(round.toolCalls) { activity ->
                        if (turnToken == turn.token) {
                            // RUNNING is emitted only after the durable STARTED
                            // row is written and immediately before execute().
                            // From this point the side effect may have happened,
                            // so even a stop() before the outcome returns must
                            // never make the turn retryable.
                            if (activity?.phase == ToolExecutionPhase.RUNNING) {
                                actionRanMessageIds += turn.assistantId
                            }
                            toolActivityForUi = activity
                            refreshUiState()
                        }
                    }
                    if (result.fatalReason != null) {
                        completeTurn(turn, result.fatalReason)
                        return
                    }
                    // Any outcome that may have run (including UNCERTAIN timeout
                    // and CANCELLED interruption) makes the turn non-retryable.
                    if (TurnExecutionPolicy.anyOutcomeMayHaveRun(result)) {
                        actionRanMessageIds += turn.assistantId
                    }
                    // A timeout/cancelled tool may not have finished. Report it
                    // honestly and stop the turn instead of treating it as done
                    // or feeding an uncertain result back as a success.
                    val uncertainMessage = TurnExecutionPolicy.uncertainOutcomeMessage(result)
                    if (uncertainMessage != null) {
                        failTurn(turn, uncertainMessage, afterActionMessage = uncertainMessage)
                        return
                    }
                    // Text before a tool call and text after it are separate
                    // paragraphs, not one run-on bubble (GW-3).
                    if (round.text.isNotBlank()) turn.separatorPending = true
                    protocol += ToolProtocol.assistantMessage(round.text, result.outcomes.map { it.call })
                    for (outcome in result.outcomes) {
                        protocol += ToolProtocol.toolMessage(outcome.call.id, ToolProtocol.resultText(outcome))
                    }
                }
            }
        }
    }

    /**
     * One gateway round. On 401 the session is refreshed once and the same
     * round retried with the new token before giving up (AUTH-1); the
     * request body is a repeatable string body and a 401 means the gateway
     * did not process the round, so no tool action can be repeated by this.
     * The round is bounded by the turn's remaining gateway budget (GW-1):
     * an OkHttp call timeout aborts a blocked/slow-drip read, and the stream
     * reader caps lines/chars/deadline.
     */
    private suspend fun performRound(
        turn: TurnState,
        body: RequestBody,
        allowAuthRetry: Boolean = true,
    ): RoundResult {
        val roundStartedMs = System.currentTimeMillis()
        val budgetMs = turn.remainingGatewayMs
            .coerceIn(1L, TurnExecutionPolicy.MAX_GATEWAY_ROUND_MS)
        val call = client.newCall(GatewayTransport.postNdjson(BuildConfig.CHAT_URL, token, body))
        call.timeout().timeout(budgetMs, TimeUnit.MILLISECONDS)
        active = call
        var recursedForAuthRetry = false
        try {
            val response = withContext(Dispatchers.IO) { call.execute() }
            var needsAuthRetry = false
            val result = response.use {
                when (TurnExecutionPolicy.classifyHttpStatus(it.code)) {
                    GatewayHttpClass.SESSION_EXPIRED -> {
                        if (allowAuthRetry) {
                            // Refresh + retry after this response is closed.
                            needsAuthRetry = true
                            return@use RoundResult.SignedOut
                        }
                        main.post {
                            if (turnToken == turn.token) {
                                signOut()
                                loginError = TurnExecutionPolicy.SESSION_EXPIRED_MESSAGE
                            }
                        }
                        return@use RoundResult.SignedOut
                    }
                    GatewayHttpClass.FAILURE -> {
                        // The gateway's JSON error body carries a stable
                        // code (rate_limited, upstream_timeout, ...). Read
                        // it only when small; never log or show it raw.
                        val errorCode = runCatching {
                            val body = it.body
                            if (body != null && body.contentLength() in 1..8192) {
                                JSONObject(body.string()).optString("code").takeIf { c -> c.isNotBlank() }
                            } else {
                                null
                            }
                        }.getOrNull()
                        val retryAfter = it.header("Retry-After")?.toLongOrNull()
                        val gatewayFailure =
                            TurnExecutionPolicy.httpFailure(it.code, errorCode, retryAfter)
                        return@use RoundResult.Failed(
                            gatewayFailure.displayMessage,
                            retryable = gatewayFailure.retryable,
                        )
                    }
                    GatewayHttpClass.SUCCESS -> Unit
                }
                val source = it.body?.source() ?: throw IOException("Empty response")
                val text = StringBuilder()
                val toolCalls = mutableListOf<ToolCallRequest>()
                val limits = StreamLimits(
                    maxDeltaChars = (TurnExecutionPolicy.MAX_TURN_STREAMED_CHARS - turn.streamedChars)
                        .coerceAtLeast(0),
                    deadlineNanos = System.nanoTime() +
                        (budgetMs - (System.currentTimeMillis() - roundStartedMs)).coerceAtLeast(0L) * 1_000_000L,
                )
                withContext(Dispatchers.IO) {
                    readStream(source, limits) { event ->
                        when (event) {
                            is GatewayEvent.Delta -> {
                                text.append(event.text)
                                turn.streamedChars += event.text.length
                                var chunk = event.text
                                if (turn.separatorPending && chunk.isNotBlank()) {
                                    if (!chunk.startsWith("\n")) chunk = "\n\n" + chunk
                                    turn.separatorPending = false
                                }
                                val delivered = chunk
                                main.post { if (isCurrent(turn)) appendToTurn(turn, delivered) }
                            }
                            is GatewayEvent.ToolCall -> toolCalls += event.call
                            GatewayEvent.Done -> Unit
                        }
                    }
                }
                RoundResult.Completed(text.toString(), toolCalls)
            }
            if (!needsAuthRetry) return result
            // Charge this attempt's time, then refresh once and retry the
            // round. The recursive call charges its own time in its finally.
            turn.remainingGatewayMs =
                (turn.remainingGatewayMs - (System.currentTimeMillis() - roundStartedMs)).coerceAtLeast(0L)
            recursedForAuthRetry = true
            return when (ensureFreshToken(force = true)) {
                RefreshOutcome.REFRESHED, RefreshOutcome.FRESH ->
                    performRound(turn, body, allowAuthRetry = false)
                RefreshOutcome.TRANSIENT_FAILURE -> RoundResult.Failed(
                    "Your session couldn't be refreshed. Check your connection and try again.",
                )
                RefreshOutcome.PERMANENT_FAILURE, RefreshOutcome.NO_REFRESH_TOKEN -> {
                    main.post {
                        if (turnToken == turn.token) {
                            signOut()
                            loginError = TurnExecutionPolicy.SESSION_EXPIRED_MESSAGE
                        }
                    }
                    RoundResult.SignedOut
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            // OkHttp reports call.cancel() as an IOException("Canceled"). If the
            // coroutine itself was cancelled (user pressed Stop), propagate
            // cancellation instead of turning it into a retryable failure.
            if (!currentCoroutineContext().isActive) throw CancellationException("Cancelled", failure)
            val elapsedMs = System.currentTimeMillis() - roundStartedMs
            return if (elapsedMs >= budgetMs) {
                val gatewayFailure = TurnExecutionPolicy.timeoutFailure()
                RoundResult.Failed(gatewayFailure.displayMessage, retryable = gatewayFailure.retryable)
            } else {
                val gatewayFailure = TurnExecutionPolicy.transportFailure(failure)
                RoundResult.Failed(gatewayFailure.displayMessage, retryable = gatewayFailure.retryable)
            }
        } finally {
            if (!recursedForAuthRetry) {
                turn.remainingGatewayMs =
                    (turn.remainingGatewayMs - (System.currentTimeMillis() - roundStartedMs)).coerceAtLeast(0L)
            }
            if (active === call) active = null
        }
    }

    private fun isCurrent(turn: TurnState): Boolean =
        turnToken == turn.token && activeConversationId == turn.conversationId &&
            messages.lastOrNull()?.id == turn.assistantId

    private fun appendToTurn(turn: TurnState, text: String) {
        if (!isCurrent(turn)) return
        val last = messages.last()
        replaceLast(last.copy(content = last.content + text))
    }

    private fun replaceLast(message: Message) {
        if (messages.isEmpty()) return
        messages = messages.dropLast(1) + message
        refreshUiState()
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

    private suspend fun completeTurn(turn: TurnState, appendix: String = "") {
        postAndAwait {
            if (!isCurrent(turn)) return@postAndAwait
            val last = messages.last()
            val content = if (appendix.isBlank()) last.content else {
                listOf(last.content, appendix).filter { it.isNotBlank() }.joinToString("\n\n")
            }
            toolActivityForUi = null
            if (content.isBlank()) {
                // GW-3: an empty successful reply is a failure, not a blank
                // COMPLETE bubble. INTERRUPTED offers Retry unless an action
                // already ran, in which case it completes with honest wording.
                if (actionRanMessageIds.contains(turn.assistantId)) {
                    replaceLast(
                        last.copy(
                            content = TurnExecutionPolicy.afterActionMessage(
                                "The action ran, but the AI service returned an empty reply.",
                            ),
                            status = Status.COMPLETE,
                            note = "",
                        ),
                    )
                } else {
                    replaceLast(
                        last.copy(status = Status.INTERRUPTED, note = TurnExecutionPolicy.EMPTY_REPLY_MESSAGE),
                    )
                }
            } else {
                replaceLast(last.copy(content = content, status = Status.COMPLETE, note = ""))
            }
        }
    }

    /**
     * A failure after any action ran is not retryable: retrying could repeat it.
     * [afterActionMessage] lets uncertain tool outcomes report their own honest
     * message instead of claiming the connection failed.
     */
    private suspend fun failTurn(
        turn: TurnState,
        message: String,
        afterActionMessage: String? = null,
        retryable: Boolean = true,
    ) {
        postAndAwait {
            if (!isCurrent(turn)) return@postAndAwait
            val last = messages.last()
            toolActivityForUi = null
            if (actionRanMessageIds.contains(turn.assistantId) || !retryable) {
                // GW-4: report the actual failure reason, not always a lost
                // connection, plus that the action was not repeated. A
                // non-retryable failure with no action ran completes with
                // the plain reason and offers no futile Retry.
                val suffix = afterActionMessage?.trim()?.ifBlank { null }
                    ?: if (actionRanMessageIds.contains(turn.assistantId)) {
                        TurnExecutionPolicy.afterActionMessage(message)
                    } else {
                        message
                    }
                val content = listOf(last.content, suffix)
                    .filter { it.isNotBlank() }.joinToString("\n\n")
                replaceLast(last.copy(content = content, status = Status.COMPLETE, note = ""))
            } else {
                replaceLast(last.copy(status = Status.INTERRUPTED, note = message))
            }
        }
    }

    /**
     * Applies a UI mutation after every delta already posted by the stream
     * reader, so a final status can never be overwritten by a late chunk.
     */
    private suspend fun postAndAwait(block: () -> Unit) {
        suspendCancellableCoroutine { continuation ->
            main.post {
                try {
                    block()
                    if (continuation.isActive) continuation.resume(Unit)
                } catch (failure: Throwable) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        }
    }

    fun stop() {
        val call = active
        val job = activeTurn
        val wasRunning = call != null || job?.isActive == true
        // The pipeline reports RUNNING while a tool is in flight. Cancellation
        // is delivered asynchronously, so mark the turn as may-have-run right
        // here before the UI decides whether Retry is safe to offer.
        val actionInFlight = toolActivityForUi?.phase == ToolExecutionPhase.RUNNING
        turnToken++
        active = null
        activeTurn = null
        call?.cancel()
        job?.cancel()
        confirmationCoordinator.invalidatePending()
        toolActivityForUi = null
        // Never rewrite a completed history row just because stop() was called
        // while idle (openConversation/signOut/createConversation all call it).
        if (messages.isNotEmpty()) {
            val last = messages.last()
            val streaming = last.status == Status.STREAMING
            if (actionInFlight) actionRanMessageIds += last.id
            val actionMayHaveRun = actionInFlight || actionRanMessageIds.contains(last.id)
            when (TurnRetryPolicy.stopDisposition(wasRunning && streaming, actionMayHaveRun)) {
                StopDisposition.LEAVE_UNCHANGED -> Unit
                StopDisposition.INTERRUPT -> replaceLast(last.copy(status = Status.INTERRUPTED, note = ""))
                StopDisposition.COMPLETE_WITH_ACTION_NOTE -> {
                    // A turn that ran or was running an action must not offer
                    // Retry, which could repeat the side effect. An in-flight
                    // action's outcome is unknown, so say so honestly.
                    val suffix = if (actionInFlight) {
                        "Stopped while an action was running. It may not have finished, so I won't repeat it automatically."
                    } else {
                        "Stopped during an action. Completed actions were not repeated."
                    }
                    val content = listOf(last.content, suffix)
                        .filter { it.isNotBlank() }.joinToString("\n\n")
                    replaceLast(last.copy(content = content, status = Status.COMPLETE, note = ""))
                }
            }
        }
        refreshUiState()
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
                        // An empty snapshot must never become a recovery copy:
                        // restoring it would clear the conversation's history.
                        if (snapshot.isNotEmpty()) {
                            prefsForAccount.edit().putString(recoveryKey(id), Transcript.save(snapshot)).commit()
                        }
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
        loginCall?.cancel(); loginCall = null
        refreshJob?.cancel(); restoreJob?.cancel()
        stop()
        super.onCleared()
    }

    private companion object {
        const val ACTIVE_CONVERSATION_KEY = "active_conversation_id"
        const val PERSONALIZATION_KEY = "assistant_personalization_v1"
        const val MEMORY_KEY = "assistant_memory_v1"
        const val SET_ALARM_PERMISSION = "com.android.alarm.permission.SET_ALARM"
        fun recoveryKey(conversationId: String) = "room_recovery_$conversationId"
    }
}
