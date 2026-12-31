package me.rerere.rikkahub.ui.theme

import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostThemeDefaultsTest {
    @Test
    fun freshStableDefaultsAreDarkNeutralAndNotWallpaperDependent() {
        val defaults = hostThemeDefaults("stable")
        assertEquals(ColorMode.DARK, defaults.colorModeOrDefault(null))
        assertFalse(defaults.dynamicColorOrDefault(null))
        assertEquals("black", defaults.presetIdOrDefault(null))
        assertEquals("black", findPresetTheme(defaults.presetId).id)
        assertEquals(ColorMode.DARK, defaults.colorModeOrDefault("unknown"))
    }

    @Test
    fun storedLightSystemDarkAndPresetSelectionsStillWin() {
        val defaults = hostThemeDefaults("stable")
        for (mode in ColorMode.entries) {
            assertEquals(mode, defaults.colorModeOrDefault(mode.name))
        }
        assertTrue(defaults.dynamicColorOrDefault(true))
        assertFalse(defaults.dynamicColorOrDefault(false))
        assertEquals("ocean", defaults.presetIdOrDefault("ocean"))
        assertEquals("nightsky_blue", defaults.presetIdOrDefault("nightsky_blue"))
    }

    @Test
    fun devDefaultsRemainSystemAndDynamic() {
        val defaults = hostThemeDefaults("dev")
        assertEquals(ColorMode.SYSTEM, defaults.colorModeOrDefault(null))
        assertTrue(defaults.dynamicColorOrDefault(null))
        assertEquals(PresetThemes.first().id, defaults.presetIdOrDefault(null))
        assertEquals(ColorMode.LIGHT, defaults.colorModeOrDefault("LIGHT"))
    }

    @Test
    fun settingsModelUsesEditionDefaultsWithoutChangingExplicitChoices() {
        val defaults = hostThemeDefaults()
        assertEquals(defaults.dynamicColor, Settings().dynamicColor)
        assertEquals(defaults.presetId, Settings().themeId)
        val explicit = Settings(dynamicColor = true, themeId = "ocean")
        assertTrue(explicit.dynamicColor)
        assertEquals("ocean", explicit.themeId)
    }
}
