package com.ramagro.ai

import com.ramagro.ai.data.local.CalculationEntity
import com.ramagro.ai.data.local.GrainLogEntity
import com.ramagro.ai.util.GrainNumbers
import org.junit.Assert.*
import org.junit.Test

class FarmPageAskTest {
    @Test fun everyTypedFarmEntryHasBilingualPrefill() {
        FarmEntry.entries.forEach { entry ->
            val en = requireNotNull(FarmPageAsk.question(entry.route, true))
            val hi = requireNotNull(FarmPageAsk.question(entry.route, false))
            assertTrue(en.isNotBlank() && hi.isNotBlank())
            assertNotEquals(en, hi)
        }
        assertNull(FarmPageAsk.question("private://gps/secret", true))
        assertFalse("scanner" in FarmPageAsk.footerRoutes)
        assertFalse("graincalc" in FarmPageAsk.footerRoutes)
        assertTrue(FarmPageAsk.footerRoutes.all { it in FarmDestinations.pages })
    }

    @Test fun selectedCalculationSummaryIsNumericNotPrivate() {
        val npk = CalculationEntity(id=9191, type="npk", crop="गेहूँ", area=2.0, unitLabel="एकड़", ureaKg=40, dapKg=20, mopKg=10, createdAt="PRIVATE-NAME")
        val summary = requireNotNull(FarmAskDraft.calculationSummary(npk))
        assertTrue(summary.contains("urea 40 kg")); assertTrue(summary.contains("NOT a recommendation"))
        assertFalse(summary.contains("9191")); assertFalse(summary.contains("PRIVATE-NAME"))
        assertNull(FarmAskDraft.calculationSummary(npk.copy(unitLabel="PRIVATE-GPS")))
        assertNull(FarmAskDraft.calculationSummary(npk.copy(area=Double.NaN)))
        val seed = GrainLogEntity(crop="PRIVATE-NAME", areaBigha=2.0, seedKg=15.0, totalSeeds=100, createdAt="PRIVATE-DATE")
        val seedText = requireNotNull(FarmAskDraft.seedSummary(seed))
        assertTrue(seedText.contains("15.00 kg")); assertFalse(seedText.contains("PRIVATE"))
        assertNull(FarmAskDraft.seedSummary(seed.copy(seedKg=Double.NaN)))
        assertNull(FarmAskDraft.recordsSummary(0,0,0,0,0))
        assertTrue(FarmAskDraft.recordsSummary(1,2,3,4,5)!!.contains("No record content"))
        assertFalse(FarmAskDraft.build("Question",null,null,null)!!.contains("Saved fertilizer calculation"))
        assertTrue(FarmAskDraft.build("Question",null,null,null,page=summary)!!.contains("Saved fertilizer calculation"))
    }

