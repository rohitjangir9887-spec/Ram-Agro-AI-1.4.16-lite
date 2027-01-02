package com.ramagro.ai.ui.screens

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ramagro.ai.data.seed.*
import com.ramagro.ai.ui.components.*
import com.ramagro.ai.ui.theme.AgroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// The original English identifier, never a translated or edited title, keys the guide and sources.
@Serializable
internal data class LessonEdit(val fields: List<String>, val hidden: Boolean = false) {
    fun valid() = fields.size == 6 && fields.indices.all {
        fields[it].isNotBlank() && fields[it].length <= limit(it)
    }
    fun matches(query: String) = fields.any { it.contains(query.trim(), ignoreCase = true) }
    companion object {
        fun limit(index: Int) = when (index) { 0 -> 60; 1 -> 240; else -> 1800 }
        fun original(topic: NaturalTopic, en: Boolean) = LessonEdit(
            (if (en) listOf(topic.en, topic.detailEn) else listOf(topic.hi, topic.detailHi)) +
                NaturalTopicDetails.forTopic(topic).sections.map { if (en) it.textEn else it.textHi })
        fun decode(raw: String?): LessonEdit? = raw?.let {
            runCatching { Json.decodeFromString<LessonEdit>(it) }.getOrNull()?.takeIf { draft -> draft.valid() }
        }
    }
}

internal fun lessonKey(topic: NaturalTopic, en: Boolean) = (if (en) "en." else "hi.") + topic.en

internal fun readLessons(prefs: SharedPreferences) = buildMap {
    for (topic in NaturalFarmingData.TOPICS) for (en in listOf(true, false)) {
        val key = lessonKey(topic, en)
        LessonEdit.decode(prefs.getString(key, null))?.let { put(key, it) }
    }
}

