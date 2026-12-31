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
    @Test fun referencePhotosAreFixedLicensedTopicExamplesOnly() {
        val topics = NaturalFarmingData.TOPICS.filter { it.photo != null }
        assertEquals(setOf("Mulching", "Vermicompost", "Neem-based formulations"), topics.map { it.en }.toSet())
        topics.forEach { topic ->
            val photo = requireNotNull(topic.photo)
            assertTrue(photo.source.startsWith("https://commons.wikimedia.org/wiki/File:"))
            assertTrue(photo.image.startsWith("https://upload.wikimedia.org/wikipedia/commons/"))
            assertFalse(photo.image.contains('?'))
            assertTrue(photo.licenseUrl.startsWith("https://creativecommons.org/licenses/"))
            assertTrue(photo.author.isNotBlank())
        }
        assertTrue(requireNotNull(topics.first { it.en.startsWith("Neem") }.photo).titleEn.contains("not a finished formulation"))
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
