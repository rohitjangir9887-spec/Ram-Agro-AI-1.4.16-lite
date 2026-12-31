package com.ramagro.ai.ui.screens

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit

internal fun savedSowingDate(raw: String): LocalDate? =
    listOf(DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT))
        .firstNotNullOfOrNull { format -> runCatching { LocalDate.parse(raw.trim(), format) }.getOrNull() }

/** Blank means unknown, invalid nonblank means the form must stay open. Normalize valid dates once. */
internal fun normalizedSowingDateForSave(raw: String): String? =
    if (raw.isBlank()) "" else savedSowingDate(raw)?.toString()

internal fun normalizedFarmCropForSave(raw: String): String? =
    raw.trim().takeIf { it.isNotBlank() && it.length <= 100 }

/** Unplanted fields have a real boundary even if no crop has been selected. */
internal fun normalizedMapCropForSave(raw: String): String? =
    raw.trim().takeIf { it.length <= 100 }

/** Display unknown honestly, without changing the saved value. */
internal fun displayFarmCrop(raw: String, english: Boolean): String =
    raw.trim().ifBlank { if (english) "Crop not selected" else "फ़सल नहीं चुनी" }

internal fun cropAge(sown: LocalDate, today: LocalDate): Long? =
    ChronoUnit.DAYS.between(sown, today).takeIf { it >= 0 }

/** This bar represents elapsed days, never a maturity estimate or harvest progress percentage. */
internal data class CropAgeSample(val crop: String, val sowing: LocalDate, val ageDays: Long)

internal fun cropAgeSamples(records: List<Pair<String, String>>, today: LocalDate, limit: Int = 6): List<CropAgeSample> =
    records.mapNotNull { (crop, rawDate) ->
        if (crop.isBlank()) return@mapNotNull null
        val sowing = savedSowingDate(rawDate) ?: return@mapNotNull null
        val age = cropAge(sowing, today) ?: return@mapNotNull null
        CropAgeSample(crop.trim().take(80), sowing, age)
    }.sortedByDescending { it.ageDays }.take(limit.coerceIn(1, 12))

internal fun cropAgeFraction(ageDays: Long, maxDays: Long): Float =
    if (ageDays <= 0 || maxDays <= 0) 0f else (ageDays.toDouble() / maxDays.toDouble()).coerceIn(0.0, 1.0).toFloat()

/** Monday-first calendar: empty leading/trailing cells are deliberately not dates. */
internal fun monthGrid(month: YearMonth): List<LocalDate?> {
    val offset = month.atDay(1).dayOfWeek.value - 1
    val size = ((offset + month.lengthOfMonth() + 6) / 7) * 7
    return List(size) { index ->
        (index - offset + 1).takeIf { it in 1..month.lengthOfMonth() }?.let(month::atDay)
    }
}
