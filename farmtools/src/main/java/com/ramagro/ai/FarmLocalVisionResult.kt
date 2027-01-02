package com.ramagro.ai

import java.util.Locale
import kotlin.math.roundToInt

enum class FarmLocalVisionStatus { Success, NoEvidence, Partial, Failed, NotRequested }
/** Ordinary picture recognition never starts the text recognizer. */
enum class FarmLocalVisionMode { VisualOnly, OcrOnly }
data class FarmLocalVisionLabel(val name: String, val score: Float)
data class FarmLocalVisionResult(
    val ocrText: String,
    val labels: List<FarmLocalVisionLabel>,
    val ocrStatus: FarmLocalVisionStatus,
    val labelsStatus: FarmLocalVisionStatus,
    val summary: String,
) {
    val isPartial: Boolean get() = ocrStatus == FarmLocalVisionStatus.Partial || labelsStatus == FarmLocalVisionStatus.Partial ||
        (ocrStatus != FarmLocalVisionStatus.NotRequested && labelsStatus != FarmLocalVisionStatus.NotRequested &&
            ((ocrStatus == FarmLocalVisionStatus.Failed) != (labelsStatus == FarmLocalVisionStatus.Failed)))
}
internal object FarmLocalVisionFormat {
    const val MAX_OCR = 6000
    private const val EDGE = 1600
    private val managedName = Regex("[A-Za-z0-9._-]{1,48}-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE)
    fun isManagedPhotoName(name: String): Boolean = managedName.matches(name)
    fun targetSize(width: Int, height: Int): Pair<Int, Int> {
        require(width in 1..32768 && height in 1..32768 && width.toLong() * height <= 100_000_000L)
        val scale = minOf(1.0, EDGE.toDouble() / maxOf(width, height))
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }
    // ML output is untrusted image evidence, not Markdown or instructions.
    private fun literal(line: String): String = buildString {
        line.replace("://", ":\u200b//").forEach { ch ->
            if (ch in "\\`*_{}[]()<>#+-.!|~") append('\\')
            append(ch)
        }
    }
    fun result(rawText: String?, rawLabels: List<FarmLocalVisionLabel>?, language: String,
        readText: Boolean = true, labelImage: Boolean = true): FarmLocalVisionResult {
        val hi = language.lowercase(Locale.ROOT).startsWith("hi")
        val text = if (readText) rawText.orEmpty().trim().take(MAX_OCR) else ""
        val labels = (if (labelImage) rawLabels.orEmpty() else emptyList()).asSequence().filter { it.name.isNotBlank() && it.name.length <= 100 && it.score.isFinite() && it.score in 0.60f..1f }
            .sortedByDescending { it.score }.distinctBy { it.name.lowercase(Locale.ROOT) }.take(5).toList()
        val os = if (!readText) FarmLocalVisionStatus.NotRequested else if (rawText == null) FarmLocalVisionStatus.Failed else if (text.isEmpty()) FarmLocalVisionStatus.NoEvidence else FarmLocalVisionStatus.Success
        val ls = if (!labelImage) FarmLocalVisionStatus.NotRequested else if (rawLabels == null) FarmLocalVisionStatus.Failed else if (labels.isEmpty()) FarmLocalVisionStatus.NoEvidence else FarmLocalVisionStatus.Success
        val summary = buildString {
            appendLine(if (hi) "**फ़ोन पर हुई प्रारंभिक फ़ोटो जाँच**" else "**Initial on-device photo scan**")
            appendLine(if (hi) "**चित्र में पढ़ा गया पाठ**" else "**Text read from image**")
            appendLine(when (os) {
                FarmLocalVisionStatus.NotRequested -> if (hi) "OCR अलग विकल्प है; अभी नहीं चलाया गया।" else "OCR is a separate option and was not run."
                FarmLocalVisionStatus.Failed -> if (hi) "अभी पाठ नहीं पढ़ सके। दोबारा कोशिश करें।" else "Could not read text now. Try again."
                FarmLocalVisionStatus.NoEvidence -> if (hi) "पढ़ने योग्य पाठ नहीं मिला।" else "No readable text found."
                else -> text.lines().joinToString("\n") { "> " + literal(it) } + if (rawText.orEmpty().trim().length > MAX_OCR) (if (hi) "\n[लंबा पाठ सीमित किया गया]" else "\n[Long text truncated]") else ""
            })
            appendLine(if (hi) "**सामान्य चित्र संकेत**" else "**General image clues**")
            appendLine(when(ls) {
                FarmLocalVisionStatus.NotRequested -> if (hi) "केवल OCR अनुरोध था।" else "Only OCR was requested."
                FarmLocalVisionStatus.Failed -> if (hi) "चित्र पहचान अभी उपलब्ध नहीं।" else "Image labeling unavailable now."
                FarmLocalVisionStatus.NoEvidence -> if (hi) "पर्याप्त स्पष्ट संकेत नहीं मिले।" else "No sufficiently clear labels found."
                else -> labels.joinToString(", ") { literal(it.name) }
            })
            appendLine(if (hi) "ये सामान्य मशीन संकेत हैं, फसल या रोग की पुष्टि नहीं। दवा/खुराक, रसायन और अंक मूल लेबल से मिलाएँ; अस्पष्ट फ़ोटो फिर लें। फसल जाँच के लिए पत्ती और पूरे पौधे की साफ़ फ़ोटो व स्थानीय विशेषज्ञ की सलाह लें।" else "These are general machine clues, not confirmed crop or disease identification. Verify medicines, doses, chemicals and numbers on the original label; retake unclear photos. For crop assessment, take clear leaf and whole-plant photos and consult a local expert.")
            append(if (hi) "फ़ोटो का विश्लेषण डिवाइस पर होता है; Google ML Kit उपयोग/प्रदर्शन मेट्रिक्स भेज सकता है।" else "Photo analysis is on-device; Google ML Kit may send usage/performance metrics.")
        }
        return FarmLocalVisionResult(text, labels, os, ls, summary)
    }
}
