package me.rerere.rikkahub.weather

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.LocalDateTime

class RegionalCropPlanningTest {
    private fun clock(value: String) = Instant.parse(value).toEpochMilli()
    private val jan = clock("2027-01-02T03:00:00Z")
    private val jul = clock("2027-07-10T03:00:00Z")
    private val may = clock("2027-05-10T03:00:00Z")
    private val sikar = WeatherPlace(127123, "Sikar", "Rajasthan", "India", 27.61, 75.14)
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun snapshot(time: Long = jan) = WeatherSnapshot(
        sikar,
        WeatherReport(zone, WeatherNow(LocalDateTime.ofInstant(Instant.ofEpochMilli(time), zone),
            15.0, null, null, null, null, null, true, WeatherKind.Clear,
            soilTemperature6cm = 16.0, soilMoisture3To9cm = 0.13), emptyList()),
        time, WeatherOrigin.Network,
    )

    @Test fun rajasthanJanuaryDisplaysFieldCropsRatherThanVegetableDemo() {
        val plan = regionalCropPlan(sikar, null, jan)!!
        assertEquals(RegionalSeason.Rabi, plan.season)
        assertTrue(plan.crops.containsAll(listOf(RegionalCrop.Wheat, RegionalCrop.Mustard, RegionalCrop.Chickpea, RegionalCrop.Barley)))
        assertFalse(RegionalCrop.Rice in plan.crops)
        assertEquals("गेहूँ", RegionalCrop.Wheat.label("hi"))
        assertEquals(CropWeatherEvidence.Missing, plan.evidence)
        assertNull(plan.modeledSoilTemperature)
    }

    @Test fun sameStateChangesSeasonAndSummerExamplesAreNotStateRankings() {
        val wet = regionalCropPlan(sikar, null, jul)!!
        assertEquals(RegionalSeason.Kharif, wet.season)
        assertTrue(RegionalCrop.Bajra in wet.crops && RegionalCrop.Guar in wet.crops)
        assertFalse(RegionalCrop.Wheat in wet.crops)
        val hot = regionalCropPlan(sikar, null, may)!!
        assertEquals(RegionalSeason.Zaid, hot.season)
        assertTrue(hot.broadSummerExamples)
        assertTrue(RegionalCrop.Moong in hot.crops)
    }

    @Test fun southernAndTropicalCalendarNotNorthernWinter() {
        val tamil = sikar.copy(region = "Tamil Nadu")
        val south = regionalCropPlan(tamil, null, jan)!!
        assertEquals(RegionalSeason.TamilNavarai, south.season)
        assertTrue(RegionalCrop.Rice in south.crops)
        assertFalse(RegionalCrop.Wheat in south.crops)
        assertEquals(RegionalSeason.TamilKar, regionalCropPlan(tamil, null, jul)?.season)
        assertEquals(RegionalSeason.TamilSamba, regionalCropPlan(tamil, null, clock("2027-09-10T00:00:00Z"))?.season)
        val kerala = regionalCropPlan(sikar.copy(region = "Kerala"), null, jan)!!
        assertEquals(RegionalSeason.Tropical, kerala.season)
        assertTrue(RegionalCrop.Coconut in kerala.crops)
    }

    @Test fun falseOrMissingLocationNeverReceivesGuessedCropList() {
        assertNull(regionalCropPlan(null, snapshot(), jan))
        assertNull(regionalCropPlan(sikar.copy(country = "Nepal"), null, jan))
        assertNull(regionalCropPlan(sikar.copy(region = "Unknown"), null, jan))
        val gps = sikar.copy(id = Long.MAX_VALUE, name = "Current location", country = "", region = "")
        assertNull(regionalCropPlan(gps, null, jan))
        assertNull(regionalCropPlan(gps, null, jan, CropRegionHint("unknown", "Near somewhere")))
        val plan = regionalCropPlan(gps, null, jan, CropRegionHint("Rajasthan", "Sikar, Rajasthan"))!!
        assertEquals(CropRegionSource.ApproximatePublicTown, plan.source)
        assertEquals("Sikar, Rajasthan", plan.region)
        assertTrue(RegionalCrop.Mustard in plan.crops)
        // Non-GPS foreign place may not borrow a previously inferred region.
        assertNull(regionalCropPlan(sikar.copy(country = "Nepal"), null, jan, CropRegionHint("Rajasthan", "Sikar")))
    }

