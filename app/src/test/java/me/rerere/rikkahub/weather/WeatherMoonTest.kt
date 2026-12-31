package me.rerere.rikkahub.weather

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.Duration
import kotlin.math.abs

class WeatherMoonTest {
    @Test fun officialUsnoNewYorkReferenceWithinFiveMinutes() {
        // USNO Complete Sun and Moon Data for One Day, 24 Apr 2024, 40.73 N 73.92 W:
        // EDT rise 20:49, set 06:09, illumination 99%.
        // https://aa.usno.navy.mil/calculated/rstt/oneday?date=2024-04-24&dst=true&label=New+York%2C+NY&lat=40.73&lon=-73.92&submit=Get+Data&tz=5&tz_label=true&tz_sign=-1
        val moon = requireNotNull(calculateLunarDay(LocalDate.of(2024,4,24), ZoneId.of("America/New_York"), 40.73, -73.92))
        assertTrue(abs(Duration.between(LocalTime.of(20,49), requireNotNull(moon.rise)).seconds) <= 300)
        assertTrue(abs(Duration.between(LocalTime.of(6,9), requireNotNull(moon.set)).seconds) <= 300)
        assertTrue(moon.fraction in 0.97..1.0)
    }
    @Test fun invalidAndPolarLocationsDoNotInventTimes() {
        val date = LocalDate.of(2024,4,24)
        val zone = ZoneId.of("UTC")
        assertNull(calculateLunarDay(date, zone, Double.NaN, 0.0))
        assertNull(calculateLunarDay(date, zone, 91.0, 50.0))
        assertNull(calculateLunarDay(LocalDate.of(2200,1,1), zone, 27.0, 75.0))
        val polar = requireNotNull(calculateLunarDay(date, zone, 90.0, 0.0))
        assertNull(polar.rise); assertNull(polar.set)
        assertTrue(polar.alwaysDown); assertFalse(polar.alwaysUp)
    }
}
