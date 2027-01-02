package com.ramagro.ai.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** All farm voice entry points use the same app-owned panel, never an external voice Activity.
 * Recognition results ONLY become editable text after another deliberate user action. */
@Composable
fun rememberFarmDictation(english: Boolean, onText: (String) -> Unit): () -> Unit {
    var open by remember { mutableStateOf(false) }
    val currentOnText by rememberUpdatedState(onText)
    if (open) FarmVoicePanel(english, onDismiss = { open = false }, onUse = { text ->
        open = false
        currentOnText(text)
    })
    return { open = true }
}

/** SpeechRecognizer is a main-thread API. No audio buffers are stored, uploaded, or sent to AI. */
private class NativeFarmSpeech(private val context: Context) {
    var state by mutableStateOf(FarmVoiceState())
        private set
    private var recognizer: SpeechRecognizer? = null
    fun localAvailable() = Build.VERSION.SDK_INT >= 31 && runCatching {
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }.getOrDefault(false)
    fun systemAvailable() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun request(mode: FarmVoiceMode, language: String, foreground: Boolean): Boolean {
        if (!foreground || state.busy) return false
        state = state.begin(mode, hasPermission())
        val id = state.epoch
        if (!(if (mode == FarmVoiceMode.Device) localAvailable() else systemAvailable())) {
            state = state.fail(id, FarmVoiceError.Unavailable)
            return false
        }
        if (state.phase == FarmVoicePhase.Permission) return true
        start(id, language)
        return false
    }

    fun permission(id: Long, granted: Boolean, foreground: Boolean, language: String) {
        state = state.permission(id, granted, foreground)
        if (state.epoch == id && state.phase == FarmVoicePhase.Starting) start(id, language)
    }

    private fun start(id: Long, language: String) {
        if (state.epoch != id || state.phase != FarmVoicePhase.Starting) return
        if (!hasPermission()) { state = state.fail(id, FarmVoiceError.Permission); return }
        try {
            val service = if (state.mode == FarmVoiceMode.Device) {
                check(Build.VERSION.SDK_INT >= 31 && localAvailable())
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = service
            service.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { state = state.ready(id) }
                override fun onBeginningOfSpeech() { state = state.ready(id) }
                override fun onRmsChanged(rmsdB: Float) { state = state.volume(id, rmsdB) }
                override fun onBufferReceived(buffer: ByteArray?) { /* Never retain raw audio. */ }
                override fun onEndOfSpeech() { state = state.stop(id) }
                override fun onPartialResults(partialResults: Bundle?) {
                    state = state.partial(id, transcript(partialResults))
                }
                override fun onResults(results: Bundle?) {
                    if (state.epoch != id || !state.activeMic) return
                    state = state.result(id, transcript(results))
                    release(cancel = false)
                }
                override fun onError(error: Int) {
                    if (state.epoch != id || !state.activeMic) return
                    fail(id, when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> FarmVoiceError.Permission
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> FarmVoiceError.NoSpeech
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> FarmVoiceError.Unavailable
                        else -> FarmVoiceError.Service
                    })
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, state.mode == FarmVoiceMode.Device)
            fun activate() {
                if (state.epoch != id || state.phase != FarmVoicePhase.Starting) return
                if (!hasPermission()) { fail(id, FarmVoiceError.Permission); return }
                runCatching { service.startListening(request) }.onFailure { fail(id, FarmVoiceError.Service) }
            }
            if (state.mode == FarmVoiceMode.Device && Build.VERSION.SDK_INT >= 33) {
                // An installed locale is required. Never call triggerModelDownload and never
                // silently switch to a remote recognizer. Unsupported checks fail closed.
                service.checkRecognitionSupport(request, context.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(support: RecognitionSupport) {
                        if (state.epoch != id || state.phase != FarmVoicePhase.Starting) return
                        if (farmVoiceHasInstalledLanguage(language, support.installedOnDeviceLanguages)) activate()
                        else fail(id, FarmVoiceError.Unavailable)
                    }
                    override fun onError(error: Int) { fail(id, FarmVoiceError.Unavailable) }
                })
            } else activate()
        } catch (_: SecurityException) { fail(id, FarmVoiceError.Permission) }
        catch (_: Exception) { fail(id, FarmVoiceError.Unavailable) }
    }

    private fun transcript(bundle: Bundle?) = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull().orEmpty()
    fun stop() {
        val id = state.epoch
        if (!state.activeMic || state.phase == FarmVoicePhase.Finishing) return
        state = state.stop(id)
        runCatching { recognizer?.stopListening() }.onFailure { fail(id, FarmVoiceError.Service) }
    }
    fun edit(text: String) { state = state.edit(text) }
    fun fail(id: Long, error: FarmVoiceError) {
        if (state.epoch != id || !state.busy) return
        state = state.fail(id, error)
        release(cancel = true)
    }
    fun interrupt() { fail(state.epoch, FarmVoiceError.Interrupted) }
    fun dispose() { interrupt(); release(cancel = true) }
    private fun release(cancel: Boolean) {
        val current = recognizer
        recognizer = null
        if (cancel) runCatching { current?.cancel() }
        runCatching { current?.destroy() }
    }
}

