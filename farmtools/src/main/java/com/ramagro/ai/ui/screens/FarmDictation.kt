package com.ramagro.ai.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Launch only on a deliberate tap. Never submit speech results. */
@Composable
fun rememberFarmDictation(english: Boolean, onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val unavailable = if (english) "Voice unavailable. Please type your question." else "आवाज़ नहीं मिली। सवाल लिखें।"
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!text.isNullOrBlank()) onText(text)
            else Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show()
        }
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (english) "en-IN" else "hi-IN")
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        runCatching { launcher.launch(intent) }
            .onFailure { Toast.makeText(context, unavailable, Toast.LENGTH_SHORT).show() }
    }
}
