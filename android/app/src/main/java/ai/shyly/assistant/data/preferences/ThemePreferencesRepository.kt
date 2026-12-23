package ai.shyly.assistant.data.preferences

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

enum class ShylyThemeMode(val storedValue: String, val title: String, val description: String) {
    SYSTEM("system", "System default", "Follow your phone's appearance"),
    LIGHT("light", "Light mode", "Bright, soft glass surfaces"),
    DARK("dark", "Dark mode", "Deep navy with cool lighting"),
    ;

    companion object {
        // Default is dark navy (Rakesh design); a saved choice always wins.
        fun fromStoredValue(value: String?): ShylyThemeMode = entries.firstOrNull { it.storedValue == value } ?: DARK
    }
}

internal fun shouldUseDarkTheme(mode: ShylyThemeMode, systemIsDark: Boolean): Boolean = when (mode) {
    ShylyThemeMode.SYSTEM -> systemIsDark
    ShylyThemeMode.LIGHT -> false
    ShylyThemeMode.DARK -> true
}

internal val Context.shylyPreferencesDataStore by preferencesDataStore(name = "shyly_preferences")

class ThemePreferencesRepository(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.shylyPreferencesDataStore)

    private val themeModeKey = stringPreferencesKey("theme_mode")

    val themeMode = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> ShylyThemeMode.fromStoredValue(preferences[themeModeKey]) }

    suspend fun setThemeMode(mode: ShylyThemeMode) {
        // A corrupted/unwritable DataStore must degrade, not crash (reads
        // already catch IOException the same way).
        runCatching { dataStore.edit { preferences -> preferences[themeModeKey] = mode.storedValue } }
            .onFailure { if (it !is IOException) throw it }
    }
}

class ThemeViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = ThemePreferencesRepository(app)

    val themeMode = repository.themeMode.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ShylyThemeMode.DARK,
    )

    fun setThemeMode(mode: ShylyThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }
}


data class VoicePreferences(
    val languageTag: String = "",
    val speechRate: Float = 1f,
    val voiceName: String = "",
)

class VoicePreferencesRepository(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.shylyPreferencesDataStore)

    private val languageKey = stringPreferencesKey("voice_language_tag")
    private val speechRateKey = floatPreferencesKey("voice_speech_rate")
    private val voiceNameKey = stringPreferencesKey("voice_name")

    val preferences = dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { values ->
            VoicePreferences(
                languageTag = values[languageKey].orEmpty(),
                speechRate = values[speechRateKey]?.coerceIn(0.6f, 1.6f) ?: 1f,
                voiceName = values[voiceNameKey].orEmpty(),
            )
        }

    suspend fun setLanguage(tag: String) {
        runCatching { dataStore.edit { it[languageKey] = tag } }.onFailure { if (it !is IOException) throw it }
    }

    suspend fun setSpeechRate(rate: Float) {
        runCatching { dataStore.edit { it[speechRateKey] = rate.coerceIn(0.6f, 1.6f) } }.onFailure { if (it !is IOException) throw it }
    }

    suspend fun setVoice(name: String) {
        runCatching { dataStore.edit { it[voiceNameKey] = name } }.onFailure { if (it !is IOException) throw it }
    }
}

class VoicePreferencesViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = VoicePreferencesRepository(app)
    val preferences = repository.preferences.stateIn(viewModelScope, SharingStarted.Eagerly, VoicePreferences())

    fun setLanguage(tag: String) { viewModelScope.launch { repository.setLanguage(tag) } }
    fun setSpeechRate(rate: Float) { viewModelScope.launch { repository.setSpeechRate(rate) } }
    fun setVoice(name: String) { viewModelScope.launch { repository.setVoice(name) } }
}
