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
            }
            if (error) Text(t("Could not confirm device or save limits. Set a secure screen lock and retry.", "फ़ोन की पुष्टि या सीमा सेव नहीं हो सकी। सुरक्षित स्क्रीन लॉक सेट कर पुनः प्रयास करें।"), color = MaterialTheme.colorScheme.error)
        }
    }
}
