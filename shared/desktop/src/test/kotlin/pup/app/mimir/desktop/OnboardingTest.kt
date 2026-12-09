package pup.app.mimir.desktop

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class OnboardingTest {
    @Test fun blankOrExistingFolderIsUsableMissingOneIsNot() {
        val dir = Files.createTempDirectory("mimir-rom")
        assertTrue(isUsableFolder(""))
        assertTrue(isUsableFolder(dir.toString()))
        assertFalse(isUsableFolder(dir.resolve("missing").toString()))
        Files.delete(dir)
    }
    @Test fun newPreferencesStartNotOnboardedAndSurviveASaveAndLoad() {
        val storage = AppStorage(Files.createTempDirectory("mimir-state"))
        assertFalse(storage.loadPreferences().onboarded)
        storage.savePreferences(storage.loadPreferences().copy(onboarded = true, romFolder = "/roms"))
        val loaded = storage.loadPreferences()
        assertTrue(loaded.onboarded); assertEquals("/roms", loaded.romFolder)
    }
    @Test fun preferencesFromAnOlderVersionStillLoad() {
        val dir = Files.createTempDirectory("mimir-state")
        Files.writeString(dir.resolve("preferences.json"), """{"theme":"dark","cpuThreads":2}""")
        val loaded = AppStorage(dir).loadPreferences()
        assertEquals("dark", loaded.theme); assertFalse(loaded.onboarded); assertEquals("", loaded.romFolder)
    }
}
