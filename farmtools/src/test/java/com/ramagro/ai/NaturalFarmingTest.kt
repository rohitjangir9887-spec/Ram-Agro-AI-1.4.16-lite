package com.ramagro.ai

import com.ramagro.ai.data.seed.NaturalFarmingData
import org.junit.Assert.*
import org.junit.Test

class NaturalFarmingTest {
    @Test fun topicQuestionsAreReadableAndSourcesStayInDetail() {
        assertEquals(8, NaturalFarmingData.TOPICS.size)
        for (topic in NaturalFarmingData.TOPICS) {
            assertTrue(topic.source.startsWith("https://icar.gov.in/") || topic.source.startsWith("https://www.icar.gov.in/"))
            assertTrue(topic.question(true).contains(topic.en))
            assertTrue(topic.question(false).contains(topic.hi))
            assertTrue(topic.question(true).contains("safely"))
            assertFalse(topic.question(true).contains("https://"))
            assertFalse(topic.question(false).contains("https://"))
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

    @org.junit.Test fun manualPhotoReferencesAreFixedOfficialBrowserLinksNotEmbeddedImages() {
        val topics = com.ramagro.ai.data.seed.NaturalFarmingData.TOPICS
        val missing = topics.filter { it.photo == null }
        org.junit.Assert.assertEquals(setOf("Jeevamrit", "Beejamrit", "Ghanjeevamrit", "Dashaparni extract", "Brahmastra / Agniastra"), missing.map { it.en }.toSet())
        org.junit.Assert.assertTrue(missing.all { it.manualFigures.isNotEmpty() })
        val links = missing.flatMap { it.manualFigures }.map { it.url }
        org.junit.Assert.assertEquals(setOf(79, 81, 83, 85, 88, 89, 97), missing.flatMap { it.manualFigures }.map { it.pdfPage }.toSet())
        links.forEach { raw ->
            val uri = java.net.URI(raw)
            org.junit.Assert.assertEquals("https", uri.scheme)
            org.junit.Assert.assertEquals("www.niti.gov.in", uri.host)
            org.junit.Assert.assertNull(uri.query)
            org.junit.Assert.assertTrue(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(raw))
            org.junit.Assert.assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(raw + "&private=1"))
        }
        org.junit.Assert.assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl("https://www.niti.gov.in/sites/default/files/2026-03/Training-Manual-English.pdf#page=999"))
    }


    @Test fun eachTopicHasFourBilingualSourceBackedDetailSections() {
        NaturalFarmingData.TOPICS.forEach { topic ->
            val detail = com.ramagro.ai.data.seed.NaturalTopicDetails.forTopic(topic)
            assertEquals(setOf("Materials", "Method", "When and how to use", "Cautions"), detail.sections.map { it.titleEn }.toSet())
            assertTrue(detail.sections.all { it.titleHi.isNotBlank() && it.textHi.isNotBlank() && it.textEn.isNotBlank() })
            assertTrue(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(detail.source))
            assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(detail.source + "&private=1"))
        }
    }
}
