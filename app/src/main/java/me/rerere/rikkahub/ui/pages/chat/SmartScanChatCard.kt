package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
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
    var ocrRequestBusy by remember(id, scan.revision) { mutableStateOf(false) }
    var ocrRequestFailed by remember(id, scan.revision) { mutableStateOf(false) }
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
            if (canStart && !busy) {
                Button(
                    onClick = { confirm = true },
                    enabled = scan.phase != SmartScanPhase.WAITING_RECEIPT,
                    modifier = Modifier.fillMaxWidth().testTag("smart_scan_photo_ai_review"),
                ) { Text(if (FarmVisionContract.wantsOcr(request)) t("AI से पाठ पढ़ें", "Read text with AI") else t("फ़ोटो का AI विश्लेषण", "Analyze photo with AI")) }
                Text(t("आपकी अलग अनुमति के बाद ही फ़ोटो NVIDIA को जाएगी।",
                    "The photo goes to NVIDIA only after your separate confirmation."),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (failed) Text(t("ऑनलाइन जाँच शुरू नहीं हुई।", "Online analysis could not start."))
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
                    // Keep the AI actions and genuine references accessible before potentially long OCR.
                    Text(t("AI सारांश · टेक्स्ट से", "AI Overview · text only"), style = MaterialTheme.typography.titleMedium)
                    SmartScanTextReview(scan)
                    HorizontalDivider()
                    key(scan.id, scan.revision) {
                        me.rerere.rikkahub.ui.components.chat.PublicTaxonReferencePicker(!en)
                    }
                    SmartScanSaveReportAction(scan)
                    HorizontalDivider()
                    Text(t("स्थानीय दृश्य संकेत", "Local visual clues"), style = MaterialTheme.typography.titleSmall)
                    if (scan.labelsStatus == "NotRequested") Text(t("केवल पाठ पढ़ने का अनुरोध था।", "Only text reading was requested."))
                    else if (scan.labels.isEmpty()) Text(t("विश्वसनीय सामान्य संकेत नहीं मिले।", "No reliable general visual cues found."))
                    var showAllLabels by remember(scan.id, scan.revision) { mutableStateOf(false) }
                    val visibleLabels = if (showAllLabels) scan.labels else scan.labels.take(3)
                    visibleLabels.forEach { label ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label.name, Modifier.weight(1f), maxLines = 2)
                            Text("${(label.score * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (scan.labels.size > 3) TextButton(onClick = { showAllLabels = !showAllLabels }) {
                        Text(if (showAllLabels) t("कम संकेत देखें", "Show fewer cues") else t("सभी संकेत देखें", "View all cues"))
                    }
                    Text(t("ये सामान्य मॉडल के संकेत हैं। प्रजाति, बीमारी या उपचार की पुष्टि नहीं।",
                        "These are general model cues, not a confirmed species, disease or treatment."),
                        style = MaterialTheme.typography.bodySmall)
                    key(scan.id, scan.revision) {
                        if (scan.ocrText.isNotBlank() || scan.ocrStatus == "NoEvidence") {
                            SmartScanOcrEvidence(scan.ocrText, en)
                        }
                        SmartScanOcrAction(scan.ocrStatus, en, !ocrRequestBusy,
                            onRequest = {
                                ocrRequestBusy = true; ocrRequestFailed = false
                                scope.launch {
                                    try { ocrRequestFailed = !jobs.requestOcr(id, scan.revision) }
                                    catch (c: kotlinx.coroutines.CancellationException) { throw c }
                                    catch (_: Exception) { ocrRequestFailed = true }
                                    finally { ocrRequestBusy = false }
                                }
                            },
                            onCancel = {
                                scope.launch {
                                    try { jobs.cancelOcr(id, scan.revision, scan.ocrToken) }
                                    catch (c: kotlinx.coroutines.CancellationException) { throw c }
                                    catch (_: Exception) { ocrRequestFailed = true }
                                }
                            })
                        if (ocrRequestFailed) Text(t("स्थानीय OCR नहीं शुरू हुआ। फिर कोशिश करें।", "Local OCR could not start. Try again."))
                    }
                }
                SmartScanPhase.FAILED, SmartScanPhase.CANCELLED -> {
                    Text(t("स्थानीय जाँच पूरी नहीं हुई।", "Local analysis did not complete."))
                    TextButton(onClick = { scope.launch { jobs.retry(id) } }) { Text(t("फिर कोशिश करें", "Retry local analysis")) }
                }
                else -> Unit
            }
            Text(t("रोग की पुष्टि विशेषज्ञ से करें। ऑनलाइन जाँच के लिए अलग अनुमति ज़रूरी है।",
                "Local results are not a confirmed diagnosis. Online analysis requires separate permission."))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(t("इस फ़ोटो को NVIDIA भेजें?", "Send this photo to NVIDIA?")) },
        text = { Text(t("केवल इस चैट की समीक्षा की गई फ़ोटो (GPS/EXIF हटाकर) NVIDIA को जाएगी। पहचान योग्य व्यक्ति, निजी दस्तावेज़ या गोपनीय जानकारी वाली फ़ोटो न भेजें। खाते की सेवा-शर्तें, उपलब्धता और ट्रायल पात्रता अलग हो सकती हैं। अनुमति वापस ले सकते हैं।",
            "Only the reviewed image in this chat, stripped of GPS/EXIF, will be sent to NVIDIA. Do not send identifiable people, personal documents or confidential information. Account terms, availability and trial eligibility may vary. This permits photo context in this chat until revoked.")) },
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

