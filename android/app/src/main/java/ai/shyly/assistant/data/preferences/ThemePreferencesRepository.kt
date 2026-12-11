package ai.shyly.assistant.data.preferences

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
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
        fun fromStoredValue(value: String?): ShylyThemeMode = entries.firstOrNull { it.storedValue == value } ?: SYSTEM
    }
}

internal fun shouldUseDarkTheme(mode: ShylyThemeMode, systemIsDark: Boolean): Boolean = when (mode) {
    ShylyThemeMode.SYSTEM -> systemIsDark
    ShylyThemeMode.LIGHT -> false
    ShylyThemeMode.DARK -> true
}

private val Context.shylyPreferencesDataStore by preferencesDataStore(name = "shyly_preferences")

class ThemePreferencesRepository(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.shylyPreferencesDataStore)

    private val themeModeKey = stringPreferencesKey("theme_mode")

    val themeMode = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> ShylyThemeMode.fromStoredValue(preferences[themeModeKey]) }

    suspend fun setThemeMode(mode: ShylyThemeMode) {
        dataStore.edit { preferences -> preferences[themeModeKey] = mode.storedValue }
    }
}

class ThemeViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = ThemePreferencesRepository(app)

    val themeMode = repository.themeMode.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ShylyThemeMode.SYSTEM,
    )

    fun setThemeMode(mode: ShylyThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }
}
