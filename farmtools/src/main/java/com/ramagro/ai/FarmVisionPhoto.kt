package com.ramagro.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import kotlin.math.roundToInt

/** Bounded local pixel decode, used both to validate a preview and to prepare the provider copy. */
private fun decodeFarmPhotoBitmap(context: Context, raw: String, maxEdge: Int): Bitmap {
    val local = resolveLocalFarmPhoto(context, raw) ?: error("Local selected photo unavailable")
    val source = when (local) {
        is Uri -> ImageDecoder.createSource(context.contentResolver, local)
        is File -> ImageDecoder.createSource(local)
        else -> error("Unsupported local image")
    }
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val w = info.size.width; val h = info.size.height
        require(w in 1..32768 && h in 1..32768 && w.toLong() * h <= 100_000_000L) { "Image dimensions unsupported" }
        val scale = minOf(1.0, maxEdge.toDouble() / maxOf(w, h))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        decoder.setOnPartialImageListener { false }
    }
}

/** A failed local or corrupt source must not leave the scanner waiting for an image-loader callback. */
internal fun isReadableFarmPhoto(context: Context, raw: String): Boolean = try {
    decodeFarmPhotoBitmap(context, raw, 320).recycle()
    true
} catch (_: Exception) {
    false
}

/** A new bounded JPEG contains only decoded pixels; no original EXIF, GPS or file is forwarded. */
internal fun prepareFarmVisionPhoto(context: Context, raw: String): File {
    val bitmap = decodeFarmPhotoBitmap(context, raw, 1600)
    val dir = File(context.cacheDir, FarmVisionContract.STAGING_DIR).apply { mkdirs() }.canonicalFile
    val output = File.createTempFile("review-", ".jpg", dir)
    try {
        output.outputStream().use { stream -> require(bitmap.compress(Bitmap.CompressFormat.JPEG, 87, stream)) }
        require(output.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
        return output
    } catch (failure: Throwable) {
        output.delete(); throw failure
    } finally { bitmap.recycle() }
}
