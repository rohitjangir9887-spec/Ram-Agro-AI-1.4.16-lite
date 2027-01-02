package com.ramagro.ai

import com.ramagro.ai.data.model.GeoPoint
import com.ramagro.ai.data.model.WeatherData
import com.ramagro.ai.data.model.WeatherLoadStatus
import com.ramagro.ai.util.GeoMath

/** One public selection, never private GPS or geometry. Store only the public ID + mode. */
internal enum class FarmPublicAreaMode {
    NONE, SHARED_WEATHER, CHOSEN_TOWN, NEARBY_DEVICE, SAVED_FIELD;

    fun label(english: Boolean): String = when (this) {
        NONE -> if (english) "No public area selected" else "सार्वजनिक क्षेत्र नहीं चुना"
        SHARED_WEATHER -> if (english) "Saved weather area" else "सहेजा मौसम क्षेत्र"
        CHOSEN_TOWN -> if (english) "Chosen public town" else "चुना सार्वजनिक नगर"
        NEARBY_DEVICE -> if (english) "Nearby public town" else "निकट सार्वजनिक नगर"
        SAVED_FIELD -> if (english) "Public area near saved field" else "सहेजे खेत के पास सार्वजनिक क्षेत्र"
    }

    companion object {
        /** Legacy migration only. No mode can manufacture a region without a valid public ID. */
        fun restored(raw: String, publicId: String?, legacyInherited: String?): FarmPublicAreaMode {
            if (publicId.isNullOrBlank()) return NONE
            return entries.firstOrNull { it.name == raw && it != NONE }
                ?: if (raw.isBlank() && publicId == legacyInherited) SHARED_WEATHER else CHOSEN_TOWN
        }
    }
}

internal data class FarmPublicArea private constructor(
    val townIndex: Int?, val publicId: String?, val label: String, val center: GeoPoint,
    val mode: FarmPublicAreaMode
) {
    companion object {
        fun empty() = FarmPublicArea(null, null, "", GeoPoint(0.0, 0.0), FarmPublicAreaMode.NONE)

        fun select(index: Int, lang: String, mode: FarmPublicAreaMode): FarmPublicArea? {
            if (mode == FarmPublicAreaMode.NONE) return null
            val town = FarmForecastCatalog.at(index) ?: return null
            if (town.publicId.isBlank() || !GeoMath.isValidCoordinate(town.lat, town.lng)) return null
            return FarmPublicArea(index, town.publicId, FarmForecastCatalog.label(town, lang),
                GeoPoint(town.lat, town.lng), mode)
        }
    }

    fun forLanguage(lang: String): FarmPublicArea = townIndex?.let { select(it, lang, mode) } ?: empty()

    fun visible(sharedAreaReady: Boolean, lang: String): FarmPublicArea =
        if (sharedAreaReady) forLanguage(lang) else empty()

    /** A separate cache flow may emit before or after location state. Identity must match. */
    fun visibleForecast(data: WeatherData): WeatherData = if (publicId != null && publicId == data.publicTownId) data
        else WeatherData(status = WeatherLoadStatus.EMPTY)

}

/** Device/saved field coordinates are used only for local rounded lookup.
 * A match is a public catalogue town, never a claim about a village or district boundary.
 */
internal object FarmPublicAreaLookup {
    const val MAX_HOST_OR_FIELD_DISTANCE_METRES = 25_000.0

    fun alreadyRoundedWeatherPoint(lat: Double, lon: Double): Boolean =
        GeoMath.isValidCoordinate(lat, lon) && (lat != 0.0 || lon != 0.0) &&
            kotlin.math.abs(lat * 20 - kotlin.math.round(lat * 20)) <= 1e-6 &&
            kotlin.math.abs(lon * 20 - kotlin.math.round(lon * 20)) <= 1e-6

    fun nearPublicTown(point: GeoPoint, maxDistance: Double = MAX_HOST_OR_FIELD_DISTANCE_METRES): Int? {
        val index = FarmForecastCatalog.nearest(point) ?: return null
        val town = FarmForecastCatalog.at(index) ?: return null
        return index.takeIf { GeoMath.distanceMeters(point, GeoPoint(town.lat, town.lng)) <= maxDistance }
    }

    /** No GPS callback, network or persistence. Geometry never leaves this helper. */
    fun nearSavedField(polygonJson: String): Int? {
        if (polygonJson.isBlank() || polygonJson.length > 500_000) return null
        val points = GeoMath.importGeoJsonPolygon(polygonJson)?.third ?: return null
        val validation = GeoMath.validatePolygon(points, "en")
        if (!validation.isValid || validation.hasDuplicates || points.size < 3 ||
            GeoMath.computeFieldArea(points).sqm <= 0) return null
        // India catalogue only. Refuse a far-ranging/invalid farm outline instead of guessing a region.
        val center = GeoPoint(points.map { it.lat }.average(), points.map { it.lng }.average())
        if (!GeoMath.isValidCoordinate(center.lat, center.lng) || points.any { GeoMath.distanceMeters(center, it) > 20_000 }) return null
        val lat = kotlin.math.round(center.lat * 20) / 20
        val lon = kotlin.math.round(center.lng * 20) / 20
        return nearPublicTown(GeoPoint(lat, lon))
    }
}