    @Test fun onlyRecognizedReviewedLocalSummariesRequireNoExternalTools() {
        val plain = requireNotNull(FarmAskDraft.build("Explain wheat rust", null, null, null))
        assertFalse(FarmAskDraftContract.containsReviewedLocalSummary(plain))
        val withSummary = requireNotNull(FarmAskDraft.build("Review area", null, null, "Local farm summary: 2 saved plots"))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(withSummary))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary("Farm question: Review my records\n\nLocal saved record counts only: 2 crop observations"))
        assertFalse(FarmAskDraftContract.containsReviewedLocalSummary("Explain the text Local farm summary:"))
        assertFalse(FarmAskDraftContract.containsReviewedLocalSummary("Farm question: " + "x".repeat(4000)))
    }
    @Test fun boundedCropCalendarContextHasRecordedDatesAndActualAgeWithoutPrivateLabels() {
        val today = java.time.LocalDate.of(2026, 12, 31)
        val summary = requireNotNull(FarmAskDraft.calendarRecordsSummary(listOf(
            "गेहूँ" to java.time.LocalDate.of(2026, 12, 1),
            "PRIVATE LABEL" to java.time.LocalDate.of(2027, 1, 2)
        ), today))
        assertTrue(summary.contains("30 days since sowing"))
        assertTrue(summary.contains("future planned sowing"))
        assertTrue(summary.contains("गेहूँ"))
        assertFalse(summary.contains("PRIVATE LABEL"))
        assertNull(FarmAskDraft.calendarRecordsSummary(emptyList(), today))
        val explicit = requireNotNull(FarmAskDraft.build("Plan my crops", null, null, null, page = summary))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(explicit))
        assertFalse(FarmAskDraft.build("Plan my crops", null, null, null)!!.contains("Local crop calendar summary"))
    }

    @Test fun calendarAndRegionSummariesOnlyAppearWhenExplicitlySelected() {
        val date = java.time.LocalDate.of(2026, 12, 3)
        assertNull(FarmAskDraft.calendarSummary(null, listOf("गेहूँ")))
        assertNull(FarmAskDraft.calendarSummary(date, emptyList()))
        val summary = requireNotNull(FarmAskDraft.calendarSummary(date, listOf("गेहूँ", "PRIVATE-FARM-NAME")))
        assertTrue(summary.contains("2026-12-03")); assertTrue(summary.contains("गेहूँ")); assertFalse(summary.contains("PRIVATE"))
        val region = "Selected public town for crop advice (not device GPS): Sikar, Rajasthan."
        assertFalse(FarmAskDraft.build("Question",null,null,null)!!.contains("Sikar"))
        assertTrue(FarmAskDraft.build("Question",null,null,null,page=summary,region=region)!!.contains("Sikar"))
        // Either selected summary alone is still reviewed context and must not be
        // forwarded to external tools. Plain text/public search without a summary is unchanged.
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(FarmAskDraft.build("Question",null,null,null,page=summary)!!))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(FarmAskDraft.build("Question",null,null,null,region=region)!!))
        assertFalse(FarmAskDraftContract.containsReviewedLocalSummary("Explain Selected public town for crop advice"))
    }
    @Test fun currentGrainSummaryUsesOnlyValidatedCurrentInputsAndMustBeSelected() {
        val unit = 2529.285
        val seed = GrainNumbers.seed(2.0, 40.0, 25.0, 85.0, unit)
        val water = GrainNumbers.water(2.0, 12.0, unit)
        val area = GrainNumbers.area(2.0, unit)
        val summary = requireNotNull(FarmAskDraft.currentGrainSummary("PRIVATE-FARM", seed, water, area, 6.7, unit))
        assertFalse(summary.contains("PRIVATE-FARM"))
        assertTrue(summary.contains("Current on-device grain calculator, NOT a recommendation:"))
        assertTrue(summary.contains("chosen rate 40.00 kg/acre"))
        assertTrue(summary.contains("calculated 60702.84 L"))
        assertTrue(summary.contains("entered laboratory pH 6.70"))
        assertFalse(FarmAskDraft.build("Question", null, null, null)!!.contains("Current on-device grain calculator"))
        val reviewed = requireNotNull(FarmAskDraft.build("Question", null, null, null, page = summary))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(reviewed))
        // Caller outputs cannot spoof calculated values.
        val forged = seed.copy(kg = 99999.0, seeds = 99999)
        assertEquals(summary, FarmAskDraft.currentGrainSummary("PRIVATE-FARM", forged, water, area, 6.7, unit))
        assertNull(FarmAskDraft.currentGrainSummary("गेहूँ", GrainNumbers.seed(null, null, null, null, unit),
            GrainNumbers.water(null, null, unit), GrainNumbers.area(null, unit), Double.NaN, unit))
        assertNull(FarmAskDraft.currentGrainSummary("गेहूँ", seed, water, area, 6.7, Double.NaN))
    }


    @Test fun directQuestionIsNonblankAndBoundedSeparatelyFromReviewedDraft() {
        assertFalse(FarmAskDraftContract.validQuestion(null))
        assertFalse(FarmAskDraftContract.validQuestion("  "))
        assertTrue(FarmAskDraftContract.validQuestion("x".repeat(FarmAskDraftContract.MAX_QUESTION_LENGTH)))
        assertFalse(FarmAskDraftContract.validQuestion("x".repeat(FarmAskDraftContract.MAX_QUESTION_LENGTH + 1)))
        assertTrue(FarmAskDraftContract.validDraft("x".repeat(FarmAskDraftContract.MAX_QUESTION_LENGTH + 1)))
    }
    @Test fun reportContextIsTheActuallyOpenedRecordAndNeverAnOldPageOrExample() {
        val report = com.ramagro.ai.data.repository.FarmReferenceTrust.observation(
            "private-id", "pest", "गेहूँ", "leaf", "content://private-photo", "private-place", "private-date")
        assertNull(FarmPageAsk.selectedObservation("reports", report))
        assertNull(FarmPageAsk.selectedObservation("weather", report))
        assertNull(FarmPageAsk.selectedObservation("report", null))
        val selected = requireNotNull(FarmPageAsk.selectedObservation("report", report))
        assertTrue(selected.contains("गेहूँ")); assertFalse(selected.contains("private-")); assertFalse(selected.contains("content://"))
    }

    @Test fun currentCalculationAndDiaryCountAreBoundedReviewedContext() {
        val result = com.ramagro.ai.data.model.FertilizerResult("PRIVATE", 2.0, "PRIVATE LABEL", 4, 0.1, 6, 0.1, 8, 0.2)
        val summary = requireNotNull(FarmAskDraft.currentFertilizerSummary(result, "गेहूँ", 1.25))
        assertTrue(summary.contains("1.25 acres")); assertTrue(summary.contains("NOT a recommendation"))
        assertFalse(summary.contains("PRIVATE")); assertNull(FarmAskDraft.currentFertilizerSummary(result, "गेहूँ", Double.NaN))
        val exact = requireNotNull(FarmAskDraft.build("Review this", null, null, null, page = summary))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(exact))
        assertTrue(FarmAskDraft.recordsSummary(0,0,0,0,0,1)!!.contains("1 diary entries"))
    }

}
