package me.rerere.rikkahub.data.ai.media

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ImageAspectRatio
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.io.MediaMemoryBudget
import me.rerere.common.io.StagedAttachment
import java.io.File
import java.net.URI

/**
 * A short, explicit size adjustment. Bare "1:1 chat/call" is not an image request.
 * The parser never runs on model text or from a background task.
 */
private val ratioOnly = Regex(
    """(?i)^(?:(?:please|mujhe|muje|मुझे)\s+)?(?:(?:aspect\s+ratio|photo|image|picture|crop|resize|फोटो|तस्वीर|इमेज)\s+)?(1\s*:\s*1|9\s*:\s*16|16\s*:\s*9|square|portrait|landscape)(?:\s*(?:mein|me|में|मे|ratio|size|aspect\s+ratio))?(?:\s+(?:kar\s+do|kardo|karo|bana\s+do|bna\s+do|कर\s*दो|करो|बना\s*दो))?[.!। ]*$"""
)

internal fun parseImageAspectFollowUp(text: String): ImageAspectRatio? {
    val ratio = ratioOnly.matchEntire(text.trim())?.groupValues?.get(1)
        ?.replace(Regex("\\s+"), "")?.lowercase() ?: return null
    return when (ratio) {
        "1:1", "square" -> ImageAspectRatio.SQUARE
        "9:16", "portrait" -> ImageAspectRatio.PORTRAIT
        "16:9", "landscape" -> ImageAspectRatio.LANDSCAPE
        else -> null
    }
}

internal fun ImageAspectRatio.label(): String = when (this) {
    ImageAspectRatio.SQUARE -> "1:1"
    ImageAspectRatio.PORTRAIT -> "9:16"
    ImageAspectRatio.LANDSCAPE -> "16:9"
}

internal data class CenterCrop(val x: Int, val y: Int, val width: Int, val height: Int)

internal fun centerCropForRatio(width: Int, height: Int, ratio: ImageAspectRatio): CenterCrop? {
    val (horizontal, vertical) = when (ratio) {
        ImageAspectRatio.SQUARE -> 1 to 1
        ImageAspectRatio.PORTRAIT -> 9 to 16
        ImageAspectRatio.LANDSCAPE -> 16 to 9
    }
    if (width <= 0 || height <= 0) return null
    val scale = minOf(width / horizontal, height / vertical)
    if (scale == 0) return null
    val w = horizontal * scale
    val h = vertical * scale
    return CenterCrop((width - w) / 2, (height - h) / 2, w, h)
}

/** Actual assistant image from the immediately preceding turn, or an expressly attached photo.
 * Source is never modified or automatically uploaded; no failed/uncertain generation is replayed. */
internal suspend fun directImageAspectFollowUp(
    parts: List<UIMessagePart>,
    userInitiated: Boolean,
    previousMessages: List<UIMessage>,
    hindi: Boolean,
    crop: suspend (String, ImageAspectRatio) -> String?,
): List<UIMessagePart>? {
    if (!userInitiated || parts.any { it !is UIMessagePart.Text && it !is UIMessagePart.Image }) return null
    val text = parts.filterIsInstance<UIMessagePart.Text>().singleOrNull()?.text ?: return null
    val ratio = parseImageAspectFollowUp(text) ?: return null
    // A freshly attached image plus a matching ratio instruction is also explicit consent
    // for this local, non-destructive edit; without the ratio it stays a normal vision turn.
    val attachedImages = parts.filterIsInstance<UIMessagePart.Image>()
    val previousUserIndex = previousMessages.indexOfLast { it.role == MessageRole.USER }
    val previousUser = previousMessages.getOrNull(previousUserIndex)
    val priorAssistant = if (previousUserIndex < 0) emptyList() else previousMessages.drop(previousUserIndex + 1)
        .filter { it.role == MessageRole.ASSISTANT }
    val images = attachedImages.ifEmpty { priorAssistant.flatMap { it.parts }.filterIsInstance<UIMessagePart.Image>() }
    val previousCreation = (previousUser?.parts?.singleOrNull() as? UIMessagePart.Text)
        ?.text?.let(MediaCreationIntent::parse)?.type == CreationType.IMAGE
    if (images.isEmpty() && !previousCreation) return null
    fun note(en: String, hi: String): List<UIMessagePart> = listOf(UIMessagePart.Text(if (hindi) hi else en))
    if (images.size != 1) return note(
        "I need one completed image to resize to ${ratio.label()}. The earlier request has not been repeated. Please attach or create the image you want to resize.",
        "${ratio.label()} में आकार बदलने के लिए एक पूरी तस्वीर चाहिए। पिछला अनुरोध दोहराया नहीं गया है। तस्वीर संलग्न करें या नई बनाएं।")
    val outputUri = try {
        crop(images.single().url, ratio)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
    if (outputUri == null) return note(
        "I couldn't resize the earlier image locally. The original is unchanged. Please attach the image again to resize it to ${ratio.label()}. No NVIDIA request was submitted.",
        "पहली तस्वीर का आकार फ़ोन पर नहीं बदल पाया। मूल तस्वीर सुरक्षित है। ${ratio.label()} में बदलने के लिए तस्वीर फिर संलग्न करें। NVIDIA को कोई अनुरोध नहीं भेजा गया।")
    return listOf(UIMessagePart.Image(outputUri), UIMessagePart.Text(
        if (hindi) "${ratio.label()} में बीच से क्रॉप की हुई तस्वीर। मूल तस्वीर सुरक्षित है।"
        else "Center-cropped to ${ratio.label()}. Your original image is unchanged."))
}

/** Decode only a pre-existing app-owned image. Preserve the input, strip metadata by
 * re-encoding, size-bound decode and stage the new image before returning a local URL. */
internal suspend fun cropStoredChatImage(uploadDir: File, sourceUrl: String, ratio: ImageAspectRatio): String? =
    withContext(Dispatchers.IO) {
        if (!sourceUrl.startsWith("file://")) return@withContext null
        val source = runCatching { File(URI(sourceUrl)) }.getOrNull() ?: return@withContext null
        if (!StagedAttachment.isStoredChild(uploadDir, source) || !source.isFile) return@withContext null
        currentCoroutineContext().ensureActive()
        // ImageDecoder applies source EXIF orientation. Largest decoded side <= 2048 px.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largest = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
            if (largest > 2048) {
                val sample = ((largest.toLong() + 2047) / 2048).toInt().coerceAtLeast(1)
                decoder.setTargetSampleSize(sample)
            }
        }
        var cropped: Bitmap? = null
        var destination: File? = null
        var published = false
        try {
            currentCoroutineContext().ensureActive()
            val area = centerCropForRatio(bitmap.width, bitmap.height, ratio) ?: return@withContext null
            val result = Bitmap.createBitmap(bitmap, area.x, area.y, area.width, area.height)
            cropped = result
            val alpha = result.hasAlpha()
            val file = File(uploadDir, generatedImageFilename(0, if (alpha) "png" else "jpg"))
            destination = file
            val budget = MediaMemoryBudget.inlineBytes(Runtime.getRuntime().maxMemory())
            StagedAttachment(file, -1, budget).use { staged ->
                check(result.compress(if (alpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                    if (alpha) 100 else 95, staged)) { "Could not encode resized image." }
                currentCoroutineContext().ensureActive()
                staged.commit()
                published = true
            }
            currentCoroutineContext().ensureActive()
            "file://${file.absolutePath}"
        } catch (e: Exception) {
            if (published) destination?.delete()
            throw e
        } finally {
            cropped?.takeIf { it !== bitmap }?.recycle()
            bitmap.recycle()
        }
    }
