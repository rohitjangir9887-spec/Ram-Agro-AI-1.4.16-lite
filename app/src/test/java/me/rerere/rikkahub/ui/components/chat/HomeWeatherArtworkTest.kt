package me.rerere.rikkahub.ui.components.chat

import me.rerere.rikkahub.weather.WeatherKind
import org.junit.Assert.*
import org.junit.Test

class HomeWeatherArtworkTest {
    @Test fun freshClearDayAndNightUseSunAndMoonButUnknownDaylightStaysNeutral() {
        assertEquals(HomeWeatherArt.Sun, homeWeatherArt(WeatherKind.Clear, true, true))
        assertEquals(HomeWeatherArt.Moon, homeWeatherArt(WeatherKind.Clear, false, true))
        assertEquals(HomeWeatherArt.Neutral, homeWeatherArt(WeatherKind.Clear, null, true))
        assertEquals(HomeWeatherArt.SunCloud, homeWeatherArt(WeatherKind.PartlyCloudy, true, true))
        assertEquals(HomeWeatherArt.MoonCloud, homeWeatherArt(WeatherKind.PartlyCloudy, false, true))
    }

    @Test fun onlyVerifiedFreshConditionsCanTriggerRainOrStormArtwork() {
        assertEquals(HomeWeatherArt.Rain, homeWeatherArt(WeatherKind.Rain, false, true))
        assertEquals(HomeWeatherArt.Storm, homeWeatherArt(WeatherKind.Thunderstorm, true, true))
        assertEquals(HomeWeatherArt.Snow, homeWeatherArt(WeatherKind.Snow, true, true))
        for (kind in WeatherKind.entries) {
            assertEquals(HomeWeatherArt.Neutral, homeWeatherArt(kind, true, false))
        }
        assertEquals(HomeWeatherArt.Neutral, homeWeatherArt(null, true, true))
        assertEquals(HomeWeatherArt.Neutral, homeWeatherArt(WeatherKind.Unknown, false, true))
    }

    @Test fun dayNightAndWeatherTonesAreDistinctWithoutInventingACondition() {
        assertEquals(HomeWeatherTone.RainDay, homeWeatherTone(HomeWeatherArt.Rain, true))
        assertEquals(HomeWeatherTone.RainNight, homeWeatherTone(HomeWeatherArt.Rain, false))
        assertEquals(HomeWeatherTone.OvercastNight, homeWeatherTone(HomeWeatherArt.Cloud, false))
        assertNotEquals(homeWeatherAccent(HomeWeatherTone.Sunshine), homeWeatherAccent(HomeWeatherTone.RainDay))
        assertNotEquals(homeWeatherAccent(HomeWeatherTone.RainDay), homeWeatherAccent(HomeWeatherTone.RainNight))
        assertEquals(HomeWeatherTone.Neutral, homeWeatherTone(HomeWeatherArt.Neutral, true))
    }

    @Test fun motionStopsForOffscreenUnfocusedPowerSaverAndReducedMotion() {
        assertTrue(homeWeatherMotionAllowed(HomeWeatherArt.Rain, true, true, true, false))
        assertFalse(homeWeatherMotionAllowed(HomeWeatherArt.Rain, false, true, true, false))
        assertFalse(homeWeatherMotionAllowed(HomeWeatherArt.Rain, true, false, true, false))
        assertFalse(homeWeatherMotionAllowed(HomeWeatherArt.Rain, true, true, false, false))
        assertFalse(homeWeatherMotionAllowed(HomeWeatherArt.Rain, true, true, true, true))
        assertFalse(homeWeatherMotionAllowed(HomeWeatherArt.Neutral, true, true, true, false))
    }

    @Test fun dropletsActuallyAdvanceAndRemainWithinTheirLoop() {
        assertTrue(homeWeatherDropProgress(.4f, 0) > homeWeatherDropProgress(.1f, 0))
        assertNotEquals(homeWeatherDropProgress(.25f, 0), homeWeatherDropProgress(.25f, 1))
        for (index in 0..3) for (phase in listOf(-1f, 0f, .8f, 1f, 2f, Float.NaN))
            assertTrue(homeWeatherDropProgress(phase, index) in 0f..1f)
    }
}
