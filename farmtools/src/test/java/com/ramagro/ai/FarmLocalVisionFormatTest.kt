package com.ramagro.ai
import org.junit.Assert.*
import org.junit.Test

class FarmLocalVisionFormatTest {
    @Test fun bilingualRawAndMarkdownDisplay() {
        val raw = "WHEAT 12 kg\nगेहूँ १२ किलो\n![x](https://invalid.example/a.png)"
        val result = FarmLocalVisionFormat.result(raw, listOf(FarmLocalVisionLabel("Plant", .82f)), "hi-IN")
        assertEquals(raw, result.ocrText)
        assertEquals(FarmLocalVisionStatus.Success, result.ocrStatus)
        assertEquals(listOf("Plant"), result.labels.map { it.name })
        assertTrue(result.summary.contains("फ़ोटो")); assertTrue(result.summary.contains("रोग की पुष्टि नहीं"))
        assertFalse(result.summary.contains("![x](https://")); assertFalse(result.summary.contains("https://")); assertTrue(result.summary.contains("गेहूँ"))
        assertFalse(result.isPartial)
    }
    @Test fun noEvidenceNeverInventsDiagnosis() {
        val result = FarmLocalVisionFormat.result("", emptyList(), "en")
        assertEquals(FarmLocalVisionStatus.NoEvidence, result.ocrStatus)
        assertEquals(FarmLocalVisionStatus.NoEvidence, result.labelsStatus)
        assertTrue(result.labels.isEmpty()); assertTrue(result.ocrText.isEmpty())
        assertTrue(result.summary.contains("not confirmed crop or disease"))
    }
    @Test fun partialAndTotalFailureDistinct() {
        val partial = FarmLocalVisionFormat.result("Label", null, "en")
        assertTrue(partial.isPartial); assertEquals(FarmLocalVisionStatus.Failed, partial.labelsStatus)
        val total = FarmLocalVisionFormat.result(null, null, "hi")
        assertFalse(total.isPartial); assertEquals(FarmLocalVisionStatus.Failed, total.ocrStatus); assertEquals(FarmLocalVisionStatus.Failed, total.labelsStatus)
    }
    @Test fun labelsUseActualFiniteScoresAndBoundedText() {
        val result = FarmLocalVisionFormat.result("A".repeat(7000), listOf(
            FarmLocalVisionLabel("Plant", .92f), FarmLocalVisionLabel("plant", .7f), FarmLocalVisionLabel("Dog", Float.NaN), FarmLocalVisionLabel("Leaf", .59f), FarmLocalVisionLabel("Invalid", 1.1f), FarmLocalVisionLabel("Photo", .65f)
        ), "en")
        assertEquals(6000,result.ocrText.length); assertTrue(result.summary.contains("Long text truncated"))
        assertEquals(listOf(FarmLocalVisionLabel("Plant",.92f),FarmLocalVisionLabel("Photo",.65f)), result.labels)
    }
    @Test fun generatedPhotoNameAndDimensions() {
        val id = "efdab654-4567-44ae-a162-12d31bc0ead2"
        assertTrue(FarmLocalVisionFormat.isManagedPhotoName("crop-photo-$id.jpg")); assertTrue(FarmLocalVisionFormat.isManagedPhotoName("earlier-chat-$id.PNG"))
        assertFalse(FarmLocalVisionFormat.isManagedPhotoName("../crop-photo-$id.jpg")); assertFalse(FarmLocalVisionFormat.isManagedPhotoName("crop-photo-$id.exe")); assertFalse(FarmLocalVisionFormat.isManagedPhotoName("photo.jpg"))
        assertEquals(1600 to 800, FarmLocalVisionFormat.targetSize(4000,2000)); assertEquals(800 to 1600, FarmLocalVisionFormat.targetSize(2000,4000)); assertEquals(400 to 200, FarmLocalVisionFormat.targetSize(400,200))
        assertTrue(runCatching { FarmLocalVisionFormat.targetSize(32768,32768) }.isFailure)
        assertTrue(runCatching { FarmLocalVisionFormat.targetSize(0,200) }.isFailure)
    }

    @Test fun modeSeparatesEvidenceAndDoesNotReportSkippedStageAsFailure() {
        val visual = FarmLocalVisionFormat.result("private text not requested", listOf(FarmLocalVisionLabel("Plant", .82f)), "en",
            readText = false, labelImage = true)
        assertEquals(FarmLocalVisionStatus.NotRequested, visual.ocrStatus)
        assertTrue(visual.ocrText.isEmpty())
        assertFalse(visual.summary.contains("private text"))
        assertFalse(visual.isPartial)
        assertEquals(listOf("Plant"), visual.labels.map { it.name })
        val ocr = FarmLocalVisionFormat.result("WHEAT 123", listOf(FarmLocalVisionLabel("Plant", .82f)), "en",
            readText = true, labelImage = false)
        assertEquals(FarmLocalVisionStatus.Success, ocr.ocrStatus)
        assertEquals("WHEAT 123", ocr.ocrText)
        assertEquals(FarmLocalVisionStatus.NotRequested, ocr.labelsStatus)
        assertTrue(ocr.labels.isEmpty())
        assertFalse(ocr.isPartial)
    }
}
