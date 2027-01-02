package com.ramagro.ai.ui.screens

/** A single platform-advertised installed, offline voice; remote voices are never eligible. */
internal data class FarmScanVoice(val name: String, val language: String, val region: String,
    val network: Boolean, val notInstalled: Boolean)

internal fun farmScanVoice(english: Boolean, voices: List<FarmScanVoice>): FarmScanVoice? = voices
    .filter { !it.network && !it.notInstalled && it.language.equals(if (english) "en" else "hi", true) }
    .sortedWith(compareByDescending<FarmScanVoice> { it.region.equals("IN", true) }.thenBy { it.name })
    .firstOrNull()

/** Preserve the full reply while respecting the platform's per-utterance limit. */
internal fun farmScanSpeechChunks(text: String, max: Int): List<String> {
    if (max < 2 || text.isBlank()) return emptyList()
    val chunks = mutableListOf<String>()
    var at = 0
    while (at < text.length) {
        var end = minOf(text.length, at + max)
        if (end < text.length && Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])) end--
        if (end < text.length) {
            // Prefer a nearby word boundary, but never lose text or split a surrogate pair.
            val space = text.lastIndexOf(' ', end - 1)
            if (space > at + max / 2) end = space + 1
        }
        chunks += text.substring(at, end)
        at = end
    }
    return chunks
}
