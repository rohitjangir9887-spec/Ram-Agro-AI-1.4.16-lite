package me.rerere.rikkahub.weather

import java.time.LocalDate

enum class PlantingGroup { Vegetables, Flowers }

/** Seed/planting temperature reference only. Local season, variety, seed vs transplant,
 * actual field temperature, drainage and moisture must be checked before any operation.
 * No threshold is assigned to crops without a verified comparable source in this catalog. */
enum class PlantingCrop(
    val group: PlantingGroup,
    internal val minSoilF: Int? = null,
    internal val maxViableSoilF: Int? = null,
) {
    Garlic(PlantingGroup.Vegetables),
    Peas(PlantingGroup.Vegetables, 50, 85),
    Cabbage(PlantingGroup.Vegetables, 55, 105),
    Onion(PlantingGroup.Vegetables, 60, 95),
    Beetroot(PlantingGroup.Vegetables, 45, 95),
    Carrot(PlantingGroup.Vegetables, 45, 95),
    Potato(PlantingGroup.Vegetables, 50), // UMN minimum; no maximum assumed.
    Corn(PlantingGroup.Vegetables, 55, 105),
    Tomato(PlantingGroup.Vegetables, 70, 95),
    Cucumber(PlantingGroup.Vegetables, 65, 105),
    Pepper(PlantingGroup.Vegetables, 65, 95),
    Zucchini(PlantingGroup.Vegetables, 70, 100), // Summer squash seed guidance.
    Marigold(PlantingGroup.Flowers),
    Rose(PlantingGroup.Flowers),
    Petunia(PlantingGroup.Flowers),
    Chrysanthemum(PlantingGroup.Flowers),
    ;

    val minimumSoilC: Double? get() = minSoilF?.let(::fahrenheitToCelsius)
    val maximumViableSoilC: Double? get() = maxViableSoilF?.let(::fahrenheitToCelsius)
}

private fun fahrenheitToCelsius(value: Int): Double = (value - 32) * 5.0 / 9.0

enum class PlantingStatus {
    /** Modeled soil temperature is compatible with the reference; NOT an approval to plant. */
    CheckField,
    CoolSoil, HotSoil, FrostRisk, CheckSeason, MissingData, StaleForecast,
}

data class PlantingReadiness(
    val crop: PlantingCrop,
    val status: PlantingStatus,
    val minimumSoilC: Double?,
    val observedSoilC: Double?,
    /** Optional third consecutive modeled morning in the range, with full frost check.
     * This is a suggested time to recheck actual field soil, NOT a predicted planting date. */
    val nextReviewDate: LocalDate? = null,
)

/** Temperature-reference sources, not local planting calendars. The UI should expose these
 * alongside the explicit 6 cm regional model and check-field limitation. */
object WeatherPlantingSources {
    const val UW_EXTENSION = "https://hort.extension.wisc.edu/articles/when-is-the-right-time-to-plant-vegetable-seeds-check-soil-temperature/"
    const val UMN_EXTENSION = "https://extension.umn.edu/garden-and-home/yard-and-garden/gardening-in-minnesota/yard-and-garden-problems/how-to-prevent-seedling-damping-off"
    const val ICAR = "https://icar.gov.in/"
}

/** Apply the conservative temperature reference to a fresh report only. Soil moisture model
 * alone cannot certify drainage or field suitability. The 6 cm point is a nearby model depth,
 * not a thermometer at a seed's exact depth. Missing values never imply favorable weather. */
fun WeatherSnapshot?.plantingReadiness(
    group: PlantingGroup,
    nowMs: Long = System.currentTimeMillis(),
): List<PlantingReadiness> {
    val fresh = this?.ageAt(nowMs)?.takeIf { it.origin != WeatherOrigin.OfflineCache }
    val report = fresh?.report
    val soil = report?.now?.soilTemperature6cm?.takeIf { it.isFinite() && it in -100.0..100.0 }
    val today = report?.now?.time?.toLocalDate()
    // Three consecutive local forecast dates; do not infer a frost-free period from missing lows.
    val frostLows = if (report != null && today != null) (0L..2L).map { offset ->
        report.days.singleOrNull { it.date == today.plusDays(offset) }?.minC?.takeIf(Double::isFinite)
    } else emptyList()
    val frostRisk = frostLows.any { it != null && it <= 0.0 }
    val frostKnown = frostLows.size == 3 && frostLows.all { it != null }

    return PlantingCrop.entries.filter { it.group == group }.map { crop ->
        val min = crop.minimumSoilC
        val max = crop.maximumViableSoilC
        val state = when {
            min == null -> PlantingStatus.CheckSeason
            this == null -> PlantingStatus.MissingData
            fresh == null -> PlantingStatus.StaleForecast
            frostRisk -> PlantingStatus.FrostRisk
            soil == null -> PlantingStatus.MissingData
            soil < min -> PlantingStatus.CoolSoil
            max != null && soil > max -> PlantingStatus.HotSoil
            !frostKnown -> PlantingStatus.MissingData
            else -> PlantingStatus.CheckField
        }
        PlantingReadiness(
            crop, state, min, soil,
            if (state in listOf(PlantingStatus.CoolSoil, PlantingStatus.HotSoil, PlantingStatus.FrostRisk) &&
                report != null && today != null && min != null)
                report.nextModeledReviewDate(today, min, max) else null,
        )
    }
}

/** Wisconsin guidance calls for field measurements at comparable times on three mornings. This
 * forecast-only helper uses exact 10:00 model rows on three future dates as a recheck prompt.
 * If any date, temperature or frost check is absent, never promise a warming date. */
private fun WeatherReport.nextModeledReviewDate(today: LocalDate, minSoilC: Double, maxSoilC: Double?): LocalDate? {
    for (start in 1L..4L) {
        val dates = (start..start + 2).map(today::plusDays)
        if (dates.all { date ->
                val temp = hours.singleOrNull { it.time == date.atTime(10, 0) }?.soilTemperature6cm
                val low = days.singleOrNull { it.date == date }?.minC
                temp != null && temp.isFinite() && temp >= minSoilC &&
                    (maxSoilC == null || temp <= maxSoilC) && low != null && low.isFinite() && low > 0.0
            }) return dates.last()
    }
    return null
}
