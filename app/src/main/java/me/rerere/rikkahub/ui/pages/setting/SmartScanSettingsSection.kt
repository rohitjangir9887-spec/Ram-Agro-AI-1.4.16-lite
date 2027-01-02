package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.rerere.rikkahub.service.scanner.SmartScanJob
import me.rerere.rikkahub.service.scanner.SmartScanJobs
import me.rerere.rikkahub.service.scanner.SmartScanPhase
import me.rerere.rikkahub.utils.currentAppLocale
import kotlin.uuid.Uuid

/** Real local scan history and scoped cache deletion, not an unsupported cloud/AI settings toggle. */
@Composable
internal fun SmartScanSettingsSection() {
    val context = LocalContext.current.applicationContext
    val en = currentAppLocale().language != "hi"
    fun t(english: String, hindi: String) = if (en) english else hindi
    val store = remember(context) { SmartScanJobs.get(context) }
    val flow = remember(store) { store.history().map<List<SmartScanJob>, List<SmartScanJob>?> { it }.catch { emit(null) } }
    val records by flow.collectAsState(initial = emptyList())
    var open by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<SmartScanJob?>(null) }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(t("Smart Photo Scanner", "स्मार्ट फोटो स्कैनर"), style = MaterialTheme.typography.titleMedium)
        Text(t("On-device analysis is the default. OCR reads Hindi and English scripts; the app language controls the result summary. Online analysis requires reviewing each photo separately. No automatic cloud switch.",
            "फ़ोन पर विश्लेषण डिफ़ॉल्ट है। OCR हिंदी और अंग्रेज़ी लिपि पढ़ता है; ऐप की भाषा से सारांश बदलता है। ऑनलाइन विश्लेषण के लिए हर फोटो की अलग समीक्षा ज़रूरी है। अपने आप क्लाउड चालू नहीं होता।"), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("smart_scan_history_settings")) {
            Text(t("Manage local scan history", "स्थानीय स्कैन इतिहास प्रबंधित करें"))
        }
    }
    if (open) AlertDialog(onDismissRequest = { if (!busy) open = false }, title = { Text(t("Local scan history", "स्थानीय स्कैन इतिहास")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Delete removes the local analysis result and revokes its online permission. Original chat photos and already saved chat messages remain. Delete those from their own chat if wanted.",
                "हटाने पर स्थानीय विश्लेषण मिटता है और उसकी ऑनलाइन अनुमति रद्द होती है। मूल चैट फोटो और पहले सेव संदेश बने रहते हैं। उन्हें अलग से उनकी चैट से हटा सकते हैं।"), style = MaterialTheme.typography.bodySmall)
            when {
                records == null -> Text(t("Scan history unavailable. Try again later.", "स्कैन इतिहास उपलब्ध नहीं। बाद में प्रयास करें।"))
                records.isNullOrEmpty() -> Text(t("No local scans", "कोई स्थानीय स्कैन नहीं"))
                else -> LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(records.orEmpty(), key = { it.id }) { job ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val status = when (job.phase) {
                                SmartScanPhase.WAITING_RECEIPT -> t("Waiting for photo", "फोटो की प्रतीक्षा")
                                SmartScanPhase.QUEUED -> t("Queued", "कतार में")
                                SmartScanPhase.RUNNING -> t("Analyzing locally", "स्थानीय विश्लेषण")
                                SmartScanPhase.COMPLETED -> t("Local result saved", "स्थानीय परिणाम सेव")
                                SmartScanPhase.FAILED -> t("Analysis unavailable", "विश्लेषण उपलब्ध नहीं")
                                SmartScanPhase.CANCELLED -> t("Cancelled", "रद्द")
                                SmartScanPhase.DELETED -> t("Removed", "हटाया")
                            }
                            val date = job.createdAtMs.takeIf { it > 0 }?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")) }.orEmpty()
                            Column(Modifier.weight(1f)) { Text(status); if (date.isNotBlank()) Text(date, style = MaterialTheme.typography.bodySmall) }
                            TextButton(enabled = !busy, onClick = { target = job }) { Text(t("Delete result", "परिणाम हटाएँ")) }
                        }
                    }
                }
            }
            if (error) Text(t("Could not update local scan history. Retry.", "स्थानीय स्कैन इतिहास अपडेट नहीं हुआ। पुनः प्रयास करें।"), color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text(t("Done", "ठीक")) } })
    target?.let { job -> AlertDialog(onDismissRequest = { if (!busy) target = null }, title = { Text(t("Delete this local result?", "यह स्थानीय परिणाम हटाएँ?")) }, text = {
        Text(t("This stops only this scan and clears its cached OCR and labels. It does not delete the saved chat photo.", "केवल यह स्कैन रुकेगा और उसका सहेजा OCR व लेबल मिटेंगे। चैट की सेव फोटो नहीं मिटेगी।"))
    }, dismissButton = { TextButton(enabled = !busy, onClick = { target = null }) { Text(t("Cancel", "रद्द")) } }, confirmButton = {
        TextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { store.delete(Uuid.parse(job.id)); target = null; error = false }
                catch (c: CancellationException) { throw c }
                catch (_: Exception) { error = true; target = null }
                finally { busy = false }
            }
        }) { Text(t("Delete", "हटाएँ")) }
    }) }
}
