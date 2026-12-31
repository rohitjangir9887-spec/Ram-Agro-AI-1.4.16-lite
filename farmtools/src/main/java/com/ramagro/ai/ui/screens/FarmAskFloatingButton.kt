package com.ramagro.ai.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ramagro.ai.ui.theme.AgroTheme

/** Foreground-only shortcut; opens the existing reviewed draft, never sends itself. */
@Composable
internal fun FarmAskFloatingButton(lang: String, route: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, tween(140), label = "farm_assistant_press")
    val colors = AgroTheme.colors
    FloatingActionButton(
        onClick = onClick,
        modifier = Modifier.size(52.dp).testTag("farm_page_ask_ai_$route").graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        containerColor = colors.primary,
        contentColor = colors.bg,
        interactionSource = interaction,
    ) {
        Icon(Icons.Default.SmartToy,
            contentDescription = if (lang == "en") "Ask Ram Agro AI — review chat draft" else "Ram Agro AI से पूछें — चैट ड्राफ्ट देखें",
            modifier = Modifier.size(25.dp))
    }
}
