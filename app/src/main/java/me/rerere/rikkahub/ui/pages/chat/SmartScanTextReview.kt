package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.service.scanner.SmartScanJob
import me.rerere.rikkahub.service.scanner.SmartScanJobs
import me.rerere.rikkahub.service.scanner.SmartScanOverviewPhase
import me.rerere.rikkahub.service.scanner.SmartScanTextPolicy
import me.rerere.rikkahub.ui.activity.resolveConfirmedFarmPhotoAssistant
import me.rerere.rikkahub.ui.context.LocalNavController
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/** Review a separate ephemeral text-only request; the real answer returns to this scan card. */
@Composable internal fun SmartScanTextReview(scan: SmartScanJob, candidate: String?, consume: () -> Unit) {
    val context = LocalContext.current
    val nav = LocalNavController.current
    val settingsStore: SettingsStore = koinInject()
    val service: ChatService = koinInject()
    val jobs = remember(context) { SmartScanJobs.get(context) }
    val scope = rememberCoroutineScope()
    val en = scan.language != "hi"
    fun t(hi: String, english: String) = if (en) english else hi
    var open by remember(scan.id, scan.revision) { mutableStateOf(false) }
    var includeOcr by remember(scan.id, scan.revision) { mutableStateOf(false) }
    var includePrior by remember(scan.id, scan.revision) { mutableStateOf(false) }
    var replacing by remember(scan.id, scan.revision) { mutableStateOf(false) }
    var question by remember(scan.id, scan.revision) { mutableStateOf(t("इन स्थानीय संकेतों को समझाएँ।", "Explain these local findings.")) }
    var busy by remember(scan.id, scan.revision) { mutableStateOf(false) }
    var error by remember(scan.id, scan.revision) { mutableStateOf(false) }
    val priorAnswer = scan.overviewText.takeIf { scan.overviewPhase == SmartScanOverviewPhase.COMPLETED && it.isNotBlank() }
        ?: scan.overviewPreviousText
    val preview = remember(scan, includeOcr, includePrior, question) {
        SmartScanTextPolicy.build(scan, includeOcr, question, priorAnswer.takeIf { includePrior })
    }
    fun openReview(replace: Boolean) {
        includeOcr = false
        includePrior = false
        replacing = replace
        question = if (replace || priorAnswer.isNotBlank()) "" else
            t("इन स्थानीय संकेतों को समझाएँ।", "Explain these local findings.")
        error = false
        open = true
    }
    LaunchedEffect(candidate, scan.overviewPhase, busy) {
        if (candidate != null && scan.overviewPhase != SmartScanOverviewPhase.RUNNING && !busy) {
            if (me.rerere.rikkahub.data.ai.FarmPublicReference.endpoint(candidate) != null) {
                openReview(priorAnswer.isNotBlank())
                question = t("संभावित नाम $candidate है। इसकी पहचान कैसे जाँचूँ?", "How can I check if this could be $candidate?")
            }
            consume()
        }
    }
    if (scan.overviewPreviousText.isNotBlank()) {
        Text(t("पिछला AI उत्तर", "Previous AI answer"), style = MaterialTheme.typography.titleSmall)
        Text(scan.overviewPreviousText, modifier = Modifier.testTag("smart_scan_previous_overview"))
    }

    when (scan.overviewPhase) {
        SmartScanOverviewPhase.RUNNING -> {
            Text(t("AI उत्तर तैयार कर रहा है", "Preparing AI overview"), style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = {
                val id = Uuid.parse(scan.id)
                service.stopSmartScanTextOverview(id)
                scope.launch { jobs.cancelTextOverview(id, scan.revision, scan.overviewToken) }
            }) { Text(t("रोकें", "Stop")) }
        }
        SmartScanOverviewPhase.COMPLETED -> {
            Text(t("AI का सारांश", "AI overview"), style = MaterialTheme.typography.titleMedium)
            Text(scan.overviewText, modifier = Modifier.testTag("smart_scan_text_overview"))
            if (scan.overviewText.isNotBlank()) {
                com.ramagro.ai.ui.screens.FarmScanReadAloud(scan.overviewText, en)
            }
            OutlinedButton(onClick = { openReview(true) },
                modifier = Modifier.fillMaxWidth().testTag("smart_scan_text_followup")) {
                Text(t("अगला सवाल पूछें (बिना फ़ोटो)", "Ask a follow-up (no image)"))
            }
        }
        else -> {
            if (scan.overviewPhase == SmartScanOverviewPhase.FAILED) {
                Text(t("AI सारांश पूरा नहीं हुआ। स्थानीय परिणाम उपलब्ध हैं।", "AI overview did not complete. Local findings are still available."))
            }
            OutlinedButton(onClick = { openReview(false) },
                modifier = Modifier.fillMaxWidth().testTag("smart_scan_explain_text")) {
                Text(t("सिर्फ़ टेक्स्ट AI से समझें", "Explain with text AI (no image)"))
            }
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text(t("भेजे जाने वाले टेक्स्ट की समीक्षा", "Review text-only evidence")) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("फ़ोटो, स्थान या निजी रिकॉर्ड नहीं भेजे जाएँगे। चुना हुआ टेक्स्ट NVIDIA को भेजा जाएगा और उत्तर इसी स्कैन में दिखेगा।",
                    "No image, device location or private records are attached. Reviewed text is sent to NVIDIA; its answer appears in this scan."))
                if (replacing) Text(t("नया उत्तर इस स्कैन में आएगा। सबसे नया और एक पिछला उत्तर रखा जाता है।",
                    "The new answer stays in this scan. Only the latest and one previous answer are retained."))
                OutlinedTextField(question, { question = it.take(120) }, enabled = !busy, label = { Text(t("आपका प्रश्न", "Your question")) })
                val dictate = com.ramagro.ai.ui.screens.rememberFarmDictation(en) { text ->
                    if (open && !busy) question = text.take(120)
                }
                TextButton(enabled = !busy, onClick = dictate, modifier = Modifier.testTag("smart_scan_dictate_question")) {
                    Text(t("बोलकर प्रश्न लिखें", "Dictate question"))
                }
                Text(t("फ़ोन की स्पीच सेवा ऑफ़लाइन पसंद करती है, लेकिन नेटवर्क इस्तेमाल कर सकती है। बोला गया पाठ भेजने से पहले दिखेगा।",
                    "Your phone's speech service prefers offline recognition but may use a network. Transcribed text is reviewed before any send."),
                    style = MaterialTheme.typography.bodySmall)
                if (priorAnswer.isNotBlank()) Row {
                    Checkbox(checked = includePrior, onCheckedChange = { includePrior = it }, enabled = !busy,
                        modifier = Modifier.testTag("smart_scan_text_include_prior"))
                    Text(t("पिछले AI उत्तर का छोटा अंश शामिल करें (पहले समीक्षा करें)", "Include a short excerpt of the prior AI answer (review first)"))
                }
                if (scan.ocrText.isNotBlank()) Row {
                    Checkbox(checked = includeOcr, onCheckedChange = { includeOcr = it }, enabled = !busy,
                        modifier = Modifier.testTag("smart_scan_text_include_ocr"))
                    Text(t("OCR अंश शामिल करें (नीचे पढ़कर निजी जानकारी जाँचें)", "Include OCR excerpt (check the preview for private information)"))
                }
                Text(t("पूरा भेजा जाने वाला टेक्स्ट", "Exact text to be sent"), style = MaterialTheme.typography.titleSmall)
                Text(preview ?: t("टेक्स्ट बहुत बड़ा है। छोटा प्रश्न लिखें या वैकल्पिक अंश हटाएँ।", "Text is too long. Shorten the question or omit optional excerpts."),
                    modifier = Modifier.testTag("smart_scan_text_preview"))
                if (error) Text(t("सेटअप उपलब्ध नहीं या परिणाम बदल गया। कुछ नहीं भेजा गया।", "Setup unavailable or result changed. Nothing was sent."), color = MaterialTheme.colorScheme.error)
                TextButton(enabled = !busy, onClick = { open = false; nav.navigate(Screen.SettingProvider) }) { Text(t("AI सेटिंग", "AI settings")) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && preview != null && question.isNotBlank(), onClick = {
                busy = true; error = false
                scope.launch {
                    try {
                        val id = Uuid.parse(scan.id)
                        val actual = jobs.checkedLocalResult(id, scan.revision)
                            ?: kotlin.error("Scan receipt changed")
                        check(actual.overviewPhase == scan.overviewPhase && actual.overviewText == scan.overviewText &&
                            actual.overviewPreviousText == scan.overviewPreviousText)
                        val actualPrior = actual.overviewText.takeIf {
                            actual.overviewPhase == SmartScanOverviewPhase.COMPLETED && it.isNotBlank()
                        } ?: actual.overviewPreviousText
                        val reviewed = SmartScanTextPolicy.build(actual, includeOcr, question, actualPrior.takeIf { includePrior })
                        check(reviewed != null && reviewed == preview)
                        val target = resolveConfirmedFarmPhotoAssistant(settingsStore.settingsFlow.first { !it.init })
                            ?: kotlin.error("NVIDIA Automatic setup missing")
                        // The user already confirmed this exact preview. Finish the durable claim/start
                        // together even if the card leaves composition; never leave an orphan RUNNING row.
                        withContext(NonCancellable) {
                            val token = jobs.beginTextOverview(id, scan.revision, replaceCompleted = replacing) ?: kotlin.error("Overview already claimed")
                            if (!service.startSmartScanTextOverview(id, scan.revision, token, reviewed, target.id)) {
                                jobs.cancelTextOverview(id, scan.revision, token)
                                kotlin.error("Could not start text-only analysis")
                            }
                        }
                        open = false
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { error = true }
                    finally { busy = false }
                }
            }, modifier = Modifier.testTag("smart_scan_text_confirm")) { Text(t("टेक्स्ट भेजें", "Send reviewed text")) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { open = false }) { Text(t("रद्द करें", "Cancel")) } }
    )
}
