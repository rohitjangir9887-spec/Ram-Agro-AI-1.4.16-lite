package me.rerere.rikkahub.ui.components.richtext

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.onNodeWithText
import me.rerere.rikkahub.ui.components.chat.GroupedMessageBubble
import me.rerere.rikkahub.ui.components.chat.BubblePosition
import me.rerere.rikkahub.ui.components.chat.BubbleRole
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkdownTableResponsiveUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val left = "गेहूँ की फसल में सिंचाई के बाद मिट्टी की नमी जाँचें"
    private val right = "Inspect leaves for yellow rust and consult a local agriculture specialist"

    @Test fun hindiHeadingRetainsSpacesAndLightUserLinkHasContrast() {
        val heading = "गेहूँ की फसल की देखभाल"
        val url = "https://example.org/farm"
        rule.setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, primaryContainer = Color(0xFFE8E8E8), onPrimaryContainer = Color.Black)) {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    Box(Modifier.width(280.dp)) {
                        GroupedMessageBubble(BubblePosition.SINGLE, BubbleRole.USER) {
                            MarkdownBlock("## $heading\n\n$url")
                        }
                    }
                }
            }
        }
        rule.onNodeWithText(heading, useUnmergedTree = true).assertIsDisplayed()
        val link = rule.onNodeWithText(url, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        link.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
        val text = layouts.first().layoutInput.text
        assertTrue(text.spanStyles.any { it.item.color == Color.Black })
        assertTrue(text.getLinkAnnotations(0, text.length).isNotEmpty())
    }

    @Test fun longHindiAndLatinCellsWrapWithinNarrowBubble() {
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    Box(Modifier.width(280.dp)) {
                        MarkdownBlock("| फसल | सलाह |\n| --- | --- |\n| $left | $right |")
                    }
                }
            }
        }
        rule.waitForIdle()
        val viewport = rule.onNodeWithTag("markdown_table_scroll", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        for ((index, text) in listOf(left, right).withIndex()) {
            val cell = rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("markdown_table_body_0_$index")),
                useUnmergedTree = true)
            cell.assertIsDisplayed()
            val bounds = cell.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= viewport.left - 1f && bounds.right <= viewport.right + 1f)
            assertTrue(bounds.height > 20f)
        }
        rule.onNodeWithTag("markdown_table_scroll_hint", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun wideTableStacksEveryColumnOnSmallPhone() {
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    Box(Modifier.width(280.dp)) {
                        MarkdownBlock("| फसल | सलाह | निरीक्षण | संदर्भ |\n| --- | --- | --- | --- |\n| $left | $right | Check healthy leaves before treatment | अंतिम संदर्भ |")
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("markdown_table_stacked", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("markdown_table_scroll_hint", useUnmergedTree = true).assertDoesNotExist()
        rule.onNode(hasText("अंतिम संदर्भ") and hasAnyAncestor(hasTestTag("markdown_table_body_0_3")),
            useUnmergedTree = true).assertExists()
    }
}
