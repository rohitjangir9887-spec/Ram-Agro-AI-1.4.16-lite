package com.ramagro.ai
import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** IO only; caller has explicitly chosen to save a report. */
internal fun persistOwnedReportPhoto(context: Context, raw: String): String {
    if (raw.isBlank()) return ""
    val encoded = prepareFarmVisionPhoto(context, raw)
    var target: File? = null
    try {
        val dir = File(context.filesDir, "farm-scans").apply { require(isDirectory || mkdirs()) }
        val file = File.createTempFile("report-", ".jpg", dir); target = file
        encoded.inputStream().use { input -> FileOutputStream(file).use { output -> input.copyTo(output); output.fd.sync() } }
        require(file.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
        return Uri.fromFile(file).toString()
    } catch (failure: Throwable) { target?.delete(); throw failure }
    finally { encoded.delete() }
}

/** Only newly generated report-owned files; never delete user originals or legacy files. */
internal fun deleteOwnedReportPhoto(context: Context, raw: String): Boolean = runCatching {
    val uri = Uri.parse(raw)
    if (uri.scheme != "file" || !uri.authority.isNullOrEmpty()) return@runCatching false
    val file = File(uri.path ?: return@runCatching false).canonicalFile
    val parent = File(context.filesDir, "farm-scans").canonicalFile
    if (file.parentFile != parent || !file.name.startsWith("report-") || file.extension != "jpg") return@runCatching false
    !file.exists() || file.delete()
}.getOrDefault(false)

/** Keep a successfully referenced copy; clean up a newly created unreferenced copy even on cancellation. */
internal suspend fun <T> withOwnedReportPhoto(context: Context, raw: String,
    isReferenced: suspend (String) -> Boolean,
    save: suspend (String) -> T): T {
    var retained = ""
    return try {
        withContext(Dispatchers.IO) { retained = persistOwnedReportPhoto(context, raw) }
        save(retained)
    } catch (failure: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) {
            if (retained.isNotBlank() && runCatching { !isReferenced(retained) }.getOrDefault(false))
                deleteOwnedReportPhoto(context, retained)
        }
        throw failure
    }
}
