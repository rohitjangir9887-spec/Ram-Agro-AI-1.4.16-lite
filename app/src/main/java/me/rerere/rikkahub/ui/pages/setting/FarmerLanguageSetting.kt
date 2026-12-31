package me.rerere.rikkahub.ui.pages.setting

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmHostSetup
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.pages.setting.components.SettingGroupItem
import me.rerere.rikkahub.utils.getActivity

/** Same persisted app locale as drawer and onboarding; no change until explicit Save. */
@Composable
internal fun FarmerLanguageSetting() {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(FarmHostSetup.language(context) ?: "hi") }
    SettingGroupItem(title = stringResource(R.string.drawer_app_language),
        subtitle = if (FarmHostSetup.language(context) == "en") "English" else "हिन्दी",
        onClick = { selected = FarmHostSetup.language(context) ?: "hi"; open = true })
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.drawer_app_language)) },
        text = { Column {
            listOf("hi" to "हिन्दी", "en" to "English").forEach { (code, label) ->
                Row(Modifier.fillMaxWidth().selectable(selected == code, onClick = { selected = code })
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selected == code, onClick = null)
                    Text(label)
                }
            }
        } },
        confirmButton = { TextButton(onClick = {
            if (FarmHostSetup.saveLanguage(context, selected)) {
                open = false
                context.getActivity()?.recreate()
            } else Toast.makeText(context, R.string.drawer_app_language_save_failed, Toast.LENGTH_SHORT).show()
        }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } })
}
