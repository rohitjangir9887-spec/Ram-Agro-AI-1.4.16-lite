package com.ramagro.ai

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.ramagro.ai.ui.screens.ScannerScreen
import com.ramagro.ai.ui.theme.RamAgroTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Real scanner controls and EXIF-free staging; synthetic local photo, no key/provider/network. */
class FarmVisionConsentUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun directScanShowsDisclosureAndDispatchesOnlyAfterExplicitAiAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "farm-scan-staging").apply { mkdirs() }
        val image = File.createTempFile("consent-fixture-", ".jpg", directory)
        val calls = java.util.concurrent.CopyOnWriteArrayList<Pair<File, String>>()
        try {
            val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
            image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            bitmap.recycle()
            assertTrue(isReadableFarmPhoto(context, Uri.fromFile(image).toString()))
            ui.setContent {
                RamAgroTheme {
                    ScannerScreen(lang = "en", initialImagePath = Uri.fromFile(image).toString(),
                        nimKeySet = false, onClose = {}, onAnalyze = { _, _, _, _ -> fail("Offline guide dispatched") },
                        onShowToast = {}, onVisionDraft = { staged, request, _ ->
                            calls += staged to request
                            true
                        })
                }
            }
            val action = ui.onNodeWithTag("scanner_direct_ai_send")
            ui.onNodeWithTag("scanner_ai_disclosure").performScrollTo().assertIsDisplayed()
                .assertTextEquals("AI scan sends the selected photo to NVIDIA (GPS/EXIF removed). Only a public plant name is checked with GBIF and Wikimedia Commons for an optional public reference photo. Not a confirmed diagnosis.")
            ui.onNodeWithTag("farm_vision_consent").assertDoesNotExist()
            ui.onNodeWithText("AI photo review", substring = false).assertDoesNotExist()
            ui.runOnIdle { assertTrue(calls.isEmpty()) }
            ui.onNodeWithText("OCR", substring = false).performScrollTo().performClick()
            ui.runOnIdle { assertTrue(calls.isEmpty()) }
            ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("scanner_direct_ai_send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            action.performScrollTo().assertIsEnabled().performClick()
            ui.waitUntil(10_000) { calls.isNotEmpty() }
            ui.runOnIdle {
                assertEquals(1, calls.size)
                assertEquals("Read the text in this photo (OCR)", calls.single().second)
                assertTrue(calls.single().first.isFile)
                assertNotEquals(image.canonicalFile, calls.single().first.canonicalFile)
            }
            action.assertIsNotEnabled()
            ui.onNodeWithTag("farm_vision_consent").assertDoesNotExist()
        } finally {
            calls.forEach { it.first.delete() }
            image.delete()
        }
    }
    @Test fun unreadablePhotoDisablesAiAndOffersOfflineGuide() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "farm-scan-staging").apply { mkdirs() }
        val image = File.createTempFile("corrupt-fixture-", ".jpg", directory)
        image.writeText("not an image")
        try {
            val uri = Uri.fromFile(image).toString()
            assertNotNull(resolveLocalFarmPhoto(context, uri))
            assertFalse(isReadableFarmPhoto(context, uri))
            ui.setContent {
                RamAgroTheme {
                    ScannerScreen(lang = "en", initialImagePath = Uri.fromFile(image).toString(),
                        nimKeySet = false, onClose = {}, onAnalyze = { _, _, _, _ -> },
                        onShowToast = {}, onVisionDraft = { _, _, _ -> fail("Unreadable photo dispatched"); false })
                }
            }
            ui.waitUntil(10_000) {
                ui.onAllNodesWithTag("scanner_unavailable_photo", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithTag("scanner_unavailable_photo", useUnmergedTree = true)
                .performScrollTo().assertTextEquals("Photo unavailable").assertIsDisplayed()
            ui.onNodeWithTag("scanner_direct_ai_send").performScrollTo().assertIsNotEnabled()
            ui.onNodeWithText("Take or choose another photo").assertExists()
            ui.onNodeWithText("Offline symptom guide").performScrollTo().assertIsDisplayed()
        } finally { image.delete() }
    }
    @Test fun savedDraftOpensOnlyWhenResumeIsTapped() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, FarmVisionContract.STAGING_DIR).apply { mkdirs() }
        val image = File.createTempFile("review-", ".jpg", dir)
        val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        bitmap.recycle()
        val store = FarmPendingVisionStore(context)
        val resumed = java.util.concurrent.atomic.AtomicInteger()
        store.load()?.let { store.discard(it) }
        val draft = requireNotNull(store.save(image, FarmVisionContract.visibleRequest(true, true), FarmVisionSelection()))
        try {
            ui.setContent {
                RamAgroTheme {
                    ScannerScreen(lang = "en", nimKeySet = false, onClose = {},
                        onAnalyze = { _, _, _, _ -> fail("Unexpected offline dispatch") }, onShowToast = {},
                        onVisionDraft = { _, _, _ -> fail("Restored photo auto-dispatched"); false },
                        onResumeVisionDraft = { pending -> assertEquals(draft, pending); resumed.incrementAndGet(); true })
                }
            }
            ui.onNodeWithTag("scanner_resume_pending_photo").assertIsDisplayed()
            ui.runOnIdle { assertEquals(0, resumed.get()); assertEquals(draft, store.load()) }
            ui.onNodeWithTag("scanner_resume_pending_photo").performClick()
            ui.runOnIdle { assertEquals(1, resumed.get()); assertEquals(draft, store.load()) }
        } finally { store.discard(draft); image.delete() }
    }
}
