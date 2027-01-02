package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
class SmartScanPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun longOcrDoesNotFillChatUntilExplicitlyOpened() {
        val raw = "Detected text fixture. ".repeat(200)
        compose.setContent { MaterialTheme { Column { SmartScanOcrEvidence(raw, true) } } }
        compose.onNodeWithTag("smart_scan_ocr_count").assertExists()
        compose.onNodeWithTag("smart_scan_ocr_expand").assertExists()
        compose.onNodeWithTag("smart_scan_ocr_plain").assertDoesNotExist()
        compose.onNodeWithTag("smart_scan_ocr_expand").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("smart_scan_ocr_plain").assertTextContains("Detected text fixture.", substring = true)
        compose.onNodeWithTag("smart_scan_ocr_close").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("smart_scan_ocr_plain").assertDoesNotExist()
    }

    @Test fun emptyOcrDoesNotShowMeaninglessExpansion() {
        compose.setContent { MaterialTheme { Column { SmartScanOcrEvidence("", true) } } }
        compose.onNodeWithText("No readable text found.").assertExists()
        compose.onNodeWithTag("smart_scan_ocr_expand").assertDoesNotExist()
    }

    @Test fun normalScanShowsSeparateOcrActionAndNeverStartsItOnComposition() {
        var requests = 0
        compose.setContent { MaterialTheme { Column {
            SmartScanOcrAction("NotRequested", true, true, onRequest = { requests++ }, onCancel = {})
        } } }
        compose.waitForIdle()
        compose.runOnIdle { org.junit.Assert.assertEquals(0, requests) }
        compose.onNodeWithTag("smart_scan_ocr_plain").assertDoesNotExist()
        compose.onNodeWithTag("smart_scan_ocr_request").performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(1, requests) }
    }
}
