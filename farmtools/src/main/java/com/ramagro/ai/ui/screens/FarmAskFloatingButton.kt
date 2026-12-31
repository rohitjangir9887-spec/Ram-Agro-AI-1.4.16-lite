package com.ramagro.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ramagro.ai.FarmPageAsk
import com.ramagro.ai.ui.theme.AgroTheme

/** No duplicate on Home; no dock over the camera or keyboard. */
internal fun shouldShowFarmAskDock(route: String, bottomVisible: Boolean, hostAvailable: Boolean): Boolean =
    bottomVisible && hostAvailable && route in FarmPageAsk.footerRoutes

internal fun farmAskDockLabel(route: String, english: Boolean): String {
    val labels = when (route) {
        "weather" -> "Ask about weather…" to "मौसम के बारे में पूछें…"
        "farms" -> "Ask about this farm…" to "इस खेत के बारे में पूछें…"
        "calculator" -> "Ask about the calculation…" to "गणना के बारे में पूछें…"
        "reports" -> "Ask about records…" to "रिकॉर्ड के बारे में पूछें…"
        "token" -> "Ask about fertilizer slips…" to "खाद पर्ची के बारे में पूछें…"
        "natural" -> "Ask about natural farming…" to "प्राकृतिक खेती पर पूछें…"
        "community" -> "Ask a farming question…" to "खेती का सवाल पूछें…"
        "articles" -> "Ask about this guide…" to "इस जानकारी पर पूछें…"
        "notifications" -> "Ask about farm notices…" to "खेती सूचनाओं पर पूछें…"
        else -> "Ask Ram Agro AI…" to "Ram Agro AI से पूछें…"
    }
    return if (english) labels.first else labels.second
}

/** A measured in-layout capsule. Opens the existing editable/reviewed question sheet, never sends. */
@Composable
internal fun FarmAskFloatingButton(lang: String, route: String, onClick: () -> Unit) {
    val c = AgroTheme.colors
    val green = if (c.isDark) Color(0xFF99E77F) else Color(0xFF357638)
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("farm_page_ask_ai_$route"),
            color = c.surface2,
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, green.copy(alpha = 0.75f)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(shape = CircleShape, color = green.copy(alpha = 0.14f)) {
                    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        // Match existing farming leaf iconography; no robot/provider badge.
                        Icon(Icons.Rounded.Eco, contentDescription = null, tint = green, modifier = Modifier.size(20.dp))
                    }
                }
                Text(farmAskDockLabel(route, lang == "en"), modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = c.text)
                // This opens the composer. There is no fake send arrow or hidden submission.
                Icon(Icons.Rounded.Add, contentDescription = null, tint = green, modifier = Modifier.size(24.dp))
            }
        }
    }
}
