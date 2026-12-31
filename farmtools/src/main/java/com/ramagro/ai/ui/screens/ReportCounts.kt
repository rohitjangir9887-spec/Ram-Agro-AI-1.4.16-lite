package com.ramagro.ai.ui.screens

import com.ramagro.ai.data.model.PestRadarReport
import com.ramagro.ai.data.model.ScanReport
import com.ramagro.ai.data.repository.FarmReferenceTrust

/** Actual local record counts, not unique farms, diagnoses, severity or estimated yield. */
internal data class SavedRecordCounts(
    val observations: Int,
    val plotRecords: Int,
    val calculations: Int,
    val slips: Int,
    val diaryEntries: Int,
) {
    val values: List<Int> get() = listOf(observations, plotRecords, calculations, slips, diaryEntries)
    val hasRecords: Boolean get() = values.any { it > 0 }
    fun barFraction(count: Int): Float =
        (count.coerceAtLeast(0).toFloat() / (values.maxOrNull()?.coerceAtLeast(1) ?: 1)).coerceIn(0f, 1f)
}

/** Exclude bundled examples and non-owner historic radar/synthetic weather observations. */
internal fun summarizeSavedRecordCounts(
    reports: List<ScanReport>,
    legacyPestReports: List<PestRadarReport>,
    plotRecords: Int,
    fertilizerCalculations: Int,
    seedCalculations: Int,
    slips: Int,
    diaryEntries: Int,
): SavedRecordCounts = SavedRecordCounts(
    observations = reports.count { !FarmReferenceTrust.isBundledExample(it.id) } +
        legacyPestReports.count { it.isUserOwned },
    plotRecords = plotRecords,
    calculations = fertilizerCalculations + seedCalculations,
    slips = slips,
    diaryEntries = diaryEntries,
)