@Composable
private fun FarmVoicePanel(english: Boolean, onDismiss: () -> Unit, onUse: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val speech = remember(context) { NativeFarmSpeech(context) }
    val state = speech.state
    var recognitionEnglish by remember { mutableStateOf(english) }
    val language = if (recognitionEnglish) "en-IN" else "hi-IN"
    var permissionEpoch by remember { mutableStateOf<Long?>(null) }
    val localAvailable = speech.localAvailable()
    val systemAvailable = speech.systemAvailable()
    fun foreground() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val id = permissionEpoch
        permissionEpoch = null
        if (id != null) speech.permission(id, granted, foreground(), language)
    }
    fun listen(mode: FarmVoiceMode) {
        if (permissionEpoch != null || !foreground()) return
        if (speech.request(mode, language, foreground())) {
            permissionEpoch = speech.state.epoch
            runCatching { permission.launch(Manifest.permission.RECORD_AUDIO) }.onFailure {
                speech.fail(speech.state.epoch, FarmVoiceError.Permission)
                permissionEpoch = null
            }
        }
    }
    DisposableEffect(lifecycle, speech) {
        val observer = LifecycleEventObserver { _, event ->
            // The Android permission dialog may pause the Activity, but there is no mic
            // yet. Any active recognizer is stopped before the app leaves the foreground.
            if (event == Lifecycle.Event.ON_PAUSE && speech.state.activeMic) speech.interrupt()
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) speech.interrupt()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); speech.dispose() }
    }
    // One hard recording/session ceiling; a final service callback gets at most five seconds.
    LaunchedEffect(state.epoch, state.activeMic) {
        if (state.activeMic) { delay(30_000); speech.fail(state.epoch, FarmVoiceError.Timeout) }
    }
    LaunchedEffect(state.epoch, state.phase) {
        if (state.phase == FarmVoicePhase.Finishing) { delay(5_000); speech.fail(state.epoch, FarmVoiceError.Timeout) }
    }
    fun close() { speech.dispose(); onDismiss() }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FarmVoiceSurface(state, english, recognitionEnglish, localAvailable, systemAvailable,
            onLanguage = { recognitionEnglish = it }, onListen = { listen(FarmVoiceMode.Device) },
            onSystem = { listen(FarmVoiceMode.System) }, onStop = speech::stop,
            onEdit = speech::edit, onDismiss = ::close,
            onUse = { if (speech.state.canUse) { val text = speech.state.transcript.trim(); speech.dispose(); onUse(text) } })
    }
}

