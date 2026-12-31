package com.ramagro.ai

import org.junit.Assert.*
import org.junit.Test

class FarmChatReferenceContextTest {
    @Test fun relevantHindiAndEnglishQuestionsSelectSmallPublicCards() {
        val hindi = requireNotNull(FarmChatReferenceContext.forQuestion("गेहूं में रोग, पत्तियाँ पीली हैं"))
        assertTrue(hindi.contains("Stripe (yellow) rust"))
        assertTrue(hindi.contains("https://agritech.tnau.ac.in/"))
        assertTrue(hindi.length <= 1350)
        val english = requireNotNull(FarmChatReferenceContext.forQuestion("rice blast symptoms"))
        assertTrue(english.contains("Rice blast"))
        assertTrue(english.contains("not diagnoses or live retrieval"))
    }

    @Test fun privateTextAndIrrelevantTopicsAreNotIncluded() {
        val context = requireNotNull(FarmChatReferenceContext.forQuestion("wheat rust on plot SecretPlot 26.99999"))
        assertFalse(context.contains("SecretPlot"))
        assertFalse(context.contains("26.99999"))
        assertFalse(context.contains("White rust"))
        assertNull(FarmChatReferenceContext.forQuestion("Weather for wheat"))
        assertNull(FarmChatReferenceContext.forQuestion("wheat market price"))
        assertNull(FarmChatReferenceContext.forQuestion("hello"))
        assertNull(FarmChatReferenceContext.forQuestion(null))
    }

    @Test fun noDuplicateReviewedFarmPromptOrOversizeInput() {
        assertNull(FarmChatReferenceContext.forQuestion("Farm question: wheat rust\n\nOffline reference checks"))
        assertNull(FarmChatReferenceContext.forQuestion("wheat rust " + "x".repeat(1300)))
    }
    @Test fun shortDiseaseTermsAndHindiGenderVariantsSelectCards() {
        assertTrue(requireNotNull(FarmChatReferenceContext.forQuestion("rice blast")).contains("Rice blast"))
        assertTrue(requireNotNull(FarmChatReferenceContext.forQuestion("गेहूं की पत्तियां पीली हैं")).contains("Stripe (yellow) rust"))
        assertTrue(requireNotNull(FarmChatReferenceContext.forQuestion("tomato spots")).contains("Early blight"))
        assertTrue(requireNotNull(FarmChatReferenceContext.forQuestion("गेहूं में धब्बों की समस्या")).contains("Stripe (yellow) rust"))
        assertNull(FarmChatReferenceContext.forQuestion("rice market price"))
        assertNull(FarmChatReferenceContext.forQuestion("yellow flowers"))
    }
}
