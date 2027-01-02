package me.rerere.rikkahub.ui.pages.setting

import android.app.Activity
import android.app.KeyguardManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.NvidiaAttemptHistory
import me.rerere.ai.provider.NvidiaAttemptOutcome
import me.rerere.ai.provider.NvidiaCapabilityRegistry
import me.rerere.ai.provider.NvidiaModelHealth
import me.rerere.ai.provider.NvidiaInferenceMode
import me.rerere.ai.provider.NvidiaFreeEndpoint
import me.rerere.rikkahub.data.datastore.liteAutomaticProvider
import org.koin.androidx.compose.koinViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import me.rerere.rikkahub.service.scanner.SmartScanAdminLimits
import me.rerere.rikkahub.service.scanner.SmartScanAdminPrefs
import me.rerere.rikkahub.utils.currentAppLocale

/** Local controls only, no server owner role. Credentials are entered exclusively in Android UI. */
@Composable
internal fun ScannerDeviceAdminSection() {
    val context = LocalContext.current
    val en = currentAppLocale().language != "hi"
    fun t(english: String, hindi: String) = if (en) english else hindi
    val guard = remember(context) { context.getSystemService(KeyguardManager::class.java) }
    var pending by remember { mutableStateOf(false) }
    var authenticatedUntil by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(SmartScanAdminPrefs.read(context)) }
    fun isUnlocked(): Boolean = authenticatedUntil > SystemClock.elapsedRealtime() && guard?.let { it.isDeviceSecure && !it.isDeviceLocked } == true
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val accepted = pending && result.resultCode == Activity.RESULT_OK && guard?.let { it.isDeviceSecure && !it.isDeviceLocked } == true
        pending = false
        authenticatedUntil = if (accepted) SystemClock.elapsedRealtime() + 120_000L else 0L
        if (accepted) { draft = SmartScanAdminPrefs.read(context); error = false; saved = false }
    }
    // Credential activity may stop the page while pending. Never retain a prior authenticated session.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { authenticatedUntil = 0L; saved = false }
    LaunchedEffect(authenticatedUntil) {
        if (authenticatedUntil > 0L) { delay((authenticatedUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)); authenticatedUntil = 0L }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Scanner · local device administration", "स्कैनर · स्थानीय फ़ोन प्रशासन"), style = MaterialTheme.typography.titleMedium)
            Text(t("Only this phone. Device credential confirmation does not grant access to any server dashboard, farmer records or provider credentials.",
                "केवल यह फ़ोन। स्क्रीन लॉक की पुष्टि से किसी सर्वर डैशबोर्ड, किसान रिकॉर्ड या सेवा की कुंजी तक पहुँच नहीं मिलती।"), style = MaterialTheme.typography.bodySmall)
            if (!isUnlocked()) {
                OutlinedButton(enabled = !pending, onClick = {
                    @Suppress("DEPRECATION") val intent = guard?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(t("Scanner administration", "स्कैनर प्रशासन"), t("Confirm this device", "इस फ़ोन की पुष्टि करें"))
                    if (intent == null) error = true else try { pending = true; unlock.launch(intent) }
                    catch (_: RuntimeException) { pending = false; error = true }
                }, modifier = Modifier.testTag("scanner_device_admin_unlock")) { Text(t("Confirm device lock", "स्क्रीन लॉक की पुष्टि करें")) }
            } else {
                Text(t("Local analysis time limit (new scans)", "स्थानीय विश्लेषण समय सीमा (नए स्कैन)"))
                SmartScanAdminLimits.timeouts.forEach { seconds -> Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(draft.timeoutSeconds == seconds, onClick = { draft = draft.copy(timeoutSeconds = seconds); saved = false })
                    Text(t("$seconds seconds", "$seconds सेकंड"))
                } }
                Text(t("Maximum reference photos (explicit public lookup)", "अधिकतम संदर्भ फोटो (स्पष्ट सार्वजनिक खोज)"))
                (3..6).forEach { count -> Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(draft.referenceLimit == count, onClick = { draft = draft.copy(referenceLimit = count); saved = false })
                    Text(t("$count photos", "$count फोटो"))
                } }
                Text(t("Completed cache retention", "पूर्ण स्कैन कैश रखने का समय"))
                SmartScanAdminLimits.retentions.forEach { days -> Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(draft.retentionDays == days, onClick = { draft = draft.copy(retentionDays = days); saved = false })
                    Text(if (days == 0) t("Keep until manually deleted", "खुद हटाने तक रखें") else t("$days days", "$days दिन"))
                } }
                Text(t("Retention is checked at app startup. It clears only old completed local result cache and revokes that photo's online permission. Saved chat photos and messages are not erased.",
                    "कैश अवधि ऐप शुरू होने पर जाँची जाती है। केवल पुराने पूर्ण स्थानीय परिणाम मिटते हैं और उस फोटो की ऑनलाइन अनुमति रद्द होती है। चैट फोटो या संदेश नहीं मिटते।"), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    if (!isUnlocked()) { authenticatedUntil = 0L; error = true } else {
                        saved = SmartScanAdminPrefs.save(context, draft); error = !saved
                    }
                }, modifier = Modifier.testTag("scanner_device_admin_save")) { Text(t("Save device limits", "फ़ोन की सीमा सेव करें")) }
                OutlinedButton(onClick = { authenticatedUntil = 0L; saved = false }) { Text(t("Lock controls", "नियंत्रण लॉक करें")) }
                if (saved) Text(t("Saved on this device", "इस फ़ोन पर सेव हुआ"))
                // Technical registry and recorded results appear only after this device's
                // existing screen-lock confirmation. No key, photo or prompt is shown.
                NvidiaOwnerDiagnosticsSection(en)
            }
            if (error) Text(t("Could not confirm device or save limits. Set a secure screen lock and retry.", "फ़ोन की पुष्टि या सीमा सेव नहीं हो सकी। सुरक्षित स्क्रीन लॉक सेट कर पुनः प्रयास करें।"), color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Read-only registry, measured history and tool availability. Registry metadata does not
 * attest to the current account. No new requests, credentials or claims of a working index. */
@Composable
private fun NvidiaOwnerDiagnosticsSection(en: Boolean) {
    fun t(english: String, hindi: String) = if (en) english else hindi
    val vm = koinViewModel<SettingVM>()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val entries by NvidiaAttemptHistory.ledger.entries.collectAsStateWithLifecycle()
    val owner = settings.liteAutomaticProvider()
    val own = entries.filter { owner != null && it.providerId == owner.id.toString() }
    val capabilityResults by NvidiaModelHealth.capabilityResults.collectAsStateWithLifecycle()
    val revision = owner?.let(NvidiaModelHealth::capture)
    var showHealth by remember { mutableStateOf(false) }
    if (owner != null) {
        OutlinedButton(onClick = { showHealth = true }) { Text(t("Open model health checks", "मॉडल स्वास्थ्य जाँच खोलें")) }
        if (showHealth) NvidiaModelHealthDialog(provider = owner, onDismiss = { showHealth = false })
    }
    Text(t("NVIDIA automatic routing · technical diagnostics", "NVIDIA ऑटोमेटिक रूटिंग · तकनीकी जानकारी"),
        style = MaterialTheme.typography.titleMedium)
    Text(t("Only NVIDIA is enabled for external AI. Catalog entries and advertised trial access are not live account verification. Transport successes are not proof of a correct capability reply; capability rows show validated evidence separately.",
        "बाहरी AI के लिए केवल NVIDIA है। कैटलॉग और ट्रायल खाते की लाइव जाँच नहीं हैं। सफल नेटवर्क अनुरोध सही क्षमता जवाब का प्रमाण नहीं है; क्षमता की पुष्ट जानकारी अलग दिखाई गई है।"),
        style = MaterialTheme.typography.bodySmall)
    NvidiaCapabilityRegistry.entries.forEach { entry ->
        val history = own.filter { it.modelId.equals(entry.modelId, ignoreCase = true) }
        val latency = owner?.let { NvidiaAttemptHistory.ledger.measuredLatency(it.id, entry.modelId) }
        val verifiedModes = NvidiaInferenceMode.entries.mapNotNull { mode ->
            val status = NvidiaModelHealth.capabilityStatus(revision, entry.modelId, mode) ?: return@mapNotNull null
            val observation = owner?.let { capabilityResults[Triple(it.id, entry.modelId.lowercase(), mode)] }
            "${mode.name}: ${status.name}" + (observation?.let {
                " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.checkedAt))
            } ?: "")
        }
        val successful = history.count { it.outcome == NvidiaAttemptOutcome.SUCCEEDED }
        val failed = history.count { it.outcome == NvidiaAttemptOutcome.FAILED }
        val offer = when (entry.freeEndpoint) {
            NvidiaFreeEndpoint.ADVERTISED_TRIAL -> t("Trial advertised; account not verified", "ट्रायल सूचीबद्ध; खाते की पुष्टि नहीं")
            NvidiaFreeEndpoint.NOT_AVAILABLE -> t("No free hosted endpoint verified", "मुफ्त होस्टेड एंडपॉइंट पुष्ट नहीं")
            NvidiaFreeEndpoint.DEPRECATED -> t("Deprecated; disabled", "पुराना; बंद")
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(entry.modelId, style = MaterialTheme.typography.labelLarge)
                Text(entry.capability.name + " · " + entry.inputMedia.joinToString(", ") { it.name },
                    style = MaterialTheme.typography.bodySmall)
                Text(offer, style = MaterialTheme.typography.bodySmall)
                Text(if (!entry.ordinaryChatCandidate) t("Not an ordinary chat route", "साधारण चैट रूट नहीं")
                    else t("Subject to capability and account checks", "क्षमता और खाते की जाँच जरूरी"),
                    style = MaterialTheme.typography.bodySmall)
                Text(if (history.isEmpty()) t("No recorded attempts", "कोई प्रयास दर्ज नहीं")
                    else t("Recorded transport successes: $successful · failures: $failed", "दर्ज नेटवर्क सफल: $successful · विफल: $failed"),
                    style = MaterialTheme.typography.bodySmall)
                if (verifiedModes.isNotEmpty()) Text(verifiedModes.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                if (latency != null && latency.samples > 0) {
                    val unknown = t("Unknown", "अज्ञात")
                    fun ms(value: Long?) = value?.let { "$it ms" } ?: unknown
                    Text(t("Completed transport attempts: ${latency.samples} · mean ${ms(latency.averageMs)} · P50 ${ms(latency.p50Ms)} · P95 ${ms(latency.p95Ms)}",
                        "पूर्ण सफल प्रयास: ${latency.samples} · औसत ${ms(latency.averageMs)} · P50 ${ms(latency.p50Ms)} · P95 ${ms(latency.p95Ms)}"),
                        style = MaterialTheme.typography.bodySmall)
                    Text(t("First usable streamed response (where recorded): P50 ${ms(latency.firstUsableP50Ms)} · P95 ${ms(latency.firstUsableP95Ms)}",
                        "पहला उपयोगी जवाब: P50 ${ms(latency.firstUsableP50Ms)} · P95 ${ms(latency.firstUsableP95Ms)}"),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (owner != null) NvidiaHistorySettings(owner.id)
    Text(t("Data sources and search tools", "डेटा स्रोत और सर्च टूल"), style = MaterialTheme.typography.titleMedium)
    Text(t("GBIF / Wikimedia: public-name references, licence and attribution checked by existing lookup. Not exact visual matches. Network not tested here.",
        "GBIF / Wikimedia: सार्वजनिक नाम के संदर्भ, लाइसेंस और श्रेय की जाँच। सटीक फोटो मैच नहीं। यहाँ नेटवर्क जाँच नहीं हुई।"))
    Text(t("Open-Meteo / OpenStreetMap: existing weather and map routes; consent, service availability and permitted-use terms apply.",
        "Open-Meteo / OpenStreetMap: मौजूदा मौसम और नक्शा। अनुमति, उपलब्धता और उपयोग की शर्तें लागू हैं।"))
    Text(t("GPS, farm diary, local scanner and calculators: device tools; no additional API key.",
        "GPS, खेत डायरी, स्थानीय स्कैनर और गणना: फ़ोन के टूल; अलग API key नहीं।"))
    Text(t("Other API-key search providers and unverified keyless backends are not configured through the farmer screen. A self-hosted search or verified image index is not established here.",
        "अन्य API-key सर्च और अपुष्ट बिना-key बैकएंड किसान स्क्रीन से कॉन्फ़िगर नहीं होते। यहाँ अपना सर्च सर्वर या पुष्ट फोटो इंडेक्स स्थापित नहीं है।"),
        style = MaterialTheme.typography.bodySmall)
}
