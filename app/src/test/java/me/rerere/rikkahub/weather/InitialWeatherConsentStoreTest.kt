package me.rerere.rikkahub.weather

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class InitialWeatherConsentStoreTest {
    private lateinit var context: Context

    @Before fun reset() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun malformedLegacyWeatherSettingsDoNotStartLocationOrBreakManualSelection() {
        val prefs = context.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE)
        prefs.edit().putString("initial_weather_consent_at", "invalid").commit()
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
        WeatherAndroid.allowInitialLocation(context)
        prefs.edit().putString("initial_weather_attempt_count_v2", "invalid").commit()
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
        prefs.edit().putBoolean("initial_weather_active_claim_v3", true).commit()
        WeatherAndroid.releaseInitialLocation(context, "stale")
        val repo = WeatherAndroid.repository(context)
        val place = WeatherPlace(1L, "Jaipur", "Rajasthan", "India", 26.9, 75.8)
        repo.choose(place)
        assertEquals(place, repo.selectedPlace())
    }

    @Test fun grantedPermissionAloneDoesNotArmWeather() {
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
    }

    @Test fun oneAreaConsentAllowsAtMostThreeDurableSpacedAttempts() {
        val now = 1_000_000L
        WeatherAndroid.allowInitialLocation(context, now)
        assertNotNull(WeatherAndroid.claimInitialLocation(context, true, now))
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 59_999L))
        assertNotNull(WeatherAndroid.claimInitialLocation(context, true, now + 60_000L))
        assertNotNull(WeatherAndroid.claimInitialLocation(context, true, now + 120_000L))
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 180_000L))
    }

    @Test fun legacyConsentRemainsOneShotAndExpiryDoesNotReplay() {
        val now = 1_000_000L
        context.getSharedPreferences("lastchat_weather_v1", Context.MODE_PRIVATE)
            .edit().putLong("initial_weather_consent_at", now).commit()
        assertNotNull(WeatherAndroid.claimInitialLocation(context, true, now))
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 60_000L))
        WeatherAndroid.allowInitialLocation(context, now)
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 1_800_001L))
    }

    @Test fun successClearsPendingRetryAndPersistsArea() {
        val now = 1_000_000L
        WeatherAndroid.allowInitialLocation(context, now)
        val claim = requireNotNull(WeatherAndroid.claimInitialLocation(context, true, now))
        val area = approximateWeatherPlace(27.123, 76.678, "Current area")!!
        assertTrue(WeatherAndroid.chooseInitialLocation(context, area, claim))
        assertEquals(area, WeatherAndroid.repository(context).selectedPlace())
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 60_000L))
    }

    @Test fun denialConsumesConsentAndLaterGrantCannotReplay() {
        WeatherAndroid.allowInitialLocation(context)
        assertNull(WeatherAndroid.claimInitialLocation(context, false))
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
    }

    @Test fun manualPlaceClearsPendingConsentAndCannotBeOverwritten() {
        WeatherAndroid.allowInitialLocation(context)
        val manual = WeatherPlace(1L, "Jaipur", "Rajasthan", "India", 26.9, 75.8)
        val automatic = approximateWeatherPlace(27.123, 76.678, "Current area")!!
        val repo = WeatherAndroid.repository(context)
        val claim = requireNotNull(WeatherAndroid.claimInitialLocation(context, true))
        repo.choose(manual)
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
        assertFalse(WeatherAndroid.chooseInitialLocation(context, automatic, claim))
        assertEquals(manual, repo.selectedPlace())
    }

    @Test fun selectionRevisionSurvivesRepositoryRecreationAndChangesAfterReselection() {
        val first = WeatherAndroid.repository(context)
        val city = WeatherPlace(1L, "Jaipur", "Rajasthan", "India", 26.9, 75.8)
        val other = city.copy(id = 2L, name = "Sikar", latitude = 27.6)
        first.choose(city)
        val initial = first.selection()
        assertEquals(initial, WeatherAndroid.repository(context).selection())
        first.choose(other)
        first.choose(city)
        val reselected = WeatherAndroid.repository(context).selection()
        assertEquals(city, reselected.place)
        assertNotEquals(initial, reselected)
        first.forget()
        assertNull(first.selection().place)
        first.choose(city)
        assertNotEquals(reselected, WeatherAndroid.repository(context).selection())
    }
    @Test fun forgettingClearsPendingConsent() {
        WeatherAndroid.allowInitialLocation(context)
        WeatherAndroid.repository(context).forget()
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
    }
    @Test fun forgettingOrSkippingRejectsAnAlreadyReservedLateCallback() {
        val automatic = approximateWeatherPlace(27.123, 76.678, "Current area")!!
        val repo = WeatherAndroid.repository(context)
        WeatherAndroid.allowInitialLocation(context)
        val first = requireNotNull(WeatherAndroid.claimInitialLocation(context, true))
        repo.forget()
        assertFalse(WeatherAndroid.chooseInitialLocation(context, automatic, first))
        assertNull(repo.selectedPlace())
        WeatherAndroid.allowInitialLocation(context)
        val second = requireNotNull(WeatherAndroid.claimInitialLocation(context, true))
        WeatherAndroid.cancelInitialLocation(context)
        assertFalse(WeatherAndroid.chooseInitialLocation(context, automatic, second))
        assertNull(WeatherAndroid.claimInitialLocation(context, true))
    }
    @Test fun releasingAnOldClaimDoesNotCancelNewAttempt() {
        val now = 1_000_000L
        val area = approximateWeatherPlace(27.123, 76.678, "Current area")!!
        WeatherAndroid.allowInitialLocation(context, now)
        val first = requireNotNull(WeatherAndroid.claimInitialLocation(context, true, now))
        val next = requireNotNull(WeatherAndroid.claimInitialLocation(context, true, now + 60_000))
        WeatherAndroid.releaseInitialLocation(context, first)
        assertFalse(WeatherAndroid.chooseInitialLocation(context, area, first))
        assertTrue(WeatherAndroid.chooseInitialLocation(context, area, next))
    }
    @Test fun wizardOneShotConsentCannotReplayAfterTimeoutAndCanBeRetriedOnlyByNewAction() {
        val now = 1_000_000L
        WeatherAndroid.allowInitialLocation(context, now, maxAttempts = 1)
        val first = requireNotNull(WeatherAndroid.claimInitialLocation(context, true, now))
        WeatherAndroid.releaseInitialLocation(context, first)
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 60_000L))
        WeatherAndroid.allowInitialLocation(context, now + 61_000L, maxAttempts = 1)
        val second = requireNotNull(WeatherAndroid.claimInitialLocation(context, true, now + 61_000L))
        val area = approximateWeatherPlace(27.123, 76.678, "Current area")!!
        assertFalse(WeatherAndroid.chooseInitialLocation(context, area, first))
        assertTrue(WeatherAndroid.chooseInitialLocation(context, area, second))
        assertEquals(area, WeatherAndroid.repository(context).selectedPlace())
        assertNull(WeatherAndroid.claimInitialLocation(context, true, now + 122_000L))
    }

}
