package com.ramagro.ai

import com.ramagro.ai.data.model.GeoPoint
import com.ramagro.ai.data.model.WeatherData
import com.ramagro.ai.data.model.WeatherLoadStatus
import com.ramagro.ai.util.GeoMath
import org.junit.Assert.*
import org.junit.Test

class FarmPublicAreaTest {
    private fun sikarIndex() = requireNotNull(FarmForecastCatalog.search("Sikar"))

    @Test fun originMigrationUsesLegacyMarkerOnlyForOldModeAndNeverForNoTown() {
        assertEquals(FarmPublicAreaMode.NONE, FarmPublicAreaMode.restored("SHARED_WEATHER", null, "1"))
        assertEquals(FarmPublicAreaMode.SHARED_WEATHER, FarmPublicAreaMode.restored("", "1", "1"))
        assertEquals(FarmPublicAreaMode.CHOSEN_TOWN, FarmPublicAreaMode.restored("corrupt", "1", "1"))
        assertEquals(FarmPublicAreaMode.NEARBY_DEVICE, FarmPublicAreaMode.restored("NEARBY_DEVICE", "1", "1"))
        assertEquals(FarmPublicAreaMode.SAVED_FIELD, FarmPublicAreaMode.restored("SAVED_FIELD", "2", "1"))
    }

    @Test fun publicAreaIsAtomicAndHidesOldOrUnboundWeatherDuringHydrationAndChanges() {
        val index = sikarIndex()
        val place = requireNotNull(FarmForecastCatalog.at(index))
        val area = requireNotNull(FarmPublicArea.select(index, "en", FarmPublicAreaMode.SHARED_WEATHER))
        assertEquals(place.publicId, area.publicId)
        assertEquals(GeoPoint(place.lat, place.lng), area.center)
        assertEquals(FarmForecastCatalog.label(place, "en"), area.label)
        assertEquals(place.publicId, area.forLanguage("hi").publicId)
        assertNull(FarmPublicArea.select(-99, "en", FarmPublicAreaMode.CHOSEN_TOWN))
        assertEquals(FarmPublicArea.empty(), area.visible(false, "en"))
        val right = WeatherData(status = WeatherLoadStatus.READY, temp = 12, publicTownId = place.publicId)
        val wrong = right.copy(publicTownId = "different-public-town")
        assertEquals(right, area.visibleForecast(right))
        assertEquals(WeatherLoadStatus.EMPTY, area.visibleForecast(wrong).status)
        assertEquals(WeatherLoadStatus.EMPTY, area.visibleForecast(right.copy(publicTownId = "")).status)
        assertEquals(WeatherLoadStatus.EMPTY, area.visible(false, "en").visibleForecast(right).status)
    }

    @Test fun roundedHostBridgeRejectsUnroundedCorruptOrNeutralCoordinates() {
        assertTrue(FarmPublicAreaLookup.alreadyRoundedWeatherPoint(27.60, 75.15))
        assertFalse(FarmPublicAreaLookup.alreadyRoundedWeatherPoint(27.612345, 75.15))
        assertFalse(FarmPublicAreaLookup.alreadyRoundedWeatherPoint(Double.NaN, 75.15))
        assertFalse(FarmPublicAreaLookup.alreadyRoundedWeatherPoint(0.0, 0.0))
        assertNull(FarmPublicAreaLookup.nearPublicTown(GeoPoint(0.0, 0.0)))
        assertNull(FarmPublicAreaLookup.nearPublicTown(GeoPoint(-30.0, 100.0)))
    }

    @Test fun savedFieldLocalLookupReturnsOnlyPublicCatalogIdentityWithoutGeometryOrNames() {
        val publicTown = requireNotNull(FarmForecastCatalog.at(sikarIndex()))
        val lat = publicTown.lat
        val lon = publicTown.lng
        val points = listOf(GeoPoint(lat - .0005, lon - .0005), GeoPoint(lat + .0005, lon - .0005),
            GeoPoint(lat + .0005, lon + .0005), GeoPoint(lat - .0005, lon + .0005))
        val polygon = GeoMath.exportGeoJson("PRIVATE field title", "Wheat", points)
        val idx = requireNotNull(FarmPublicAreaLookup.nearSavedField(polygon))
        val result = requireNotNull(FarmPublicArea.select(idx, "en", FarmPublicAreaMode.SAVED_FIELD))
        val matched = requireNotNull(FarmForecastCatalog.at(idx))
        assertEquals(matched.publicId, result.publicId)
        assertEquals(GeoPoint(matched.lat, matched.lng), result.center)
        assertFalse(result.label.contains("PRIVATE"))
        assertNull(FarmPublicAreaLookup.nearSavedField("malformed"))
        assertNull(FarmPublicAreaLookup.nearSavedField(GeoMath.exportGeoJson("private", "Wheat", List(3) { points.first() })))
    }
}
