package com.ramagro.ai

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ramagro.ai.ui.components.BottomNavigationBar
import com.ramagro.ai.ui.screens.FarmAskFloatingButton
import com.ramagro.ai.ui.theme.RamAgroTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class FarmAskDockLayoutTest {
    @get:Rule val ui = createComposeRule()

    @Test fun measuredDockAtNarrowWidthAndLargeTextDoesNotCoverContentOrNavigation() {
        var opened = 0
        var lang by mutableStateOf("hi")
        ui.setContent {
            RamAgroTheme {
                val systemDensity = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(systemDensity.density, 2f)) {
                    Box(Modifier.widthIn(max = 320.dp).heightIn(max = 600.dp)) {
                        Scaffold(bottomBar = {
                            Column {
                                FarmAskFloatingButton(lang, "farms") { opened++ }
                                BottomNavigationBar("farms", lang, onNavigate = {}, onScan = {})
                            }
                        }) { padding ->
                            Box(Modifier.fillMaxSize().padding(padding).testTag("dock_test_content"))
                        }
                    }
                }
            }
        }
        val dock = ui.onNodeWithTag("farm_page_ask_ai_farms")
        dock.assertIsDisplayed().assertHasClickAction()
        ui.onNodeWithText("इस खेत के बारे में पूछें…").assertExists()
        val db = dock.getUnclippedBoundsInRoot()
        val cb = ui.onNodeWithTag("dock_test_content").getUnclippedBoundsInRoot()
        val nb = ui.onNodeWithTag("nav_home").getUnclippedBoundsInRoot()
        assertTrue(db.bottom.value - db.top.value >= 55.5f)
        assertTrue(cb.right.value - cb.left.value <= 320.5f)
        fun assertNoLabelClipping(labels: List<String>) {
            labels.forEach { label ->
                val node = ui.onNodeWithText(label, useUnmergedTree = true)
                node.assertIsDisplayed()
                val layouts = mutableListOf<TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action ->
                    assertTrue(action(layouts))
                }
                assertTrue("No text layout for $label", layouts.isNotEmpty())
                assertFalse("Navigation text clipped: $label", layouts.any { it.hasVisualOverflow })
            }
        }
        assertNoLabelClipping(listOf("होम", "रिपोर्ट", "स्कैन", "औज़ार", "प्रोफाइल"))
        ui.runOnIdle { lang = "en" }
        assertNoLabelClipping(listOf("Home", "Reports", "Scan", "Tools", "Profile"))
        assertTrue(cb.bottom.value <= db.top.value + 1f)
        assertTrue(db.bottom.value <= nb.top.value + 1f)
        ui.runOnIdle { assertEquals(0, opened) }
        dock.performClick()
        ui.runOnIdle { assertEquals(1, opened) }
    }
}
