package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramagro.ai.FarmVisionContract
import kotlinx.coroutines.launch
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.service.scanner.SmartScanJobs
import me.rerere.rikkahub.service.scanner.SmartScanPhase
import me.rerere.rikkahub.ui.activity.resolveConfirmedFarmPhotoAssistant
import org.koin.compose.koinInject

/** Local result is scoped to this exact receipt; it is not a provider message or fake AI answer. */
@Composable
internal fun SmartScanChatCard(conversation: Conversation, settings: Settings, loading: Boolean) {
    val context = LocalContext.current
    val navController = LocalNavController.current
    val id = conversation.id
    val jobs = remember(context) { SmartScanJobs.get(context) }
    val chatService: ChatService = koinInject()
    val observation by remember(id, jobs) { jobs.observeUi(id) }.collectAsStateWithLifecycle(initialValue = SmartScanJobs.UiObservation())
    val scope = rememberCoroutineScope()
    LaunchedEffect(id) { try { jobs.reconcile(id) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { /* UI observation handles local storage failure. */ } }
    if (observation.unavailable) {
        val marked = conversation.currentMessages.flatMap { it.parts }.filterIsInstance<UIMessagePart.Image>()
            .any { me.rerere.rikkahub.data.ai.FarmVisionOrigin.localScanOwners(context,it.url).isNotEmpty() }
        if (marked) Text(if (java.util.Locale.getDefault().language=="hi") "स्थानीय स्कैन डेटा उपलब्ध नहीं। फ़ोटो ऑनलाइन नहीं भेजी जाएगी।" else "Local scan data unavailable. The photo will not be sent online.")
        return
    }
    val scan = observation.job ?: return
    if (scan.phase.name == "DELETED") return
    val user = conversation.currentMessages.firstOrNull()?.takeIf { it.id == id } ?: return
    val photo = user.parts.filterIsInstance<UIMessagePart.Image>().singleOrNull() ?: return
    if (id.toString() !in me.rerere.rikkahub.data.ai.FarmVisionOrigin.localScanOwners(context, photo.url)) return
    val request = user.parts.filterIsInstance<UIMessagePart.Text>().singleOrNull()?.text
        ?.takeIf(FarmVisionContract::isShortRequest) ?: return
    val en = request.startsWith("Analyze") || request.startsWith("Read")
    fun t(hi: String, english: String) = if (en) english else hi
    var confirm by remember(id) { mutableStateOf(false) }
    var busy by remember(id) { mutableStateOf(false) }
    var failed by remember(id) { mutableStateOf(false) }
    val target = resolveConfirmedFarmPhotoAssistant(settings)
    val canStart = conversation.currentMessages.size == 1 && !loading && target?.id == conversation.assistantId
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("smart_scan_result"),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Eco, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(t("राम एग्रो AI · फ़ोटो जाँच", "Ram Agro AI · Photo analysis"), style = MaterialTheme.typography.titleMedium)
                    Text(t("इस फ़ोन पर", "On this device"), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            when (scan.phase) {
                SmartScanPhase.WAITING_RECEIPT, SmartScanPhase.QUEUED, SmartScanPhase.RUNNING -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(when (scan.phase) {
                        SmartScanPhase.WAITING_RECEIPT -> t("फ़ोटो सत्यापित हो रही है", "Verifying the saved photo")
                        SmartScanPhase.QUEUED -> t("स्थानीय जाँच की प्रतीक्षा", "Waiting for local analysis")
                        else -> t("फ़ोटो की स्थानीय जाँच चल रही है", "Processing the photo on this device")
                    }, modifier = Modifier.testTag("smart_scan_progress_phase"))
                    TextButton(onClick = { scope.launch { jobs.cancel(id) } }) { Text(t("रोकें", "Stop")) }
                }
                SmartScanPhase.COMPLETED -> {
                    Text(t("स्थानीय जाँच पूरी", "Local analysis complete"), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                    if (scan.ocrStatus.equals("Partial", true) || scan.labelsStatus.equals("Partial", true) ||
                        scan.ocrStatus.equals("Failed", true) || scan.labelsStatus.equals("Failed", true)) {
                        Text(t("आंशिक परिणाम: कुछ जानकारी नहीं पढ़ी जा सकी।", "Partial result: some information could not be read."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(t("दिखाई देने वाला पाठ", "Visible text (OCR)"), style = MaterialTheme.typography.titleSmall)
                    if (scan.ocrText.isBlank()) Text(t("कोई स्पष्ट पाठ नहीं मिला।", "No readable text found."))
                    else Text(scan.ocrText, modifier = Modifier.testTag("smart_scan_ocr_plain"))
                    HorizontalDivider()
                    Text(t("सामान्य दृश्य संकेत", "General visual cues"), style = MaterialTheme.typography.titleSmall)
                    if (scan.labels.isEmpty()) Text(t("विश्वसनीय सामान्य संकेत नहीं मिले।", "No reliable general visual cues found."))
                    else scan.labels.forEach { label ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label.name, Modifier.weight(1f))
                            Text("${(label.score * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(t("स्कोर केवल सामान्य दृश्य मॉडल का है; फ़सल, रोग या उपचार की पुष्टि नहीं।",
                        "Scores belong to the general visual model; they do not confirm crop identity, disease or treatment."),
                        style = MaterialTheme.typography.bodySmall)
                    com.ramagro.ai.ui.screens.FarmScanReadAloud(scan.summary, en)
                    var candidate by remember(scan.id, scan.revision) { mutableStateOf<String?>(null) }
                    PlantNetScanCard(scan) { candidate = it }
                    SmartScanTextReview(scan, candidate) { candidate = null }
                    key(scan.id, scan.revision) {
                        me.rerere.rikkahub.ui.components.chat.PublicTaxonReferencePicker(!en)
                    }
                    SmartScanSaveReportAction(scan)
                }
                SmartScanPhase.FAILED, SmartScanPhase.CANCELLED -> {
                    Text(t("स्थानीय जाँच पूरी नहीं हुई।", "Local analysis did not complete."))
                    TextButton(onClick = { scope.launch { jobs.retry(id) } }) { Text(t("फिर कोशिश करें", "Retry local analysis")) }
                }
                else -> Unit
            }
            Text(t("रोग की पुष्टि विशेषज्ञ से करें। ऑनलाइन जाँच के लिए अलग अनुमति ज़रूरी है।",
                "Local results are not a confirmed diagnosis. Online analysis requires separate permission."))
            if (!canStart && !scan.onlineAuthorized && conversation.currentMessages.size == 1 && !loading) {
                Text(t("ऑनलाइन जाँच के लिए इस चैट में NVIDIA Automatic सेटअप चाहिए।", "Online analysis requires NVIDIA Automatic for this chat."))
                TextButton(onClick = { navController.navigate(Screen.SettingProvider) }) {
                    Text(t("AI सेटिंग खोलें", "Open AI settings"))
                }
            }
            if (scan.onlineAuthorized) {
                TextButton(enabled = !busy, onClick = {
                    scope.launch { jobs.revokeOnline(id); chatService.stopGeneration(id) }
                }) { Text(t("ऑनलाइन अनुमति वापस लें", "Revoke online permission")) }
            }
            if (canStart && !busy) TextButton(onClick = { confirm = true }) { Text(t("ऑनलाइन AI जाँच (अनुमति)", "Online AI analysis (review)")) }
            if (failed) Text(t("ऑनलाइन जाँच शुरू नहीं हुई।", "Online analysis could not start."))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(t("इस फ़ोटो को NVIDIA भेजें?", "Send this photo to NVIDIA?")) },
        text = { Text(t("केवल इस चैट की समीक्षा की गई फ़ोटो (GPS/EXIF हटाकर) भेजी जाएगी। अनुमति वापस ले सकते हैं।",
            "Only the reviewed image in this chat, stripped of GPS/EXIF, will be sent. This permits photo context in this chat until revoked.")) },
        confirmButton = { TextButton(enabled = canStart && !busy, onClick = {
            confirm = false; busy = true
            scope.launch {
                try {
                    if (jobs.authorizeOnline(id)) chatService.generateAcceptedFarmPhoto(id, request)
                    else failed = true
                } finally { busy = false }
            }
        }) { Text(t("अनुमति और भेजें", "Allow and send")) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(t("स्थानीय ही रखें", "Keep local")) } },
    )
}