@Composable
internal fun FarmVoiceSurface(
    state: FarmVoiceState, english: Boolean, recognitionEnglish: Boolean,
    localAvailable: Boolean, systemAvailable: Boolean,
    onLanguage: (Boolean) -> Unit, onListen: () -> Unit, onSystem: () -> Unit,
    onStop: () -> Unit, onEdit: (String) -> Unit, onDismiss: () -> Unit, onUse: () -> Unit,
) {
    fun t(hi: String, en: String) = if (english) en else hi
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val panel = if (dark) Color(0xFF1F1F1F) else Color(0xFFF8F8F5)
    val green = if (dark) Color(0xFFA8E98A) else Color(0xFF357638)
    val fg = if (dark) Color(0xFFF5F5F5) else Color(0xFF1F1F1F)
    val muted = if (dark) Color(0xFFBBBBBB) else Color(0xFF555555)
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val status = when (state.phase) {
        FarmVoicePhase.Ready -> if (localAvailable) t("बोलने के लिए तैयार", "Ready to speak") else t("ऑफ़लाइन आवाज़ सेवा उपलब्ध नहीं", "On-device speech unavailable")
        FarmVoicePhase.Permission -> t("माइक्रोफ़ोन की अनुमति दें", "Allow microphone access")
        FarmVoicePhase.Starting -> t("आवाज़ सेवा जुड़ रही है…", "Connecting to speech service…")
        FarmVoicePhase.Listening -> t("सुन रहे हैं…", "Listening…")
        FarmVoicePhase.Finishing -> t("आवाज़ से पाठ बना रहे हैं…", "Finishing transcript…")
        FarmVoicePhase.Review -> t("पाठ जाँचें या बदलें", "Review or edit your text")
        FarmVoicePhase.Failed -> when (state.error) {
            FarmVoiceError.Permission -> t("माइक्रोफ़ोन की अनुमति नहीं मिली। सेटिंग्स में अनुमति दें या लिखें।", "Microphone not allowed. Allow it in app settings or type instead.")
            FarmVoiceError.Unavailable -> t("इस भाषा की आवाज़ सेवा उपलब्ध नहीं।", "Speech service or language unavailable.")
            FarmVoiceError.NoSpeech -> t("स्पष्ट आवाज़ नहीं मिली। फिर बोलें या लिखें।", "No clear speech detected. Retry or type.")
            FarmVoiceError.Timeout -> t("आवाज़ सेवा का समय पूरा हुआ। मिले पाठ को जाँचें।", "Speech timed out. Review any text received.")
            FarmVoiceError.Interrupted -> t("आवाज़ बंद कर दी गई। मिले पाठ को जाँचें।", "Listening stopped. Review any text received.")
            else -> t("आवाज़ सेवा नहीं चली। फिर कोशिश करें या लिखें।", "Speech service could not finish. Retry or type.")
        }
    }
    Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding().padding(10.dp), contentAlignment = Alignment.Center) {
        Surface(Modifier.fillMaxWidth().widthIn(max = 560.dp).testTag("farm_native_voice_panel"),
            color = panel, contentColor = fg, shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, green.copy(alpha = .8f))) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Eco, null, tint = green, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t("Ram Agro AI आवाज़", "Ram Agro AI Voice"), Modifier.weight(1f),
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(t("बंद करें", "Close"), color = green) }
                }
                Text(status, color = green, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("farm_voice_status"))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    RmsWave(state.rms, state.phase == FarmVoicePhase.Listening, green, Modifier.weight(1f).height(48.dp))
                    Surface(onClick = { if (state.activeMic) onStop() else onListen() },
                        enabled = if (state.activeMic) state.phase != FarmVoicePhase.Finishing else !state.busy && localAvailable,
                        shape = CircleShape, border = BorderStroke(2.dp, green), color = green.copy(alpha = .13f)) {
                        Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                            Icon(if (state.activeMic) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                t(if (state.activeMic) "सुनना रोकें" else "बोलें", if (state.activeMic) "Stop listening" else "Speak"),
                                tint = green, modifier = Modifier.size(36.dp))
                        }
                    }
                    RmsWave(state.rms, state.phase == FarmVoicePhase.Listening, green, Modifier.weight(1f).height(48.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    FilterChip(!recognitionEnglish, { onLanguage(false) }, { Text("हिंदी") }, enabled = !state.busy)
                    Spacer(Modifier.width(8.dp))
                    FilterChip(recognitionEnglish, { onLanguage(true) }, { Text("English") }, enabled = !state.busy)
                }
                OutlinedTextField(state.transcript, onEdit, readOnly = state.busy, minLines = 1, maxLines = 4,
                    label = { Text(t("सवाल लिखें या बोले हुए पाठ को बदलें", "Type or edit transcript")) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("farm_voice_text"))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onStop, enabled = state.activeMic && state.phase != FarmVoicePhase.Finishing,
                        modifier = Modifier.weight(1f).heightIn(min=48.dp).testTag("farm_voice_stop")) { Text(t("रोकें", "Stop")) }
                    OutlinedButton(onClick = { focus.requestFocus(); keyboard?.show() }, enabled = !state.busy,
                        modifier = Modifier.weight(1f).heightIn(min=48.dp)) { Text(t("लिखें", "Type")) }
                    Button(onClick = onListen, enabled = localAvailable && !state.busy,
                        modifier = Modifier.weight(1f).heightIn(min=48.dp).testTag("farm_voice_device")) {
                        Text(if (state.phase == FarmVoicePhase.Failed) t("फिर बोलें", "Retry") else t("बोलें", "Speak"))
                    }
                }
                if (!state.busy && systemAvailable && (!localAvailable || state.phase == FarmVoicePhase.Failed)) {
                    Text(t("वैकल्पिक: फ़ोन की सिस्टम आवाज़ सेवा पहचान के लिए ऑडियो इंटरनेट पर भेज सकती है। सिर्फ़ इस बार चाहें तो चुनें।",
                        "Optional: your phone’s system speech service may send audio online for recognition. Choose only if you want it for this attempt."),
                        color = muted, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onSystem, modifier = Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("farm_voice_system")) {
                        Text(t("इस बार सिस्टम आवाज़ सेवा", "Use system speech this time"))
                    }
                }
                Button(onClick = onUse, enabled = state.canUse,
                    modifier = Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("farm_voice_use"),
                    colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = if (dark) Color(0xFF162416) else Color.White)) {
                    Text(t("पाठ इस्तेमाल करें", "Use text"))
                }
                Text(t("यह केवल सवाल का पाठ बनाता है। चैट में भेजें दबाने तक AI को नहीं भेजा जाएगा।",
                    "This only fills your question. Nothing is sent to AI until you explicitly submit it in chat."),
                    style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

@Composable
private fun RmsWave(level: Float, listening: Boolean, color: Color, modifier: Modifier) {
    Canvas(modifier.padding(horizontal = 8.dp)) {
        // Actual RMS callbacks scale these bars. Idle and absent RMS remain still.
        repeat(7) { index ->
            val x = size.width * (index + .5f) / 7f
            val shape = 1f - kotlin.math.abs(index - 3) * .22f
            val half = size.height * if (listening) (.05f + level * .42f * shape) else .045f
            drawLine(color.copy(alpha = if (listening) .85f else .32f), Offset(x, center.y - half),
                Offset(x, center.y + half), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
