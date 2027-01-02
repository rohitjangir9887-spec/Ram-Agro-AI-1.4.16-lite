package com.ramagro.ai.ui.screens

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private enum class FarmScanAudioPhase { Ready, Loading, Speaking, Unavailable }

/** Scanner reply only: no global TTS provider, background speech or speech file. */
private class FarmScanPlayback(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var epoch = 0L
    private var engine: TextToSpeech? = null
    var phase by mutableStateOf(FarmScanAudioPhase.Ready)
        private set

    fun play(text: String, english: Boolean) {
        if (phase == FarmScanAudioPhase.Loading || phase == FarmScanAudioPhase.Speaking || text.isBlank()) return
        stop()
        val id = ++epoch
        phase = FarmScanAudioPhase.Loading
        try {
            // A callback can arrive before constructor assignment; post it to the main queue.
            engine = TextToSpeech(context) { status -> main.post {
                if (id != epoch) return@post
                try {
                val local = engine
                if (status != TextToSpeech.SUCCESS || local == null) { unavailable(id); return@post }
                val voices = runCatching { local.voices.orEmpty() }.getOrDefault(emptySet())
                val selected = farmScanVoice(english, voices.map {
                    FarmScanVoice(it.name, it.locale.language, it.locale.country,
                        it.isNetworkConnectionRequired, TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty())
                })
                val voice = voices.firstOrNull { it.name == selected?.name && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                // Do not call setLanguage (which may choose/download a different voice).
                if (voice == null || runCatching { local.setVoice(voice) }.getOrDefault(TextToSpeech.ERROR) != TextToSpeech.SUCCESS) {
                    unavailable(id); return@post
                }
                val chunks = farmScanSpeechChunks(text, TextToSpeech.getMaxSpeechInputLength())
                if (chunks.isEmpty()) { unavailable(id); return@post }
                val finalId = "$id:${chunks.lastIndex}"
                local.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { main.post { if (id == epoch) phase = FarmScanAudioPhase.Speaking } }
                    override fun onDone(utteranceId: String?) { main.post { if (id == epoch && utteranceId == finalId) stop() } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { main.post { unavailable(id) } }
                    override fun onError(utteranceId: String?, errorCode: Int) { main.post { unavailable(id) } }
                })
                for ((index, chunk) in chunks.withIndex()) {
                    val result = local.speak(chunk, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                        Bundle(), "$id:$index")
                    if (result != TextToSpeech.SUCCESS) { unavailable(id); return@post }
                }
                } catch (_: Exception) { unavailable(id) }
            } }
        } catch (_: Exception) { unavailable(id) }
        // Initialization/first utterance timeout: never wait indefinitely or replay automatically.
        main.postDelayed({ if (id == epoch && phase == FarmScanAudioPhase.Loading) unavailable(id) }, 12_000)
        main.postDelayed({ if (id == epoch) stop() }, 300_000)
    }
    private fun unavailable(id: Long) {
        if (id != epoch) return
        stop()
        phase = FarmScanAudioPhase.Unavailable
    }
    fun stop() {
        epoch++
        main.removeCallbacksAndMessages(null)
        val old = engine
        engine = null
        runCatching { old?.stop() }
        runCatching { old?.shutdown() }
        phase = FarmScanAudioPhase.Ready
    }
}

/** Insert under a finished scanner answer only (never a live partial or uploaded photo). */
@Composable
fun FarmScanReadAloud(answer: String, english: Boolean, modifier: Modifier = Modifier) {
    if (answer.isBlank()) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // If the answer or locale changes, stop old playback; no automatic speech.
    val playback = remember(context, answer, english) { FarmScanPlayback(context.applicationContext) }
    DisposableEffect(lifecycle, playback) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) playback.stop()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); playback.stop() }
    }
    val busy = playback.phase == FarmScanAudioPhase.Loading || playback.phase == FarmScanAudioPhase.Speaking
    Column(modifier) {
        OutlinedButton(onClick = {
            if (busy) playback.stop()
            else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) playback.play(answer, english)
        }, modifier = Modifier.heightIn(min = 48.dp).testTag("scanner_read_answer")) {
            Text(if (busy) { if (english) "Stop" else "रोकें" } else { if (english) "Listen to answer" else "जवाब सुनें" })
        }
        if (playback.phase == FarmScanAudioPhase.Unavailable) Text(
            if (english) "An installed offline voice is unavailable. Read the answer instead." else "इंस्टॉल की हुई ऑफ़लाइन आवाज़ उपलब्ध नहीं है। जवाब पढ़ें।",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
