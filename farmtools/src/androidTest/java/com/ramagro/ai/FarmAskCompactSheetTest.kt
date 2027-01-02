package com.ramagro.ai

import androidx.compose.ui.test.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.junit4.createComposeRule
import com.ramagro.ai.ui.screens.FarmAskAiReview
import com.ramagro.ai.ui.theme.RamAgroTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FarmAskCompactSheetTest {
    @get:Rule val ui = createComposeRule()

    @Test fun questionOnlyDoesNotIncludeAvailablePrivateSummaryOrRequireExtraReview() {
        val opened = mutableListOf<String>()
        ui.setContent {
            RamAgroTheme {
                FarmAskAiReview("en", null, null, "Local farm summary: private example",
                    initialQuestion = "What should I plant?", onDismiss = {}, onOpenDraft = { opened += it })
            }
        }
        ui.onNodeWithTag("farm_ai_context_farms").assertDoesNotExist()
        ui.onNodeWithTag("farm_ai_open_draft").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("What should I plant?"), opened) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun multilinePageTopicCanBeExtendedAtDocumentEndWithoutDroppingContext() {
        val asked = mutableListOf<String>()
        val topic = "Farm tool.\nFor my next field operation."
        val marker = " FarmDraftSmoke1414"
        ui.setContent {
            RamAgroTheme {
                FarmAskAiReview("en", null, null, "Local farm summary: must stay private",
                    initialQuestion = topic, onDismiss = {},
                    onOpenDraft = { fail("Explicit inline Ask should use its question callback") },
                    onAskQuestion = { asked += it }, inlineReply = true)
            }
        }
        val editor = ui.onNodeWithTag("farm_ai_question")
        editor.performClick().performTextInputSelection(TextRange(0))
        // End alone stops at the first line (the release smoke regression).
        editor.performKeyInput { pressKey(Key.MoveEnd) }
        editor.assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.TextSelectionRange,
            TextRange(topic.indexOf('\n'))))
        // The real editable node exposes SetSelection. Move to the complete
        // document end, not a wrapped-line end; assert exact cursor before typing.
        editor.performTextInputSelection(TextRange(topic.length))
        editor.assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.TextSelectionRange,
            TextRange(topic.length)))
        editor.performTextInput(marker)
        editor.assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.EditableText,
            AnnotatedString(topic + marker)))
        ui.runOnIdle { assertTrue(asked.isEmpty()) }
        ui.onNodeWithTag("farm_ai_open_draft").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(topic + marker), asked) }
    }

    @Test fun selectedSummaryMustBePreviewedBeforeItCanOpen() {
        val opened = mutableListOf<String>()
        ui.setContent {
            RamAgroTheme {
                FarmAskAiReview("en", null, null, "Local farm summary: example",
                    initialQuestion = "What should I plant?", onDismiss = {}, onOpenDraft = { opened += it },
                    onAskQuestion = { fail("Selected private summary must remain an explicitly reviewed draft") },
                    inlineReply = true)
            }
        }
        ui.onNodeWithTag("farm_ai_add_context").performClick()
        ui.onNodeWithTag("farm_ai_context_farms").performClick()
        ui.runOnIdle { assertTrue(opened.isEmpty()) }
        ui.onNodeWithTag("farm_ai_review").performScrollTo().performClick()
        ui.onNodeWithTag("farm_ai_exact_preview").assertExists()
        ui.runOnIdle { assertTrue(opened.isEmpty()) }
        ui.onNodeWithTag("farm_ai_open_draft").performScrollTo().performClick()
        ui.runOnIdle { assertTrue(opened.single().contains("Local farm summary: example")) }
    }

    @Test fun explicitlyAskingAQuestionCallsOnlyDirectCallbackWithoutPrivateData() {
        val asked = mutableListOf<String>()
        val drafts = mutableListOf<String>()
        ui.setContent {
            RamAgroTheme {
                FarmAskAiReview("en", "Public town weather: hidden", null, "Local farm summary: hidden",
                    initialQuestion = "What should I plant?", onDismiss = {},
                    onOpenDraft = { drafts += it }, onAskQuestion = { asked += it }, inlineReply = true)
            }
        }
        ui.onNodeWithTag("farm_ai_chat_container").assertExists()
        ui.onNodeWithTag("farm_ai_chat_composer").assertExists()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.onNodeWithText("Ask here").assertExists()
        ui.runOnIdle { assertTrue(asked.isEmpty() && drafts.isEmpty()) }
        ui.onNodeWithTag("farm_ai_open_draft").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf("What should I plant?"), asked)
            assertTrue(drafts.isEmpty())
        }
    }
}
