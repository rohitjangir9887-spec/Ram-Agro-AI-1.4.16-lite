package me.rerere.rikkahub.ui.components.ai

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AttachmentScannerShortcutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scannerLaunchIsExplicitAndSingleCallback() {
        var opened = 0
        compose.setContent { MaterialTheme { AttachmentScannerShortcut { opened++ } } }
        compose.runOnIdle { assertEquals(0, opened) }
        compose.onNodeWithTag("attachment_scan_field").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
