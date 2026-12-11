package ai.shyly.assistant

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.ThemePreferencesRepository
import ai.shyly.assistant.data.preferences.shouldUseDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ThemePreferencesTest {
    @Test
    fun themeModeFollowsSystemAndExplicitChoices() {
        assertTrue(shouldUseDarkTheme(ShylyThemeMode.SYSTEM, systemIsDark = true))
        assertFalse(shouldUseDarkTheme(ShylyThemeMode.SYSTEM, systemIsDark = false))
        assertFalse(shouldUseDarkTheme(ShylyThemeMode.LIGHT, systemIsDark = true))
        assertTrue(shouldUseDarkTheme(ShylyThemeMode.DARK, systemIsDark = false))
    }

    @Test
    fun selectedThemeSurvivesDataStoreRecreation() = runBlocking {
        val file = File.createTempFile("shyly-theme", ".preferences_pb")
        file.delete()
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val firstStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
            val firstRepository = ThemePreferencesRepository(firstStore)
            assertEquals(ShylyThemeMode.SYSTEM, firstRepository.themeMode.first())
            firstRepository.setThemeMode(ShylyThemeMode.DARK)
            assertEquals(ShylyThemeMode.DARK, firstRepository.themeMode.first())
            scope.coroutineContext[Job]?.cancelAndJoin()

            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val restartedStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
            val restartedRepository = ThemePreferencesRepository(restartedStore)
            assertEquals(ShylyThemeMode.DARK, restartedRepository.themeMode.first())
        } finally {
            scope.coroutineContext[Job]?.cancelAndJoin()
            file.delete()
        }
    }
}
