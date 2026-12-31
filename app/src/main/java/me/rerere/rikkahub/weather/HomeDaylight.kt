package me.rerere.rikkahub.weather

import java.time.Instant
import java.time.LocalDateTime
import java.time.Duration

internal data class HomeDaylight(val sunrise: LocalDateTime?, val sunset: LocalDateTime?, val position: Float?, val isDay: Boolean? = null)

/** Device instant in the selected weather town's real zone; never use the device's local zone or a cached clock. */
internal fun homeDaylight(report: WeatherReport?, nowMs: Long): HomeDaylight {
    report ?: return HomeDaylight(null, null, null)
    val now = Instant.ofEpochMilli(nowMs)
    val day = report.days.firstOrNull { it.date == now.atZone(report.zone).toLocalDate() }
        ?: return HomeDaylight(null, null, null)
    val rise = day.sunrise?.takeIf { it.toLocalDate() == day.date }
    val set = day.sunset?.takeIf { it.toLocalDate() == day.date }
    // Ambiguous or invalid DST times must not fabricate a solar position.
    val r = rise?.let { local -> report.zone.rules.getValidOffsets(local).singleOrNull()?.let(local::toInstant) }
    val s = set?.let { local -> report.zone.rules.getValidOffsets(local).singleOrNull()?.let(local::toInstant) }
    val isDay = if (r != null && s != null && s.isAfter(r)) now >= r && now <= s else null
    val position = if (isDay == true && r != null && s != null)
        (Duration.between(r, now).toMillis().toDouble() / Duration.between(r, s).toMillis()).toFloat() else null
    return HomeDaylight(rise, set, position, isDay)
}

/** Today's maximum modeled precipitation chance, selected by the forecast town's actual date. */
internal fun homeRainChance(report: WeatherReport?, nowMs: Long): Int? {
    report ?: return null
    val date = Instant.ofEpochMilli(nowMs).atZone(report.zone).toLocalDate()
    return report.days.firstOrNull { it.date == date }?.precipitationChancePercent
}
