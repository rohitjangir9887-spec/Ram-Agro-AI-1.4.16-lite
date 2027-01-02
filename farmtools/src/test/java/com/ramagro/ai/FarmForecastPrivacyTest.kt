package com.ramagro.ai

import com.ramagro.ai.data.model.GeoPoint
import org.junit.Assert.*
import org.junit.Test

class FarmForecastPrivacyTest {
    @Test fun directoryOnlyReturnsPredefinedTowns() {
        assertNull(FarmForecastCatalog.at(-1))
        assertNull(FarmForecastCatalog.at(FarmForecastCatalog.places.size))
        val id = FarmForecastCatalog.search("sikar")!!
        assertEquals("सीकर", FarmForecastCatalog.at(id)?.district)
        assertNull(FarmForecastCatalog.search("My private address not in the catalogue"))
    }
    @Test fun supplementalCataloguePreservesEveryLegacyIndexAndSupportsKnownVillageLabels() {
        val towns = FarmForecastCatalog.places
        assertEquals(7402, towns.size)
        assertEquals(towns.size, towns.map { it.publicId }.toSet().size)
        val prefix = towns.take(6486).joinToString("\n") { it.publicId }
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(prefix.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        assertEquals("a9cdff3fe21e93ffb5e391dc68376d55c5daba1ffa93eba65d23e235fa4875df", hash)
        assertEquals(4497, FarmForecastCatalog.indexOfPublicId("1256320"))
        val english = FarmPublicTownSearch.matches("Fadanpura", "en")
        assertTrue(english.any { it.id == 11185243L && it.state == "Rajasthan" })
        val hindi = FarmPublicTownSearch.matches("फदनपुरा सीकर राजस्थान", "hi")
        assertTrue(hindi.any { it.id == 11185243L && it.name == "फदनपुरा" })
        assertEquals(FarmForecastCatalog.search("सीकर"), FarmForecastCatalog.search("सी\u200dकर"))
        assertEquals(FarmForecastCatalog.search("Sikar"), FarmForecastCatalog.search("Sikar Rajasthan"))
        assertNull(FarmForecastCatalog.search("Rampura"))
        assertNull(FarmForecastCatalog.search("Rajasthan")) // a region name is not a town selection
    }
    @Test fun nearbySearchUsesLocalCoordinatesButOnlyYieldsPublicCityIndex() {
        val point = GeoPoint(27.61974, 75.14232)
        val index = FarmForecastCatalog.nearest(point)!!
        val town = FarmForecastCatalog.at(index)!!
        assertEquals("सीकर", town.district)
        assertNotEquals(point.lat, town.lat, 0.00001)
        assertNotEquals(point.lng, town.lng, 0.00001)
    }
    @Test fun cropRegionUsesOnlyConservativeRoundedNearbyPublicTown() {
        val cropArea = FarmWeatherAreaName.nearbyCropArea(27.60, 75.15, "en")
        assertNotNull(cropArea)
        assertEquals("Rajasthan", cropArea?.state)
        assertTrue(cropArea!!.label.contains("Sikar"))
        assertNull(FarmWeatherAreaName.nearbyCropArea(27.61974, 75.14232, "en"))
        assertNull(FarmWeatherAreaName.nearbyCropArea(51.50, -0.10, "en"))
        assertNull(FarmWeatherAreaName.nearbyCropArea(Double.NaN, 75.0, "en"))
        // Delhi-NCR is a multi-state border area; do not silently choose a state.
        assertNull(FarmWeatherAreaName.nearbyCropArea(28.60, 77.20, "en"))
    }
    @Test fun nativeConcurrentRefreshReusesJustReceivedForecastWithoutExtendingExpiry() {
        val request = com.ramagro.ai.data.remote.FarmWeatherRequest
        val now = 100_000L
        assertTrue(request.canReuseFresh(false, 1L, now + 1, now))
        assertTrue(request.canReuseFresh(true, now - 29_999, now + 1, now))
        assertFalse(request.canReuseFresh(true, now - 30_000, now + 1, now))
        assertFalse(request.canReuseFresh(false, now, now, now))
        assertFalse(request.canReuseFresh(true, now + 1, now + 100, now))
        assertFalse(request.canReuseFresh(false, -1L, now + 100, now))
    }
    @Test fun anUncoveredOrInvalidAreaDoesNotGoOnlineOrSilentlyUseJaipur() {
        assertNull(FarmForecastCatalog.nearest(GeoPoint(51.50, -0.12)))
        assertNull(FarmForecastCatalog.nearest(GeoPoint(Double.NaN, 75.0)))
    }
}
