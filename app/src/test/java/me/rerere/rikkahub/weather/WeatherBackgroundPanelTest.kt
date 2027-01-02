package me.rerere.rikkahub.weather

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import me.rerere.rikkahub.ui.pages.weather.WeatherBackgroundSettingsContent
import me.rerere.rikkahub.ui.pages.weather.weatherBackgroundCanEnable
import me.rerere.rikkahub.ui.pages.weather.weatherBackgroundCanStop
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
class WeatherBackgroundPanelTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun defaultOffDoesNotScheduleUntilAnExplicitTapAndStatusNeedsActualResult() {
        var enabled = 0
        var disabled = 0
        var status by mutableStateOf(WeatherBackgroundState.Off)
        compose.setContent { MaterialTheme {
            WeatherBackgroundSettingsContent(status, "Fixture town", true, true, false,
                { enabled++ }, { disabled++ }, { error("Already selected") })
        } }
        compose.onNodeWithTag("weather_background_real_state").assertTextContains("Off", substring = true)
        compose.onNodeWithTag("weather_background_enable").assertIsEnabled()
        compose.runOnIdle { assertEquals(0, enabled) }
        compose.onNodeWithTag("weather_background_enable").performClick()
        compose.runOnIdle { assertEquals(1, enabled) }
        // A mere tap never claims registered; only the actual caller result can move state.
        compose.onNodeWithTag("weather_background_real_state").assertTextContains("Off", substring = true)
        compose.runOnIdle { status = WeatherBackgroundState.Pending }
        compose.onNodeWithTag("weather_background_enable").assertDoesNotExist()
        compose.onNodeWithTag("weather_background_disable").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, disabled) }
    }

    @Test fun approximateAreaOnlyOffersPublicTownPickerAndNeverAutoGrants() {
        var chosen = 0
        compose.setContent { MaterialTheme {
            WeatherBackgroundSettingsContent(WeatherBackgroundState.NoPublicTown, "Approximate area",
                false, true, false, { error("Cannot enable") }, { error("Nothing enabled") }, { chosen++ })
        } }
        compose.onNodeWithTag("weather_background_enable").assertDoesNotExist()
        compose.onNodeWithTag("weather_background_choose_public_town").assertIsEnabled()
        compose.runOnIdle { assertEquals(0, chosen) }
        compose.onNodeWithTag("weather_background_choose_public_town").performClick()
        compose.runOnIdle { assertEquals(1, chosen) }
    }

    @Test fun changedSelectionCannotEnableButMayStillStopOldSchedule() {
        var state by mutableStateOf(WeatherBackgroundState.SchedulerUnavailable)
        compose.setContent { MaterialTheme {
            WeatherBackgroundSettingsContent(state, "Former town", true, false, false,
                { error("Stale review must not enable") }, {}, {})
        } }
        compose.onNodeWithTag("weather_background_enable").assertIsNotEnabled()
        compose.onNodeWithTag("weather_background_disable").assertIsEnabled()
        compose.runOnIdle { state = WeatherBackgroundState.ConsentSaveFailed }
        compose.onNodeWithTag("weather_background_real_state").assertTextContains("Could not save", substring = true)
        assertFalse(weatherBackgroundCanEnable(WeatherBackgroundState.Pending, true, true, false))
        assertFalse(weatherBackgroundCanEnable(WeatherBackgroundState.Off, true, false, false))
        assertTrue(weatherBackgroundCanStop(WeatherBackgroundState.ConsentSaveFailed, false))
    }
}
