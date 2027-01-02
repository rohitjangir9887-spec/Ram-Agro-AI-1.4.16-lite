package com.ramagro.ai

import com.ramagro.ai.data.model.GeoPoint
import com.ramagro.ai.util.GeoMath

/** Local label for an already-rounded weather tile; no GPS read, network request or persistence. */
object FarmWeatherAreaName {
    data class PublicTownCenter(val latitude: Double, val longitude: Double, val label: String)

    fun nearbyPublicTown(latitude: Double, longitude: Double, language: String): PublicTownCenter? {
        val point = GeoPoint(latitude, longitude)
        val town = FarmForecastCatalog.nearest(point)?.let(FarmForecastCatalog::at) ?: return null
        // A distant district is not the user's village; offer a local label only within 25 km.
        if (GeoMath.distanceMeters(point, GeoPoint(town.lat, town.lng)) > 25_000.0) return null
        return PublicTownCenter(town.lat, town.lng, FarmForecastCatalog.label(town, language))
    }
    data class CropAreaHint(val state: String, val label: String)

    /**
     * A local lookup of an already-rounded tile, not a jurisdiction boundary test.
     * Require a close public settlement and reject competing state labels near borders.
     * Do not call for raw field GPS or transmit anything.
     */
    fun nearbyCropArea(latitude: Double, longitude: Double, language: String): CropAreaHint? {
        if (!GeoMath.isValidCoordinate(latitude, longitude) || (latitude == 0.0 && longitude == 0.0)) return null
        // Weather device fixes are rounded to the 0.05-degree tile before this helper.
        // Reject accidental precise coordinates from other farm features.
        if (kotlin.math.abs(latitude * 20 - kotlin.math.round(latitude * 20)) > 1e-6 ||
            kotlin.math.abs(longitude * 20 - kotlin.math.round(longitude * 20)) > 1e-6) return null
        val point = GeoPoint(latitude, longitude)
        val nearby = FarmForecastCatalog.places.mapNotNull { town ->
            val metres = GeoMath.distanceMeters(point, GeoPoint(town.lat, town.lng))
            if (metres <= 30_000) town to metres else null
        }
        val closest = nearby.minByOrNull { it.second } ?: return null
        if (closest.second > 15_000 || closest.first.stateEn.isBlank()) return null
        if (nearby.any { it.first.stateEn != closest.first.stateEn }) return null
        return CropAreaHint(closest.first.stateEn, FarmForecastCatalog.label(closest.first, language))
    }

    fun nearby(latitude: Double, longitude: Double, language: String): String? =
        nearbyPublicTown(latitude, longitude, language)?.label
}
