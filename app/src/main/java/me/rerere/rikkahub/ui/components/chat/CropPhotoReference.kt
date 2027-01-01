package me.rerere.rikkahub.ui.components.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.FarmPublicReference
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock

// No user prose, locations, attachments or arbitrary search terms leave the chat.
private val cropNames = mapOf(
    "Triticum aestivum" to "wheat|गेहूँ|गेहूं",
    "Oryza sativa" to "rice|paddy|धान",
    "Zea mays" to "maize|मक्का|मकई",
    "Brassica juncea" to "Indian mustard|सरसों",
    "Cicer arietinum" to "chickpea|चना",
    "Solanum lycopersicum" to "tomato|टमाटर",
    "Solanum tuberosum" to "potato|आलू",
    "Allium cepa" to "onion|प्याज|प्याज़",
    "Gossypium hirsutum" to "cotton|कपास"
).mapValues { (name, terms) ->
    Regex("(?<![\\p{L}\\p{M}])(?:$name|$terms)(?![\\p{L}\\p{M}])", RegexOption.IGNORE_CASE)
}

internal fun pictureTopic(answer: String): String? =
    cropNames.filterValues { it.containsMatchIn(answer) }.keys.singleOrNull()

@Composable
internal fun CropPhotoReference(answer: String) {
    val topic = remember(answer) { pictureTopic(answer.take(6000)) } ?: return
    val hi = LocalConfiguration.current.locales[0].language == "hi" || answer.any { it in '\u0900'..'\u097f' }
    key(topic, hi) {
        var busy by remember { mutableStateOf(false) }
        var reference by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        Column {
            TextButton(enabled = !busy, onClick = {
                if (reference != null) reference = null else {
                    busy = true
                    scope.launch {
                        try {
                            reference = FarmPublicReference.fromAnswer(topic, hi)
                        } catch (cancel: kotlinx.coroutines.CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            reference = FarmPublicReference.render(topic, null, hi)
                        } finally {
                            busy = false
                        }
                    }
                }
            }) {
                Text(when {
                    busy -> if (hi) "तस्वीर खोज रहे हैं…" else "Finding a photo…"
                    reference != null -> if (hi) "उदाहरण छिपाएँ" else "Hide reference"
                    hi -> "फसल की तस्वीर देखें · GBIF और Wikimedia"
                    else -> "See crop photo · GBIF and Wikimedia"
                })
            }
            reference?.let { MarkdownBlock(content = it) }
        }
    }
}
