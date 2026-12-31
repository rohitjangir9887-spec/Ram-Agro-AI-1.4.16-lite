package com.ramagro.ai

import com.ramagro.ai.data.model.PestRadarReport
import com.ramagro.ai.data.model.PestReportCategory
import com.ramagro.ai.data.repository.FarmReferenceTrust
import com.ramagro.ai.ui.screens.summarizeSavedRecordCounts
import org.junit.Assert.*
import org.junit.Test

class ReportCountsTest {
    private fun report(id: String) = FarmReferenceTrust.observation(
        id, "disease", "Wheat", "", "", "", ""
    )

    private fun legacy(id: String, owned: Boolean, category: PestReportCategory) = PestRadarReport(
        id = id, category = category, crop = "Wheat", pestOrDisease = "", symptoms = "",
        cropStage = "", severity = "", observationDate = "", lastUpdatedDate = "",
        locationLabel = "", source = "", isUserOwned = owned,
    )

    @Test fun graphUsesRealCountAndExcludesBundledAndNonOwnerRows() {
        val counts = summarizeSavedRecordCounts(
            listOf(report("rep_1"), report("rep_2"), report("user-123")),
            listOf(legacy("owned", true, PestReportCategory.UNVERIFIED_FARMER),
                legacy("synthetic", false, PestReportCategory.WEATHER_RISK)),
            plotRecords = 3, fertilizerCalculations = 2, seedCalculations = 4, slips = 1, diaryEntries = 5,
        )
        assertEquals(listOf(2, 3, 6, 1, 5), counts.values)
        assertTrue(counts.hasRecords)
        assertEquals(1f, counts.barFraction(6), 0.0001f)
        assertEquals(.5f, counts.barFraction(3), 0.0001f)
        assertEquals(0f, counts.barFraction(0), 0.0001f)
    }
    @Test fun noRecordsNeverShowInventedBarsOrDivideByZero() {
        val counts = summarizeSavedRecordCounts(emptyList(), emptyList(), 0, 0, 0, 0, 0)
        assertFalse(counts.hasRecords)
        assertTrue(counts.values.all { it == 0 })
        assertEquals(0f, counts.barFraction(0), 0.0001f)
    }
}
