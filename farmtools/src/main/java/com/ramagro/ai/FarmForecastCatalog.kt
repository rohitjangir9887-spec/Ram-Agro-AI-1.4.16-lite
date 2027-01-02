package com.ramagro.ai

import com.ramagro.ai.data.model.GeoPoint
import com.ramagro.ai.data.model.RegionPreset
import com.ramagro.ai.data.seed.AgriData
import com.ramagro.ai.util.GeoMath
import java.text.Normalizer
import java.util.Locale

/** Offline GeoNames settlement centres. Only a public catalogue ID can reach the weather transport. */
internal object FarmForecastCatalog {
    val places: List<RegionPreset> get() = AgriData.REGION_PRESETS
    fun at(index: Int): RegionPreset? = places.getOrNull(index)
    fun indexOfPublicId(id: String): Int? = places.indexOfFirst { it.publicId == id }.takeIf { it >= 0 && id.isNotBlank() }
    fun indexOf(preset: RegionPreset): Int? = indexOfPublicId(preset.publicId)
    fun label(preset: RegionPreset, lang: String): String = if (lang == "en")
        listOf(preset.nameEn, preset.districtEn, preset.stateEn).distinct().joinToString(", ")
    else listOf(preset.village, preset.district, preset.state).distinct().joinToString(", ")

    /** Keep Devanagari vowel marks/nukta; fold Latin transliteration accents and harmless search punctuation.
     * Invisible joiners and bidi controls must not prevent matching a real saved public name. */
    private fun normalize(value: String): String = Normalizer.normalize(value.trim(), Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT).replace(Regex("[\\u0300-\\u036f]"), "")
        .replace(Regex("[\\u200c\\u200d\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]"), "")
        .replace(Regex("[\\s\\p{Z}\\p{Pd},·।/()]+"), " ").trim()

    private data class Match(val index: Int, val score: Int, val population: Long)
    private data class Entry(val index: Int, val city: List<String>, val region: List<String>, val full: List<String>, val population: Long)
    private val entries by lazy { places.mapIndexed { index, p ->
        val city = listOf(p.village, p.nameEn).map(::normalize).distinct()
        val district = listOf(p.district, p.districtEn).map(::normalize).distinct()
        val state = listOf(p.state, p.stateEn).map(::normalize).distinct()
        val full = buildSet {
            add(normalize(label(p, "hi"))); add(normalize(label(p, "en")))
            // Match mixed Hindi/English city + district/state without inventing any new transliteration.
            for (name in city) {
                for (d in district) {
                    add(listOf(name,d).distinct().joinToString(" "))
                    for (st in state) add(listOf(name,d,st).distinct().joinToString(" "))
                }
                for (st in state) add(listOf(name,st).distinct().joinToString(" "))
            }
        }.toList()
        Entry(index, city, (district + state).distinct(), full, p.population)
    } }
    private fun ranked(query: String): List<Match> {
        // Reject raw control characters and overlong input before normalization/allocation.
        if (query.length > 160 || query.any { it.isISOControl() }) return emptyList()
        val q = normalize(query)
        if (q.length < 2 || q.length > 160) return emptyList()
        return entries.mapNotNull { e ->
            val score = when {
                q in e.city || q in e.full -> 4
                e.city.any { it.startsWith(q) } || e.full.any { it.startsWith(q) } -> 3
                q in e.region -> 2
                e.city.any { it.contains(q) } || e.region.any { it.contains(q) } || e.full.any { it.contains(q) } -> 1
                else -> 0
            }
            if (score == 0) null else Match(e.index, score, e.population)
        }.sortedWith(compareByDescending<Match> { it.score }.thenByDescending { it.population }.thenBy { it.index })
    }
    fun matches(query: String, limit: Int = 40): List<RegionPreset> = ranked(query).take(limit.coerceIn(1, 100)).mapNotNull { at(it.index) }
    /** An ambiguous name never silently selects the wrong district. */
    fun search(query: String): Int? {
        val candidates = ranked(query)
        val best = candidates.firstOrNull() ?: return null
        return best.index.takeIf { best.score == 4 && candidates.count { it.score == best.score } == 1 }
    }
    fun nearest(local: GeoPoint): Int? {
        if (!GeoMath.isValidCoordinate(local.lat, local.lng) || (local.lat == 0.0 && local.lng == 0.0)) return null
        val nearest = places.withIndex().map { (i, place) -> i to GeoMath.distanceMeters(local, GeoPoint(place.lat, place.lng)) }.minByOrNull { it.second }
        return nearest?.takeIf { it.second <= 75_000.0 }?.first
    }
}
