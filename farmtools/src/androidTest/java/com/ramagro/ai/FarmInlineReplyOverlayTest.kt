package com.ramagro.ai

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.ramagro.ai.ui.screens.FarmInlineReplySurface
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Local-only interaction proof: no network, real questions, permissions, or overlay window. */
class FarmInlineReplyOverlayTest {
    @get:Rule val ui = createComposeRule()

    @Test fun openPanelLeavesUnderlyingUpperActionUsableAndHideDoesNotStop() {
        val state = mutableStateOf(FarmInlineReplyState(FarmInlinePhase.Replying, "same", "Question"))
        var underlyingClicks = 0
        var stopClicks = 0
        var fullThread: String? = null
        ui.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    Button(onClick = { underlyingClicks++ },
                        modifier = Modifier.align(Alignment.TopStart).sizeIn(minHeight = 48.dp)
                            .testTag("underlying_action")) { Text("Underlying page") }
                    FarmInlineReplySurface(state.value, "en",
                        onReveal = { state.value = state.value.copy(collapsed = false, unread = false) },
                        onHide = { state.value = state.value.copy(collapsed = true) },
                        onStop = {
                            stopClicks++
                            state.value = state.value.copy(phase = FarmInlinePhase.Stopped)
                        },
                        onClose = { state.value = FarmInlineReplyState() },
                        onFullChat = { fullThread = state.value.acceptedId },
                        onOpenDraft = {})
                }
            }
        }
        ui.onNodeWithTag("farm_inline_reply").assertExists()
        ui.onNodeWithText("Waiting for AI to start replying…").assertExists()
        ui.onNodeWithTag("farm_inline_live_text").assertDoesNotExist()
        ui.runOnIdle {
            state.value = state.value.showContent(FarmInlineContent("Question", "Real partial reply", true))
        }
        ui.onNodeWithTag("farm_inline_live_text").assertTextEquals("Real partial reply")
        ui.onNodeWithTag("farm_inline_stop").assertExists()
        ui.onNodeWithTag("underlying_action").performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, underlyingClicks) }
        ui.onNodeWithTag("farm_inline_hide").performClick()
        ui.onNodeWithTag("farm_inline_reply").assertDoesNotExist()
        ui.onNodeWithTag("farm_inline_bubble").assertExists()
        ui.runOnIdle {
            assertEquals(0, stopClicks)
            state.value = state.value.showContent(FarmInlineContent("Question", "Reply", false))
        }
        ui.onNodeWithTag("farm_inline_unread", useUnmergedTree = true).assertExists()
        ui.onNodeWithTag("farm_inline_bubble").performClick()
        ui.onNodeWithTag("farm_inline_open_chat").assertExists().performClick()
        ui.runOnIdle { assertEquals("same", fullThread) }
    }
}
