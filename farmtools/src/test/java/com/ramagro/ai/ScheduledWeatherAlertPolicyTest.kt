package com.ramagro.ai

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ScheduledWeatherAlertPolicyTest {
    private val now = Instant.parse("2027-01-02T07:00:00Z").toEpochMilli()
    private val date = LocalDate.parse("2027-01-02")
    private val model = ScheduledWeatherModel(now, now, date, 40.0, 55.0, 30.0, 85, 5.0, 2.0, 42.0)
    private val all = FarmWeatherAlertCategory.entries.toSet()
    private fun categories(m: ScheduledWeatherModel, enabled: Set<FarmWeatherAlertCategory> = all) = ScheduledWeatherAlertPolicy.notices(m, now, enabled).map { it.category }.toSet()
    @Test fun severeWeatherAndSprayingAreIndependentCategories() {
        assertEquals(setOf(FarmWeatherAlertCategory.Rain, FarmWeatherAlertCategory.Wind, FarmWeatherAlertCategory.Heat, FarmWeatherAlertCategory.Frost, FarmWeatherAlertCategory.Spray), categories(model))
        assertEquals(setOf(FarmWeatherAlertCategory.Rain), categories(model, setOf(FarmWeatherAlertCategory.Rain)))
    }
    @Test fun ordinaryRainAndCropStressAreSeparateConservativeOptions() {
        val rainOnly=model.copy(temperatureC=22.0,gustKmh=5.0,nextSixHourRainMm=2.0,
            nextSixHourRainChance=80,nextSixHourMinC=18.0,nextSixHourMaxC=25.0)
        assertEquals(setOf(FarmWeatherAlertCategory.ExpectedRain),categories(rainOnly,setOf(FarmWeatherAlertCategory.ExpectedRain)))
        assertEquals(setOf(FarmWeatherAlertCategory.CropStress),categories(model,setOf(FarmWeatherAlertCategory.CropStress)))
        assertFalse(categories(model).contains(FarmWeatherAlertCategory.CropStress))
    }
    @Test fun missingAndInvalidInputsNeverBecomeZeroOrAdvice() {
        assertTrue(categories(model.copy(temperatureC=null, gustKmh=Double.NaN, nextSixHourRainMm=null,
            nextSixHourRainChance=null, dailyEt0Mm=5.0, nextSixHourMinC=null, nextSixHourMaxC=null)).isEmpty())
        assertTrue(categories(model.copy(temperatureC=null, gustKmh=-1.0, nextSixHourRainMm=-1.0,
            nextSixHourRainChance=101, dailyEt0Mm=Double.NaN, nextSixHourMinC=null, nextSixHourMaxC=null)).isEmpty())
    }
    @Test fun ageAndLocalDateRejectOldFutureOrExpiredModel() {
        assertTrue(categories(model.copy(fetchedAtMs=now-900000)).isEmpty())
        assertTrue(categories(model.copy(fetchedAtMs=now+1)).isEmpty())
        assertTrue(categories(model.copy(modelAtMs=now-7200001)).isEmpty())
        assertTrue(categories(model.copy(modelAtMs=now+1800001)).isEmpty())
        assertTrue(categories(model.copy(date=date.minusDays(1))).isEmpty())
    }
    @Test fun irrigationIsReviewOnlyAndColdDoesNotDuplicateFrost() {
        val m = model.copy(temperatureC=12.0, gustKmh=5.0, nextSixHourRainMm=0.0,
            nextSixHourRainChance=5, nextSixHourMinC=4.0, nextSixHourMaxC=15.0)
        assertEquals(setOf(FarmWeatherAlertCategory.Cold,FarmWeatherAlertCategory.Irrigation), categories(m))
        assertTrue(ScheduledWeatherAlertPolicy.notices(m, now, all).single { it.category == FarmWeatherAlertCategory.Irrigation }.detailEn.contains("no irrigation amount prescribed"))
    }
    @Test fun quietHoursUseIstBoundariesAndCanBeDisabled() {
        fun quiet(utc: String, enabled: Boolean = true) = ScheduledWeatherAlertPolicy.quiet(Instant.parse(utc).toEpochMilli(), enabled)
        assertFalse(quiet("2027-01-02T16:29:00Z")); assertTrue(quiet("2027-01-02T16:30:00Z"))
        assertTrue(quiet("2027-01-02T23:59:00Z")); assertFalse(quiet("2027-01-03T00:30:00Z"))
        assertFalse(quiet("2027-01-02T16:30:00Z", false))
    }
    @Test fun independentTownRevisionAndStableDayKey() {
        val state = ScheduledWeatherAlertState("123", "rev", all, true)
        assertTrue(state.active("123", "rev")); assertFalse(state.active("124", "rev")); assertFalse(state.active("123", "new"))
        assertFalse(state.active(null, null))
        assertEquals("wx_pub_123_heatwave_2027-01-02", ScheduledWeatherAlertPolicy.key("123", "heatwave", date))
        assertEquals("wx_5_heatwave_2027-01-02", ScheduledWeatherAlertPolicy.legacy(5, "heatwave", date))
    }
}