/** OCR is supporting evidence, not a scan answer. Keep it collapsed and fully readable on demand. */
@Composable
internal fun SmartScanOcrEvidence(rawText: String, english: Boolean) {
    var expanded by remember(rawText) { mutableStateOf(false) }
    fun t(hi: String, en: String) = if (english) en else hi
    Text(t("फ़ोटो में लिखा पाठ (OCR)", "Photo text (OCR)"), style = MaterialTheme.typography.titleSmall)
    if (rawText.isBlank()) {
        Text(t("कोई स्पष्ट पाठ नहीं मिला।", "No readable text found."), style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(t("${rawText.length} अक्षर पढ़े गए। पाठ देखने के लिए नीचे दबाएँ।",
        "${rawText.length} characters read. Tap below to see the extracted text."),
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("smart_scan_ocr_count"))
    TextButton(onClick = { expanded = true }, modifier = Modifier.testTag("smart_scan_ocr_expand")) {
        Text(t("पूरा पढ़ा गया पाठ देखें", "View full extracted text"))
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text(t("फ़ोटो में पढ़ा गया पाठ", "Extracted photo text")) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("यह OCR है, AI का उत्तर नहीं।", "This is OCR, not an AI answer."), style = MaterialTheme.typography.bodySmall)
                SelectionContainer { Text(rawText, modifier = Modifier.testTag("smart_scan_ocr_plain")) }
                com.ramagro.ai.ui.screens.FarmScanReadAloud(rawText, english)
            }
        },
        confirmButton = {
            TextButton(onClick = { expanded = false }, modifier = Modifier.testTag("smart_scan_ocr_close")) {
                Text(t("बंद करें", "Close"))
            }
        },
    )
}

/** Separate action; displaying or reopening a normal scan never starts OCR. */
@Composable
internal fun SmartScanOcrAction(status: String, english: Boolean, enabled: Boolean,
    onRequest: () -> Unit, onCancel: () -> Unit) {
    fun t(hi: String, en: String) = if (english) en else hi
    when (status) {
        "Queued", "Running" -> {
            Text(t("आपके अनुरोध पर पाठ पढ़ा जा रहा है…", "Reading text on your request…"),
                style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = onCancel, modifier = Modifier.testTag("smart_scan_ocr_cancel")) { Text(t("रोकें", "Stop")) }
        }
        "", "NotRequested", "Failed", "NoEvidence" -> {
            if (status == "Failed") Text(t("OCR नहीं चला। दुबारा कोशिश करें।", "OCR did not complete. Try again."))
            else if (status != "NoEvidence") Text(t("सामान्य फ़ोटो जाँच में OCR नहीं चलता। पाठ पढ़ना अलग विकल्प है।",
                "Normal photo recognition does not run OCR. Reading text is a separate option."),
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onRequest, enabled = enabled,
                modifier = Modifier.fillMaxWidth().testTag("smart_scan_ocr_request")) {
                Text(if (status == "NoEvidence" || status == "Failed") t("OCR फिर चलाएँ", "Retry OCR")
                    else t("फ़ोटो का पाठ पढ़ें (OCR)", "Read photo text (OCR)"))
            }
        }
        else -> Unit
    }
}
