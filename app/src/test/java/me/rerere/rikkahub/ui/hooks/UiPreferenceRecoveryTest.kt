package me.rerere.rikkahub.ui.hooks

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.ui.theme.hostThemeDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class UiPreferenceRecoveryTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun malformedInitialUiPreferencesDoNotCrashOrRewriteSavedValues() {
        val ctx = ui.activity
        val prefs = ctx.getSharedPreferences("rikkahub.preferences", Context.MODE_PRIVATE)
        val flagKey = "test_wrong_type_ui_flag"
        try {
            assertTrue(prefs.edit().putInt("colorMode", 1).putString(flagKey, "true").commit())
            lateinit var mode: MutableState<ColorMode>
            lateinit var flag: MutableState<Boolean>
            ui.setContent {
                mode = rememberColorMode()
                flag = rememberSharedPreferenceBoolean(flagKey, false)
            }
            ui.runOnIdle {
                assertEquals(hostThemeDefaults().colorMode, mode.value)
                assertFalse(flag.value)
                assertEquals(1, prefs.all["colorMode"])
                assertEquals("true", prefs.all[flagKey])
                assertEquals(hostThemeDefaults().colorMode.name, ctx.readStringPreference("colorMode", hostThemeDefaults().colorMode.name))
                assertFalse(ctx.readBooleanPreference(flagKey, false))
                // Explicit user choices are still saved immediately.
                mode.value = ColorMode.LIGHT
                flag.value = true
                assertEquals("LIGHT", prefs.getString("colorMode", null))
                assertTrue(prefs.getBoolean(flagKey, false))
            }
            // A bad legacy value arriving while the screen is open is also
            // covered by the preference listener, not only first composition.
            ui.runOnIdle {
                prefs.edit().putInt("colorMode", 2).putInt(flagKey, 1).apply()
            }
            ui.waitForIdle()
            ui.runOnIdle {
                assertEquals(hostThemeDefaults().colorMode, mode.value)
                assertFalse(flag.value)
                assertEquals(2, prefs.all["colorMode"])
                assertEquals(1, prefs.all[flagKey])
            }
        } finally {
            prefs.edit().remove("colorMode").remove(flagKey).commit()
        }
    }

    @Test fun freshMissingPreferenceUsesNormalDefaultAndNeverWritesIt() {
        val ctx = ui.activity
        val prefs = ctx.getSharedPreferences("rikkahub.preferences", Context.MODE_PRIVATE)
        val testKey = "test_absent_ui_preference"
        assertTrue(prefs.edit().remove(testKey).commit())
        lateinit var flag: MutableState<Boolean>
        ui.setContent {
            flag = rememberSharedPreferenceBoolean(testKey, true)
        }
        ui.runOnIdle {
            assertTrue(flag.value)
            assertTrue(ctx.readBooleanPreference(testKey, true))
            assertFalse(prefs.contains(testKey))
        }
    }
}
