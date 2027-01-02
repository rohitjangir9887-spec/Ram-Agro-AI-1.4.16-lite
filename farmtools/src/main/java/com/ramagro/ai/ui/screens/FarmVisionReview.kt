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
        Text(t("AI स्कैन फ़ोटो की स्थानीय जाँच शुरू करता है। ऑनलाइन भेजने से पहले अलग अनुमति ज़रूरी है। रोग की पक्की पुष्टि नहीं।",
            "AI scan starts local photo analysis. Online analysis needs separate permission. Not a confirmed diagnosis."),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("scanner_ai_disclosure"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(modifier = Modifier.heightIn(min = 48.dp), selected = !ocrOnly, enabled = enabled, onClick = { onOcrChanged(false) },
                label = { Text(t("स्वचालित", "Automatic")) })
            FilterChip(modifier = Modifier.heightIn(min = 48.dp), selected = ocrOnly, enabled = enabled, onClick = { onOcrChanged(true) },
                label = { Text("OCR") })
        }
    }
}
