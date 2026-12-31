package com.ramagro.ai.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** The explicit AI-labelled scan/pick/send action authorizes this one upload. No modal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun DirectFarmVisionNotice(english: Boolean, ocrOnly: Boolean,
    enabled: Boolean, onOcrChanged: (Boolean) -> Unit) {
    fun t(hi: String, en: String) = if (english) en else hi
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t("AI स्कैन चुनी फ़ोटो NVIDIA को भेजता है (GPS/EXIF हटाकर)। सिर्फ़ सार्वजनिक पौधे का नाम GBIF और Wikimedia Commons से जाँचा जाएगा; संदर्भ फोटो उपलब्ध हो सकती है; रोग की पक्की पुष्टि नहीं।",
            "AI scan sends the selected photo to NVIDIA (GPS/EXIF removed). Only a public plant name is checked with GBIF and Wikimedia Commons for an optional public reference photo. Not a confirmed diagnosis."),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("scanner_ai_disclosure"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(modifier = Modifier.heightIn(min = 48.dp), selected = !ocrOnly, enabled = enabled, onClick = { onOcrChanged(false) },
                label = { Text(t("स्वचालित", "Automatic")) })
            FilterChip(modifier = Modifier.heightIn(min = 48.dp), selected = ocrOnly, enabled = enabled, onClick = { onOcrChanged(true) },
                label = { Text("OCR") })
        }
    }
}
