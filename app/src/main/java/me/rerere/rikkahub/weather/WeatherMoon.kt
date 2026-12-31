package me.rerere.rikkahub.weather

import org.shredzone.commons.suncalc.MoonIllumination
import org.shredzone.commons.suncalc.MoonPhase
import org.shredzone.commons.suncalc.MoonTimes
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Local approximate astronomy using commons-suncalc v3.11 (Apache-2.0). No network or GPS. */
internal data class LunarDay(val date: LocalDate, val zone: ZoneId, val rise: LocalTime?, val set: LocalTime?,
    val fraction: Double, val nearestPhase: MoonPhase.Phase, val alwaysUp: Boolean, val alwaysDown: Boolean)

internal fun calculateLunarDay(date: LocalDate, zone: ZoneId, latitude: Double, longitude: Double): LunarDay? {
    if (date.year !in 1900..2100 || !latitude.isFinite() || !longitude.isFinite() ||
        latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return runCatching {
        val start = date.atStartOfDay(zone)
        val end = date.plusDays(1).atStartOfDay(zone)
        // Respect the actual civil day, including DST-shortened/lengthened days.
        val duration = Duration.between(start, end)
        require(!duration.isNegative && !duration.isZero && duration <= Duration.ofHours(26))
        val times = MoonTimes.compute().on(start).at(latitude, longitude).limit(duration).execute()
        val light = MoonIllumination.compute().on(date.atTime(12, 0).atZone(zone)).execute()
        require(light.fraction.isFinite() && light.fraction in 0.0..1.0)
        val rise = times.rise?.withZoneSameInstant(zone)?.takeIf { it.toLocalDate() == date }?.toLocalTime()
        val set = times.set?.withZoneSameInstant(zone)?.takeIf { it.toLocalDate() == date }?.toLocalTime()
        LunarDay(date, zone, rise, set, light.fraction, light.closestPhase,
            rise == null && set == null && times.isAlwaysUp, rise == null && set == null && times.isAlwaysDown)
    }.getOrNull()
}
