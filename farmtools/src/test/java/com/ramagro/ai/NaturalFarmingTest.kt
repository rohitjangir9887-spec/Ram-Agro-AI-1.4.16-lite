package com.ramagro.ai

import com.ramagro.ai.data.seed.NaturalFarmingData
import org.junit.Assert.*
import org.junit.Test

class NaturalFarmingTest {
    @Test fun topicQuestionsCiteExactTrainingSourcesWithoutInventingDosage() {
        assertEquals(8, NaturalFarmingData.TOPICS.size)
        for (topic in NaturalFarmingData.TOPICS) {
            assertTrue(topic.source.startsWith("https://icar.gov.in/") || topic.source.startsWith("https://www.icar.gov.in/"))
            assertTrue(topic.question(true).contains(topic.source))
            assertTrue(topic.question(false).contains(topic.source))
            assertTrue(topic.question(true).contains("Do not invent"))
        }
    }
    @Test fun amountUsesOnlyEnteredValues() {
        val amount = requireNotNull(NaturalQuantity.parse("2.5", "4", "L"))
        assertEquals(10.0, amount.total, 0.00001)
        assertEquals(0.0, requireNotNull(NaturalQuantity.parse("2", "0", "kg")).total, 0.00001)
        assertNull(NaturalQuantity.parse("NaN", "2", "L"))
        assertNull(NaturalQuantity.parse("0", "2", "L"))
        assertNull(NaturalQuantity.parse("2", "-1", "L"))
        assertNull(NaturalQuantity.parse("2", "1", "unknown"))
    }
    @Test fun onlyReviewedCalculationSummaryIsProtected() {
        val summary = requireNotNull(NaturalQuantity.parse("1.5", "2", "kg")).summary()
        val draft = requireNotNull(FarmAskDraft.build("Review arithmetic", null, null, null, page = summary))
        assertTrue(draft.contains(summary))
        assertTrue(FarmAskDraftContract.containsReviewedLocalSummary(draft))
        assertFalse(summary.contains("recommended dose", ignoreCase = true) && !summary.contains("not a recommended dose"))
        assertFalse(FarmAskDraftContract.containsReviewedLocalSummary(requireNotNull(FarmAskDraft.build("Review arithmetic", null, null, null))))
    }
}
