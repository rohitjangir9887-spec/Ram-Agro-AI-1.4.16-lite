package com.ramagro.ai.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Scan/pick starts local analysis only; online review is separate. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun DirectFarmVisionNotice(english: Boolean, ocrOnly: Boolean,
    enabled: Boolean, onOcrChanged: (Boolean) -> Unit) {
    fun t(hi: String, en: String) = if (english) en else hi
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t("फ़ोटो की सामान्य जाँच फ़ोन पर होती है। OCR अलग विकल्प है। ऑनलाइन फ़ोटो भेजने के लिए अलग अनुमति ज़रूरी है।",
            "Normal scan recognizes the photo on your phone. OCR is a separate option. Online photo analysis needs separate permission."),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("scanner_ai_disclosure"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(modifier = Modifier.heightIn(min = 48.dp), selected = !ocrOnly, enabled = enabled, onClick = { onOcrChanged(false) },
                label = { Text(t("फ़ोटो पहचान", "Photo recognition")) })
            FilterChip(modifier = Modifier.heightIn(min = 48.dp), selected = ocrOnly, enabled = enabled, onClick = { onOcrChanged(true) },
                label = { Text(t("पाठ पढ़ें (OCR)", "Read text (OCR)")) })
        }
    }
}
