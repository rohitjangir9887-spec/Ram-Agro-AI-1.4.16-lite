package com.ramagro.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class FarmLocalVisionBusyException : IllegalStateException("Local vision busy")

/** Local, explicitly reviewed photo only; never a remote URL. */
object FarmLocalVision {
    private val busy = AtomicBoolean(false)
    private val direct = Executor { it.run() }
    private const val STAGE_MS = 15000L
    /** Host must additionally attest ownership/reference to the exact current scan receipt; no arbitrary paths. */
    private fun ownedPhoto(context: Context, raw: String): File {
        val uri = Uri.parse(raw)
        require(uri.scheme == "file" && uri.authority.isNullOrEmpty())
        val file = File(requireNotNull(uri.path)).canonicalFile
        require(file.parentFile == File(context.filesDir, "upload").canonicalFile && FarmLocalVisionFormat.isManagedPhotoName(file.name))
        require(file.isFile && file.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
        return file
    }
    private fun decode(context: Context, raw: String): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ownedPhoto(context, raw))) { d, info, _ ->
        val (width, height) = FarmLocalVisionFormat.targetSize(info.size.width, info.size.height)
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        d.setTargetSize(width, height)
        d.setOnPartialImageListener { false }
    }
    private suspend fun <T> Task<T>.awaitResult(): T? = withTimeoutOrNull(STAGE_MS) {
        suspendCancellableCoroutine { cont ->
            addOnCompleteListener(direct) { task ->
                if (!cont.isActive) return@addOnCompleteListener
                when {
                    task.isSuccessful -> cont.resume(task.result)
                    task.isCanceled -> cont.resumeWithException(IllegalStateException("Local vision task cancelled"))
                    else -> cont.resumeWithException(task.exception ?: IllegalStateException("Local vision unavailable"))
                }
            }
        }
    }
    private suspend fun <T> safe(block: suspend () -> T?): T? = try { block() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        catch (_: LinkageError) { null }
        catch (_: OutOfMemoryError) { null }

    suspend fun analyze(context: Context, raw: String, language: String,
        mode: FarmLocalVisionMode = FarmLocalVisionMode.VisualOnly): FarmLocalVisionResult = withContext(Dispatchers.IO) {
        if (!busy.compareAndSet(false, true)) throw FarmLocalVisionBusyException()
        var bitmap: Bitmap? = null
        var pending: Task<*>? = null
        try {
            val readText = mode == FarmLocalVisionMode.OcrOnly
            val labelImage = mode == FarmLocalVisionMode.VisualOnly
            val decoded = safe { decode(context.applicationContext, raw) } ?: return@withContext FarmLocalVisionFormat.result(null, null, language, readText, labelImage)
            bitmap = decoded
            currentCoroutineContext().ensureActive()
            // ImageDecoder applies EXIF orientation. InputImage receives only decoded pixels, not EXIF/GPS or original file bytes.
            val input = InputImage.fromBitmap(decoded, 0)
            // The recognizer is never created or invoked for an ordinary visual scan.
            val ocr = if (!readText) null else safe {
                val client = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                val task = try { client.process(input) } catch (t: Throwable) { client.close(); throw t }
                pending = task
                task.addOnCompleteListener(direct) { runCatching { client.close() } }
                task.awaitResult()?.text
            }
            currentCoroutineContext().ensureActive()
            val labels = if (!labelImage || pending?.isComplete == false) null else safe {
                val client = ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.60f).build())
                val task = try { client.process(input) } catch (t: Throwable) { client.close(); throw t }
                pending = task
                task.addOnCompleteListener(direct) { runCatching { client.close() } }
                task.awaitResult()?.map { FarmLocalVisionLabel(it.text, it.confidence) }
            }
            currentCoroutineContext().ensureActive()
            FarmLocalVisionFormat.result(ocr, labels, language, readText, labelImage)
        } finally {
            val held = bitmap
            val task = pending
            if (task != null && !task.isComplete) {
                // SDK Tasks do not guarantee native cancellation. Keep pixels until completion, then release.
                task.addOnCompleteListener(direct) { try { held?.recycle() } finally { busy.set(false) } }
            } else {
                try { held?.recycle() } finally { busy.set(false) }
            }
        }
    }
}