@Composable
internal fun NaturalDashboard(
    prefs: SharedPreferences, edits: Map<String, LessonEdit>, initialEnglish: Boolean,
    onSaved: (Map<String, LessonEdit>) -> Unit, onExit: () -> Unit
) {
    val c = AgroTheme.colors
    var en by rememberSaveable { mutableStateOf(initialEnglish) }
    fun t(hi: String, english: String) = if (en) english else hi
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val topic = NaturalFarmingData.TOPICS.find { it.en == selected }
    var message by remember { mutableStateOf("") }
    if (topic == null) {
        BackHandler(onBack = onExit)
        val catalog = NaturalFarmingData.TOPICS
        val versions = catalog.mapNotNull { edits[lessonKey(it, en)] }
        val visible = catalog.size - versions.count { it.hidden }
        Column(Modifier.fillMaxSize().background(c.bg).padding(horizontal = 16.dp)) {
            AppHeader(t("एडमिन डैशबोर्ड", "Admin dashboard"), onExit)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                item { RaCard(containerColor = c.greenTint) {
                    Text(t("प्राकृतिक खेती", "Natural farming"), color = c.text, style = MaterialTheme.typography.titleLarge)
                    Text(t("बदलाव सिर्फ़ इस फ़ोन और चुनी भाषा में दिखेंगे।", "Changes apply only on this phone in the selected language."), color = c.text2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChipPill("हिंदी", !en, { en = false; message = "" })
                        FilterChipPill("English", en, { en = true; message = "" })
                    }
                    Text(t("$visible विषय दिख रहे हैं · ${versions.size} बदले गए", "$visible visible · ${versions.size} customized"), color = c.primary)
                    if (message.isNotEmpty()) Text(message, color = c.text)
                } }
                items(catalog, key = { it.en }) { base ->
                    val saved = edits[lessonKey(base, en)]
                    RaCard(onClick = { selected = base.en; message = "" }, modifier = Modifier.testTag("edit_" + base.en)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(saved?.fields?.first() ?: t(base.hi, base.en), color = c.text, style = MaterialTheme.typography.titleMedium)
                                Text(when {
                                    saved == null -> t("मूल पाठ", "Original")
                                    saved.hidden -> t("छिपा हुआ", "Hidden")
                                    else -> t("अपडेट किया गया", "Updated")
                                }, color = c.text2)
                            }
                            Icon(Icons.Default.Edit, t("बदलें", "Edit"), tint = c.primary)
                        }
                    }
                }
            }
        }
        return
    }
    val key = lessonKey(topic, en)
    val original = LessonEdit.original(topic, en)
    val saved = edits[key] ?: original
    var fields by rememberSaveable(key) { mutableStateOf(ArrayList(saved.fields)) }
    var hidden by rememberSaveable(key) { mutableStateOf(saved.hidden) }
    var preview by rememberSaveable(key) { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val draft = LessonEdit(fields, hidden)
    fun back() {
        if (busy) return
        if (preview) preview = false else if (draft != saved) confirm = "discard" else selected = null
    }
    BackHandler { back() }
    fun store(value: LessonEdit) {
        if (busy || !value.valid()) return
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val editor = prefs.edit()
                if (value == original) editor.remove(key) else editor.putString(key, Json.encodeToString(value))
                editor.commit()
            }
            busy = false
            failed = !ok
            if (ok) {
                onSaved(if (value == original) edits - key else edits + (key to value))
                message = t("बदलाव सहेजे गए", "Changes saved")
                selected = null
            }
        }
    }
    if (confirm.isNotEmpty()) {
        val reset = confirm == "reset"
        AlertDialog(onDismissRequest = { confirm = "" },
            title = { Text(if (reset) t("मूल पाठ वापस लाएँ?", "Restore original lesson?") else t("बिना सहेजे लौटें?", "Discard edits?")) },
            confirmButton = { TextButton(onClick = {
                confirm = ""
                if (reset) store(original) else selected = null
            }) { Text(t("हाँ", "Yes")) } },
            dismissButton = { TextButton(onClick = { confirm = "" }) { Text(t("रद्द करें", "Cancel")) } })
    }
    val sections = NaturalTopicDetails.forTopic(topic).sections
    val labels = listOf(t("शीर्षक", "Title"), t("छोटा परिचय", "Summary")) + sections.map { t(it.titleHi, it.titleEn) }
    Column(Modifier.fillMaxSize().background(c.bg).padding(horizontal = 16.dp)) {
        AppHeader(if (preview) t("पूर्वावलोकन", "Preview") else t("विषय बदलें", "Edit lesson"), { back() })
        key(preview) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                item { Text(t(topic.hi, topic.en) + if (en) " · English" else " · हिंदी", color = c.primary) }
                items(fields.size) { i ->
                    if (preview) RaCard {
                        Text(labels[i], color = c.primary)
                        Text(fields[i], color = c.text)
                    } else OutlinedTextField(fields[i], { text ->
                        if (text.length <= LessonEdit.limit(i)) fields = ArrayList(fields).also { it[i] = text }
                    }, label = { Text(labels[i]) }, enabled = !busy, singleLine = i == 0,
                        isError = fields[i].isBlank(), minLines = if (i == 0) 1 else 3,
                        supportingText = { Text("${fields[i].length} / ${LessonEdit.limit(i)}") },
                        modifier = Modifier.fillMaxWidth().testTag("lesson_field_$i"))
                }
                item {
                    Text(t("मूल सावधानी भी हमेशा दिखाई जाएगी।", "The original safety note stays visible."), color = c.text2)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("किसान को दिखाएँ", "Show to farmer"), Modifier.weight(1f), color = c.text)
                        Switch(!hidden, { hidden = !it }, enabled = !busy && !preview)
                    }
                    if (!preview) TextButton(onClick = { confirm = "reset" }, enabled = !busy && (draft != original || key in edits)) {
                        Text(t("मूल पाठ वापस लाएँ", "Restore original"))
                    }
                }
            }
        }
        if (failed) Text(t("सहेजा नहीं गया। फिर प्रयास करें।", "Save failed. Retry."), color = MaterialTheme.colorScheme.error)
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ preview = !preview }, Modifier.weight(1f), enabled = !busy && draft.valid()) {
                Text(if (preview) t("बदलें", "Edit") else t("देखें", "Preview"))
            }
            Button({ store(draft) }, Modifier.weight(1f).testTag("lesson_save"), enabled = !busy && draft.valid() && draft != saved) {
                Text(t("सहेजें", "Save"))
            }
        }
    }
}
