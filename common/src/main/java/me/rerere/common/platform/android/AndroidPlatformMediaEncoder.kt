package me.rerere.common.platform.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.os.Build
import android.util.Base64
import android.util.Base64OutputStream
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import me.rerere.common.io.MediaMemoryBudget
import me.rerere.common.platform.PlatformMediaEncoder

class AndroidPlatformMediaEncoder : PlatformMediaEncoder {
    private val inlineLimit get() = MediaMemoryBudget.inlineBytes(Runtime.getRuntime().maxMemory())

    override fun maxInlineRequestChars(): Long = 2L * inlineLimit

    override fun encodeImage(url: String, withPrefix: Boolean): Result<String> = runCatching {
        // Remote references stay URLs; never request an arbitrary URL on the phone.
        if (url.startsWith("https:") || url.startsWith("http:")) return@runCatching url
        require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) { "Safe image encoding requires Android 9 or later" }
        val source = when {
            url.startsWith("file://") -> {
                val uri = url.toUri()
                require(uri.authority.isNullOrEmpty()) { "Invalid local image URI" }
                val file = File(requireNotNull(uri.path) { "Invalid file URI" })
                require(file.isFile && file.length() > 0) { "Attachment is no longer available" }
                require(file.length() <= MAX_LOCAL_IMAGE_BYTES) { MediaMemoryBudget.sizeMessage() }
                ImageDecoder.createSource(file)
            }
            url.startsWith("data:") -> {
                val comma = url.indexOf(',')
                require(comma > 0 && url.substring(0, comma).matches(Regex("data:image/[a-zA-Z0-9.+-]+;base64"))) {
                    "Unsupported inline image format"
                }
                require(url.length.toLong() - comma - 1 <= ((inlineLimit + 2) / 3) * 4) { MediaMemoryBudget.sizeMessage() }
                val bytes = Base64.decode(url.substring(comma + 1), Base64.DEFAULT)
                require(bytes.isNotEmpty() && bytes.size.toLong() <= inlineLimit) { MediaMemoryBudget.sizeMessage() }
                ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            }
            else -> error("Unsupported attachment URL")
        }
        // Always encode actual decoded, correctly oriented pixels for local/inline images;
        // JPEG/PNG metadata is never copied. GIF/animated WebP are intentionally one still
        // frame for image understanding, not a video. The original local file stays unchanged.
        encodeSanitizedStill(source, withPrefix)
    }
    override fun encodeVideo(url: String, withPrefix: Boolean) = encodeBinary(url, withPrefix, "video")
    override fun encodeAudio(url: String, withPrefix: Boolean) = encodeBinary(url, withPrefix, "audio")

    private fun encodeBinary(url: String, withPrefix: Boolean, kind: String): Result<String> = runCatching {
        when {
            url.startsWith("https:") || url.startsWith("http:") -> url
            url.startsWith("data:") -> {
                val comma = url.indexOf(',')
                require(comma >= 0 && url.length.toLong() - comma - 1 <= ((inlineLimit + 2) / 3) * 4) {
                    MediaMemoryBudget.sizeMessage()
                }
                if (withPrefix) url else url.substring(comma + 1)
            }
            url.startsWith("file://") -> {
                val file = File(requireNotNull(url.toUri().path) { "Invalid file URI" })
                require(file.isFile) { "Attachment is no longer available" }
                require(file.length() <= inlineLimit) { MediaMemoryBudget.sizeMessage() }
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                    ?.takeIf { it.startsWith("$kind/") } ?: if (kind == "audio") "audio/mpeg" else "video/mp4"
                encodeBounded(mime, withPrefix) { output -> file.inputStream().use { it.copyTo(output, 64 * 1024) } }
            }
            else -> error("Unsupported attachment URL")
        }
    }

    private fun encodeBounded(mime: String, withPrefix: Boolean, write: (OutputStream) -> Unit): String {
        val limit = inlineLimit
        val sink = ByteArrayOutputStream()
        var written = 0L
        Base64OutputStream(sink, Base64.NO_WRAP).use { base64 ->
            val bounded = object : OutputStream() {
                override fun write(value: Int) {
                    require(written < limit) { MediaMemoryBudget.sizeMessage() }
                    base64.write(value); written++
                }
                override fun write(buffer: ByteArray, offset: Int, length: Int) {
                    require(length.toLong() <= limit - written) { MediaMemoryBudget.sizeMessage() }
                    base64.write(buffer, offset, length); written += length
                }
            }
            write(bounded)
        }
        val encoded = sink.toString("US-ASCII")
        return if (withPrefix) "data:$mime;base64,$encoded" else encoded
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun encodeSanitizedStill(source: ImageDecoder.Source, withPrefix: Boolean): String {
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width; val h = info.size.height
            require(w in 1..32768 && h in 1..32768 && w.toLong() * h <= MAX_DECODE_PIXELS) { "Unsupported image dimensions" }
            require(info.mimeType in supportedDecoderTypes) { "Unsupported image format" }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val scale = minOf(1.0, 2048.0 / maxOf(w, h))
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            decoder.setOnPartialImageListener { false }
        }
        var flattened: Bitmap? = null
        try {
            // White background avoids transparent OCR text turning black in JPEG. This is
            // only the provider copy; the chat attachment can retain its original alpha.
            val pixels = if (bitmap.hasAlpha()) Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                flattened = it
                it.eraseColor(Color.WHITE)
                Canvas(it).drawBitmap(bitmap, 0f, 0f, null)
            } else bitmap
            return encodeBounded("image/jpeg", withPrefix) { output ->
                check(pixels.compress(Bitmap.CompressFormat.JPEG, 90, output)) { "Could not encode image" }
            }
        } finally {
            flattened?.recycle()
            bitmap.recycle()
        }
    }

    private companion object {
        const val MAX_LOCAL_IMAGE_BYTES = 64L * 1024 * 1024
        const val MAX_DECODE_PIXELS = 100_000_000L
        val supportedDecoderTypes = setOf("image/jpeg", "image/png", "image/gif", "image/webp",
            "image/heic", "image/heif", "image/avif", "image/bmp", "image/x-ms-bmp", "image/x-icon", "image/vnd.microsoft.icon")
    }
}
