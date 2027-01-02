package me.rerere.rikkahub.ui.components.chat

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.ByteArrayOutputStream
import me.rerere.rikkahub.data.ai.FarmPublicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "en-rUS-w360dp-h900dp-xhdpi")
class FarmPublicReferenceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun localLabelsDoNotSelectAnyTaxonByDefault() {
        compose.setContent { MaterialTheme { PublicTaxonReferencePicker(false) } }
        compose.onNodeWithTag("reference_taxon_picker").assertExists()
        compose.onNodeWithTag("public_reference_lookup").assertDoesNotExist()
        compose.onNodeWithTag("public_reference_carousel").assertDoesNotExist()
    }

    @Test fun explicitTapShowsSwipeableAttributedResultsWithoutRealNetwork() {
        val name = "Cynodon dactylon"
        val bytes = ByteArrayOutputStream().use { stream ->
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) }
            finally { bitmap.recycle() }
            stream.toByteArray()
        }
        val fixtures = (1..3).map { i ->
            val photo = FarmPublicReference.PublicPhoto("https://upload.wikimedia.org/wikipedia/commons/fixture$i.png",
                "https://commons.wikimedia.org/wiki/File:Fixture$i.png", "Fixture photographer", "CC BY 4.0",
                title = "$name fixture $i")
            FarmPublicReference.LoadedPhoto(photo, bytes)
        }
        var calls = 0
        compose.setContent { MaterialTheme {
            ConfirmedTaxonReference(name, false) { requested, cap ->
                calls++
                assertEquals(name, requested)
                assertTrue(cap in 3..6)
                FarmPublicReference.Overview(name, "123", fixtures)
            }
        } }
        compose.runOnIdle { assertEquals(0, calls) }
        compose.onNodeWithTag("public_reference_carousel").assertDoesNotExist()
        compose.onNodeWithTag("public_reference_lookup").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, calls) }
        compose.onNodeWithTag("public_reference_carousel").assertExists()
        compose.onNodeWithText("$name fixture 1").assertExists()
        compose.onNodeWithTag("public_reference_carousel").performScrollToIndex(2)
        compose.onNodeWithText("$name fixture 3").assertExists()
        compose.onAllNodesWithText("Wikimedia Commons source").onFirst().assertExists()
    }

    @Test fun noMatchesIsAnHonestEmptyState() {
        compose.setContent { MaterialTheme {
            ConfirmedTaxonReference("Aloe vera", false) { name, _ -> FarmPublicReference.Overview(name, null, emptyList()) }
        } }
        compose.onNodeWithTag("public_reference_lookup").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("public_reference_empty").assertTextContains("No verified licensed reference photos found.")
        compose.onNodeWithTag("public_reference_carousel").assertDoesNotExist()
    }

    @Test fun hindiAliasesDoNotSendGenericOrAmbiguousCues() {
        assertEquals("Cynodon dactylon", pictureTopic("यह दूब घास हो सकती है।"))
        assertNull(pictureTopic("घास"))
        assertNull(pictureTopic("Bermuda grass and rice"))
        assertEquals(listOf("Cynodon dactylon", "Oryza sativa"), pictureTopics("Bermuda grass and rice"))
        assertTrue(pictureTopics("private chat GPS 27.123 and grass").isEmpty())
        assertTrue(referenceLabel("Cynodon dactylon", true).contains("दूब"))
        assertEquals("Unknown", referenceLabel("Unknown", true))
    }
}
