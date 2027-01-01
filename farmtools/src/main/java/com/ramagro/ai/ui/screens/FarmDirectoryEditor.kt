package com.ramagro.ai.ui.screens

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Only local presentation. Routing, official links and user records are immutable here. */
internal data class DirectoryChoices(
    val hidden: Set<String> = emptySet(),
    val names: Map<String, String> = emptyMap(),
) {
    fun visible(en: Boolean) = FarmToolCatalog.items.filterNot { it.route in hidden }.map { tool ->
        val label = names[tool.route]?.trim()?.takeIf { it.isNotEmpty() } ?: return@map tool
        if (en) tool.copy(english = label, keywords = tool.keywords + " " + tool.english)
        else tool.copy(hindi = label, keywords = tool.keywords + " " + tool.hindi)
    }

    fun save(prefs: SharedPreferences, lang: String) {
        val edit = prefs.edit().putStringSet("hidden", hidden)
        FarmToolCatalog.items.forEach {
            edit.putString("$lang.${it.route}", names[it.route]?.trim()?.takeIf(String::isNotEmpty))
        }
        edit.apply()
    }

    companion object {
        fun read(prefs: SharedPreferences, lang: String) = DirectoryChoices(
            prefs.getStringSet("hidden", null)?.toSet().orEmpty(),
            FarmToolCatalog.items.associate { it.route to prefs.getString("$lang.${it.route}", "").orEmpty() }
        )
    }
}

@Composable
internal fun FarmDirectoryEditor(
    en: Boolean,
    initial: DirectoryChoices,
    onDismiss: () -> Unit,
    onSave: (DirectoryChoices) -> Unit,
) {
    var draft by remember(initial) { mutableStateOf(initial) }
    val visible = draft.visible(en)
    val valid = visible.isNotEmpty() && visible.distinctBy { it.title(en).lowercase() }.size == visible.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (en) "Tool dashboard" else "औज़ार डैशबोर्ड") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(if (en) "Edit names and visibility in Tools and Search on this phone. Records are preserved."
                        else "इस फ़ोन की औज़ार सूची और खोज में नाम और दिखने वाले विकल्प बदलें। रिकॉर्ड सुरक्षित रहेंगे।")
                    TextButton(onClick = { draft = DirectoryChoices() }) {
                        Text(if (en) "Restore defaults" else "पुरानी सूची वापस लाएँ")
                    }
                }
                items(FarmToolCatalog.items, key = { it.route }) { item ->
                    val id = item.route
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(draft.names[id].orEmpty(), {
                            draft = draft.copy(names = draft.names + (id to it.take(40)))
                        }, label = { Text(item.title(en)) }, singleLine = true, modifier = Modifier.weight(1f))
                        Switch(id !in draft.hidden, onCheckedChange = {
                            draft = draft.copy(hidden = if (it) draft.hidden - id else draft.hidden + id)
                        })
                    }
                }
            }
        },
        confirmButton = {
            if (!valid) Text(if (en) "Show at least one tool. Use different names." else "एक औज़ार ज़रूर रखें। नाम अलग हों।")
            Button(onClick = { onSave(draft) }, enabled = valid) { Text(if (en) "Save" else "सहेजें") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (en) "Cancel" else "रद्द करें") } }
    )
}