    @Test fun freshModelDataSeparateFromAgronomicReadinessAndStaleOrWrongArea() {
        val current = snapshot()
        val good = regionalCropPlan(sikar, current, jan)!!
        assertEquals(CropWeatherEvidence.Available, good.evidence)
        assertEquals(16.0, good.modeledSoilTemperature!!, 0.0)
        assertEquals(0.13, good.modeledSoilMoisture!!, 0.0)
        val stale = regionalCropPlan(sikar, current, jan + 16 * 60 * 1000)!!
        assertEquals(CropWeatherEvidence.Stale, stale.evidence)
        assertNull(stale.modeledSoilTemperature)
        assertNull(stale.modeledSoilMoisture)
        val partial = current.copy(report = current.report.copy(now = current.report.now.copy(soilMoisture3To9cm = null)))
        assertEquals(CropWeatherEvidence.Incomplete, regionalCropPlan(sikar, partial, jan)?.evidence)
        val newPlace = sikar.copy(id = 987654, region = "Kerala")
        assertEquals(CropWeatherEvidence.Missing, regionalCropPlan(newPlace, current, jan)?.evidence)
        assertEquals(CropWeatherEvidence.Stale, regionalCropPlan(sikar, current, jul)?.evidence)
        assertEquals(RegionalSeason.Kharif, regionalCropPlan(sikar, current, jul)?.season)
    }

    @Test fun dateUsesIndiaLocalMidnightNotDeviceZoneOrOldReportDate() {
        val midnight = clock("2027-03-31T19:00:00Z") // 01 April in India
        val plan = regionalCropPlan(sikar, snapshot(), midnight)!!
        assertEquals(LocalDate.parse("2027-04-01"), plan.date)
        assertEquals(RegionalSeason.Zaid, plan.season)
        assertEquals(CropWeatherEvidence.Stale, plan.evidence)
    }

    @Test fun statesAndUnionTerritoriesAreRecognizedWithoutClaimingMissingLocalCalendar() {
        val names = listOf("Andaman and Nicobar", "Andhra Pradesh", "Arunachal Pradesh", "Assam", "Bihar",
            "Chandigarh", "Chhattisgarh", "Dadra and Nagar Haveli and Daman and Diu", "Delhi", "Goa", "Gujarat",
            "Haryana", "Himachal Pradesh", "Jammu and Kashmir", "Jharkhand", "Karnataka", "Kerala", "Ladakh",
            "Lakshadweep", "Madhya Pradesh", "Maharashtra", "Manipur", "Meghalaya", "Mizoram", "Nagaland",
            "Odisha", "Puducherry", "Punjab", "Rajasthan", "Sikkim", "Tamil Nadu", "Telangana", "Tripura",
            "Uttar Pradesh", "Uttarakhand", "West Bengal")
        assertEquals(36, names.size)
        names.forEach { state -> assertNotNull(state, regionalCropPlan(sikar.copy(region = state), null, jan)) }
        val ladakh = sikar.copy(region = "Ladakh")
        assertTrue(regionalCropPlan(ladakh, null, jan)!!.crops.isEmpty())
        assertFalse(regionalCropPlan(ladakh, null, jul)!!.crops.isEmpty())
        assertEquals(RegionalSeason.Rabi, regionalCropPlan(sikar.copy(region = "राजस्थान", country = "भारत"), null, jan)?.season)
    }
}
