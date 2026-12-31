package com.ramagro.ai.ui.screens

import java.time.LocalDate
import org.junit.Test
import org.junit.Assert.*

class FarmCalendarLogicTest {
    @Test fun realSowingDatesOnly() {
        assertEquals(LocalDate.of(2026, 12, 5), savedSowingDate("2026-12-05"))
        assertEquals(LocalDate.of(2026, 12, 5), savedSowingDate("5/12/2026"))
        assertNull(savedSowingDate("2026-02-30"))
        assertNull(savedSowingDate(""))
    }
    @Test fun cropAgeDoesNotFabricateFutureAge() {
        val today = LocalDate.of(2026, 12, 30)
        assertEquals(25L, cropAge(today.minusDays(25), today))
        assertNull(cropAge(today.plusDays(1), today))
    }
    @Test fun cropAgeGraphUsesOnlyActualPastOrCurrentSavedSowingDates() {
        val today = LocalDate.of(2026, 12, 30)
        val samples = cropAgeSamples(listOf(
            "wheat" to "2026-12-05", "future" to "2027-01-02",
            "broken" to "2026-11-31", "mustard" to "30/12/2026",
            "other" to ""
        ), today)
        assertEquals(listOf("wheat", "mustard"), samples.map { it.crop })
        assertEquals(listOf(25L, 0L), samples.map { it.ageDays })
        assertEquals(1f, cropAgeFraction(25L, 25L), 0f)
        assertEquals(.5f, cropAgeFraction(10L, 20L), 0f)
        assertEquals(0f, cropAgeFraction(0L, 25L), 0f)
        assertEquals(0f, cropAgeFraction(0L, 0L), 0f)
        assertEquals(1, cropAgeSamples(listOf("x" to "2026-12-01", "y" to "2026-12-02"), today, limit = 1).size)
    }

    @Test fun monthGridOnlyContainsRealDatesAndMondayFirst() {
        val feb = monthGrid(java.time.YearMonth.of(2024, 2))
        assertEquals(0, feb.size % 7)
        assertEquals(3, feb.indexOf(LocalDate.of(2024, 2, 1)))
        assertEquals(29, feb.filterNotNull().size)
        assertEquals(LocalDate.of(2024, 2, 29), feb.filterNotNull().last())
        assertEquals(28, monthGrid(java.time.YearMonth.of(2026, 2)).filterNotNull().size)
    }
    @Test fun formWriteNormalizesCalendarDatesAndDoesNotInventUnknownCropOrDate() {
        assertEquals("", normalizedSowingDateForSave(""))
        assertEquals("", normalizedSowingDateForSave("   "))
        assertEquals("2026-12-05", normalizedSowingDateForSave("5/12/2026"))
        assertEquals("2024-02-29", normalizedSowingDateForSave(" 2024-02-29 "))
        assertNull(normalizedSowingDateForSave("2026-02-29"))
        assertNull(normalizedSowingDateForSave("31/11/2026"))
        assertNull(normalizedSowingDateForSave("tomorrow"))
        assertNull(normalizedFarmCropForSave("  "))
        assertEquals("", normalizedMapCropForSave("   "))
        assertEquals("Fallow", normalizedMapCropForSave(" Fallow "))
        assertNull(normalizedMapCropForSave("x".repeat(101)))
        assertNull(normalizedFarmCropForSave("x".repeat(101)))
        assertEquals("गेहूँ", normalizedFarmCropForSave(" गेहूँ "))
    }
    @Test fun unknownBoundaryCropIsDisplayedWithoutInventingAPlantOrCropAgeGraph() {
        assertEquals("Crop not selected", displayFarmCrop("", true))
        assertEquals("फ़सल नहीं चुनी", displayFarmCrop("  ", false))
        assertEquals("Mustard", displayFarmCrop(" Mustard ", true))
        assertTrue(cropAgeSamples(listOf("" to "2026-12-05"), LocalDate.of(2026, 12, 30)).isEmpty())
    }
}
