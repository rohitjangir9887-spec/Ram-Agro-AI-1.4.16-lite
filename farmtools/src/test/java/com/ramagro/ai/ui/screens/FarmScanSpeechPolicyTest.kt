package com.ramagro.ai.ui.screens

import org.junit.Assert.*
import org.junit.Test

class FarmScanSpeechPolicyTest {
    @Test fun neverSelectsCloudMissingOrWrongLanguageVoice() {
        val voices = listOf(
            FarmScanVoice("cloud", "hi", "IN", true, false),
            FarmScanVoice("missing", "hi", "IN", false, true),
            FarmScanVoice("English", "en", "IN", false, false),
        )
        assertNull(farmScanVoice(false, voices))
        assertEquals("English", farmScanVoice(true, voices)?.name)
    }
    @Test fun prefersInstalledIndiaVoiceWithoutForcingDownload() {
        assertEquals("india", farmScanVoice(false, listOf(
            FarmScanVoice("another", "hi", "NP", false, false),
            FarmScanVoice("india", "hi", "IN", false, false)
        ))?.name)
    }
    @Test fun textChunksPreserveExactReplyAndUnicode() {
        val text = "पहला जवाब 🌾 दूसरी बात। " + "अ".repeat(25)
        val chunks = farmScanSpeechChunks(text, 7)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= 7 && !Character.isHighSurrogate(it.last()) })
        assertTrue(farmScanSpeechChunks("", 7).isEmpty())
    }
}
