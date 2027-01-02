package me.rerere.rikkahub.ui.pages.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.ramagro.ai.FarmEntry
import com.ramagro.ai.FarmHostSetup
import com.ramagro.ai.FarmToolsActivity
import com.ramagro.ai.FarmVisionContract
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.service.scanner.SmartScanJob
import me.rerere.rikkahub.service.scanner.SmartScanJobs
import kotlin.uuid.Uuid

/** Opens the existing explicit native report review; neither AI output nor an unverified diagnosis is saved. */
@Composable internal fun SmartScanSaveReportAction(scan: SmartScanJob) {
    val context = LocalContext.current
    val jobs = remember(context) { SmartScanJobs.get(context) }
    val scope = rememberCoroutineScope()
    var busy by remember(scan.id) { mutableStateOf(false) }
    var failed by remember(scan.id) { mutableStateOf(false) }
    val en = scan.language != "hi"
    fun t(hi: String, english: String) = if (en) english else hi
    OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("smart_scan_save_report"), onClick = {
        busy = true; failed = false
        scope.launch {
            var staged: File? = null
            try {
                val id = Uuid.parse(scan.id)
                val raw = jobs.checkedReportPhoto(id, scan.revision) ?: error("Receipt unavailable")
                val copy = withContext(Dispatchers.IO) {
                    val uri = Uri.parse(raw)
                    require(uri.scheme == "file" && uri.authority.isNullOrEmpty())
                    val source = File(requireNotNull(uri.path)).canonicalFile
                    require(source.parentFile == File(context.filesDir, "upload").canonicalFile &&
                        source.isFile && source.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
                    val dir = File(context.cacheDir, "farm-scan-staging").apply { mkdirs() }
                    // Remove only our abandoned old temporary copies, never any source or other review.
                    dir.listFiles()?.filter { it.name.startsWith("scan-report-review-") &&
                        System.currentTimeMillis() - it.lastModified() > 24L * 60 * 60 * 1000 }?.forEach { it.delete() }
                    val result = File.createTempFile("scan-report-review-", ".jpg", dir)
                    staged = result // Outer finally can clean even if cancellation drops the IO result.
                    try {
                        source.inputStream().use { input -> result.outputStream().use { input.copyTo(it) } }
                        require(result.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
                        result
                    } catch (failure: Throwable) { result.delete(); throw failure }
                }
                staged = copy
                check(jobs.checkedReportPhoto(id, scan.revision) == raw)
                context.startActivity(Intent(context, FarmToolsActivity::class.java)
                    .putExtra(FarmEntry.EXTRA, FarmEntry.CropObservation.name)
                    .putExtra(FarmHostSetup.EMBEDDED_EXTRA, true)
                    .putExtra(FarmEntry.EXTRA_REPORT_REVIEW_URI, Uri.fromFile(copy).toString()))
                staged = null // Native review now owns this temporary copy.
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { staged?.delete(); busy = false }
        }
    }) { Text(t("स्थानीय रिपोर्ट की समीक्षा और सेव", "Review and save local report")) }
    if (failed) Text(t("सहेजी हुई फ़ोटो नहीं खुली।", "Could not open the saved photo for review."))
}
