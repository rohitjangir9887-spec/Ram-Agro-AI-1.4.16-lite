package com.ramagro.ai
import com.ramagro.ai.data.seed.AgriData
import org.junit.Assert.*
import org.junit.Test
class FarmLearningCatalogTest {
    @Test fun everyDisplayedLearningReferenceAndMapAttributionCanActuallyOpen() {
        val displayed = FarmLearningCatalog.cards.map { it.url }.distinct() + listOf(
            FarmVisionDraft.ICAR, FarmVisionDraft.KVK, "https://www.openstreetmap.org/copyright")
        for (url in displayed) {
            assertTrue(url, com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(url))
            assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(url + "?farmer=private"))
            assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl(url + "#private"))
        }
        assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl("https://www.openstreetmap.org.evil.test/copyright"))
        assertFalse(com.ramagro.ai.util.IntentHelper.isAllowedReferenceUrl("https://www.openstreetmap.org/user/private"))
    }
    @Test fun staticLibraryPreservesOriginalCautiousReferences() {
        val cards = FarmLearningCatalog.cards
        assertEquals(cards.size, cards.map { it.id }.toSet().size)
        val crops = cards.filter { it.kind == FarmLearningKind.CROP_HEALTH }
        val notes = cards.filter { it.kind == FarmLearningKind.FIELD_NOTE }
        assertEquals(CropDiseaseReference.cards.map { it.source }, crops.map { it.url })
        assertEquals(AgriData.CERTIFIED_FAQ_SEED.distinctBy { "${it.crop}|${it.topic}" }.map { it.answer }, notes.map { it.body })
        assertTrue(notes.all { it.url == FarmVisionDraft.KVK })
        assertTrue(cards.all { it.title.isNotBlank() && it.body.isNotBlank() && it.url.startsWith("https://") })
    }
}
