package ai.shyly.assistant.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** Conversation language choice. AUTO lets per-message detection decide. */
enum class LanguageMode(val storedValue: String, val title: String) {
    AUTO("auto", "Auto"),
    EN("en", "English"),
    HI("hi", "Hindi"),
    NE("ne", "Nepali"),
    BHO("bho", "Bhojpuri"),
    ;

    companion object {
        fun fromStoredValue(value: String?): LanguageMode =
            entries.firstOrNull { it.storedValue == value } ?: AUTO
    }
}

/**
 * Assistant / Command-Hub preferences (SHYLY AI 2.0.0).
 *
 * [glassBlur] is a blur radius in dp (0..48); real blur needs API 31+, below
 * that callers fall back to translucent fill. [glassTint] is 0..1 (cool cyan
 * to violet). [liveEnabled] defaults to false: the realtime/live voice mode
 * is opt-in only, and its API key is never stored here (secure storage only).
 */
data class AssistantPrefs(
    val glassBlur: Float = DEFAULT_GLASS_BLUR,
    val glassTint: Float = DEFAULT_GLASS_TINT,
    val languageMode: LanguageMode = LanguageMode.AUTO,
    val confirmCalls: Boolean = true,
    val confirmMessages: Boolean = true,
    val dynamicColor: Boolean = false,
    val amoled: Boolean = false,
    val onboardingDone: Boolean = false,
    val liveEnabled: Boolean = false,
    val agentHandsEnabled: Boolean = false,
) {
    companion object {
        const val DEFAULT_GLASS_BLUR: Float = 24f
        const val MAX_GLASS_BLUR: Float = 48f
        const val DEFAULT_GLASS_TINT: Float = 0.35f
    }
}

/**
 * DataStore-backed [AssistantPrefs], following the existing pattern in
 * [ThemePreferencesRepository]: same `shyly_preferences` store, IOException
 * on read degrades to defaults, IOException on write is swallowed so a
 * corrupted/unwritable store never crashes the UI.
 */
class AssistantPrefsRepository(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.shylyPreferencesDataStore)

    private val glassBlurKey = floatPreferencesKey("assistant_glass_blur")
    private val glassTintKey = floatPreferencesKey("assistant_glass_tint")
    private val languageModeKey = stringPreferencesKey("assistant_language_mode")
    private val confirmCallsKey = booleanPreferencesKey("assistant_confirm_calls")
    private val confirmMessagesKey = booleanPreferencesKey("assistant_confirm_messages")
    private val dynamicColorKey = booleanPreferencesKey("assistant_dynamic_color")
    private val amoledKey = booleanPreferencesKey("assistant_amoled")
    private val onboardingDoneKey = booleanPreferencesKey("assistant_onboarding_done")
    private val liveEnabledKey = booleanPreferencesKey("assistant_live_enabled")
    private val agentHandsKey = booleanPreferencesKey("assistant_agent_hands")

    val prefs: Flow<AssistantPrefs> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { values ->
            AssistantPrefs(
                glassBlur = (values[glassBlurKey] ?: AssistantPrefs.DEFAULT_GLASS_BLUR)
                    .coerceIn(0f, AssistantPrefs.MAX_GLASS_BLUR),
                glassTint = (values[glassTintKey] ?: AssistantPrefs.DEFAULT_GLASS_TINT)
                    .coerceIn(0f, 1f),
                languageMode = LanguageMode.fromStoredValue(values[languageModeKey]),
                confirmCalls = values[confirmCallsKey] ?: true,
                confirmMessages = values[confirmMessagesKey] ?: true,
                dynamicColor = values[dynamicColorKey] ?: false,
                amoled = values[amoledKey] ?: false,
                onboardingDone = values[onboardingDoneKey] ?: false,
                liveEnabled = values[liveEnabledKey] ?: false,
                agentHandsEnabled = values[agentHandsKey] ?: false,
            )
        }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        runCatching { dataStore.edit(block) }
            .onFailure { if (it !is IOException) throw it }
    }

    suspend fun setGlassBlur(value: Float) =
        edit { it[glassBlurKey] = value.coerceIn(0f, AssistantPrefs.MAX_GLASS_BLUR) }

    suspend fun setGlassTint(value: Float) =
        edit { it[glassTintKey] = value.coerceIn(0f, 1f) }

    suspend fun setLanguageMode(mode: LanguageMode) =
        edit { it[languageModeKey] = mode.storedValue }

    suspend fun setConfirmCalls(value: Boolean) = edit { it[confirmCallsKey] = value }

    suspend fun setConfirmMessages(value: Boolean) = edit { it[confirmMessagesKey] = value }

    suspend fun setDynamicColor(value: Boolean) = edit { it[dynamicColorKey] = value }

    suspend fun setAmoled(value: Boolean) = edit { it[amoledKey] = value }

    suspend fun setOnboardingDone(value: Boolean) = edit { it[onboardingDoneKey] = value }

    suspend fun setLiveEnabled(value: Boolean) = edit { it[liveEnabledKey] = value }

    suspend fun setAgentHandsEnabled(value: Boolean) = edit { it[agentHandsKey] = value }
}
