package me.rerere.rikkahub.ui.pages.weather

import me.rerere.rikkahub.weather.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class WeatherPresentationTest {
    private val rise=LocalDateTime.parse("2026-04-12T06:00")
    private val set=rise.plusHours(12)

    @Test fun daylightUsesPlaceTimesAndHasNoFakeNightPosition() {
        assertNull(daylightPosition(null,rise,set)); assertNull(daylightPosition(rise,null,set))
        assertNull(daylightPosition(rise,rise,rise)); assertNull(daylightPosition(rise.minusMinutes(1),rise,set))
        assertNull(daylightPosition(set.plusMinutes(1),rise,set))
        assertEquals(0f,daylightPosition(rise,rise,set)!!,0f)
        assertEquals(.5f,daylightPosition(rise.plusHours(6),rise,set)!!,0f)
        assertEquals(1f,daylightPosition(set,rise,set)!!,0f)
    }
    @Test fun samplesSpanActualRequestedPeriodWithoutInventingOrDuplicatingHours() {
        assertEquals(listOf(0,2,4,7,9,11), summaryPoints((0..11).toList(),6))
        val all=summaryPoints((0..23).toList(),6)
        assertEquals(0,all.first()); assertEquals(23,all.last()); assertEquals(6,all.distinct().size)
        assertEquals(emptyList<Int>(),summaryPoints(listOf(4),0)); assertEquals(listOf(4),summaryPoints(listOf(4,5),1))
        assertEquals(listOf(4,5),summaryPoints(listOf(4,5),6))
    }
    @Test fun missingIsNotZeroAndLocalizedUnitsAreStable() {
        assertEquals("—",measure(null," mm",Locale.US));assertEquals("—",measure(Double.NaN,"°",Locale.US))
        assertEquals("0 mm",measure(0.0," mm",Locale.US));assertEquals("1,5 mm",measure(1.5," mm",Locale.GERMANY))
        assertEquals("—",timeLabel(null,Locale.US,true));assertEquals("06:00",timeLabel(rise,Locale.US,true))
    }
    @Test fun surfaceSoilMoistureUsesVolumePercentAndRejectsMissingOrInvalidData() {
        assertEquals("0%",surfaceSoilMoistureLabel(0.0,Locale.US))
        assertEquals("24.5%",surfaceSoilMoistureLabel(0.245,Locale.US))
        assertEquals("100%",surfaceSoilMoistureLabel(1.0,Locale.US))
        assertEquals("24,5%",surfaceSoilMoistureLabel(0.245,Locale.GERMANY))
        for (invalid in listOf(null,-0.01,1.01,Double.NaN,Double.POSITIVE_INFINITY)) {
            assertEquals("—",surfaceSoilMoistureLabel(invalid,Locale.US))
        }
    }
    @Test fun forecastCellsKeepFourColumnsOnOrdinaryWidthAndExpandForLargeTextOrCompactWidth() {
        assertEquals(4, weatherDaypartColumns(310f, 1f))
        assertEquals(2, weatherDaypartColumns(270f, 1f))
        assertEquals(2, weatherDaypartColumns(340f, 1.5f))
        assertEquals(108, weatherHourlyCardWidthDp(1f))
        assertEquals(148, weatherHourlyCardWidthDp(1.5f))
        assertTrue(ForecastUi(awaitingSavedForecast = true).isForecastPending)
        assertTrue(ForecastUi(loading = true).isForecastPending)
        assertFalse(ForecastUi().isForecastPending)
    }
    @Test fun currentUvCannotBeReplacedByTomorrowOrDailyMaximum() {
        val now=WeatherNow(rise.plusMinutes(45),20.0,null,50,null,null,null,true,WeatherKind.Clear)
        fun h(t:LocalDateTime,uv:Double?)=WeatherHour(t,20.0,WeatherKind.Clear,true,50,null,null,null,uv)
        val report=WeatherReport(ZoneId.of("Asia/Kolkata"),now,emptyList(),listOf(h(rise,1.3),h(rise.plusHours(1),4.0)))
        assertEquals(1.3,forecastAtHour(report)!!.uvIndex!!,0.0)
        assertNull(forecastAtHour(report.copy(hours=listOf(h(rise.plusHours(1),4.0)))))
    }
}
