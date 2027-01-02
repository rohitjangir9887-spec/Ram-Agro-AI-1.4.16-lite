package com.ramagro.ai.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FarmVoiceSurfaceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun unavailableVoiceAllowsTypingAndOnlyExplicitUseReturnsText() {
        val state = mutableStateOf(FarmVoiceState())
        var systemClicks = 0
        var returned = ""
        ui.setContent {
            MaterialTheme {
                FarmVoiceSurface(state.value, true, false, localAvailable = false, systemAvailable = true,
                    onLanguage = {}, onListen = { error("Unavailable device speech must not start") },
                    onSystem = { systemClicks++ }, onStop = {}, onEdit = { state.value = state.value.edit(it) },
                    onDismiss = {}, onUse = { returned = state.value.transcript })
            }
        }
        ui.onNodeWithTag("farm_native_voice_panel").assertExists()
        ui.onNodeWithTag("farm_voice_device").assertIsNotEnabled()
        ui.onNodeWithTag("farm_voice_use").assertIsNotEnabled()
        ui.onNodeWithTag("farm_voice_system").assertExists()
        ui.onNodeWithTag("farm_voice_text").performTextInput("Test farming question")
        ui.runOnIdle { assertEquals("", returned); assertEquals(0, systemClicks) }
        ui.onNodeWithTag("farm_voice_use").performScrollTo().assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals("Test farming question", returned); assertEquals(0, systemClicks) }
    }
}
