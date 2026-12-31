package me.rerere.rikkahub.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.components.richtext.ZoomableAsyncImage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.concurrent.atomic.AtomicInteger

class ZoomableInlinePhotoUiTest {
    @get:Rule val ui = createComposeRule()

    // A valid large common PNG text chunk ensures distinct photos share the old 200-char key.
    private fun photo(color: Int): String {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val png = ByteArrayOutputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            it.toByteArray()
        }
        bitmap.recycle()
        val type = "tEXt".toByteArray(Charsets.US_ASCII)
        val data = ("Comment" + '\u0000' + "x".repeat(256)).toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply { update(type); update(data) }
        val withComment = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.write(png, 0, 33) // PNG signature and complete IHDR
                out.writeInt(data.size)
                out.write(type)
                out.write(data)
                out.writeInt(crc.value.toInt())
                out.write(png, 33, png.size - 33)
            }
            buffer.toByteArray()
        }
        return "data:image/png;base64," + Base64.encodeToString(withComment, Base64.NO_WRAP)
    }

    @Test fun sharedPrefixDoesNotReuseAnotherPhotoAndCorruptImageShowsError() {
        val first = photo(Color.RED)
        val second = photo(Color.BLUE)
        assertEquals(first.take(200), second.take(200))
        assertNotEquals(first, second)
        val source = mutableStateOf(first)
        val successes = AtomicInteger()
        ui.setContent {
            MaterialTheme {
                ZoomableAsyncImage(model = source.value, contentDescription = "Test photo",
                    modifier = Modifier.size(120.dp).testTag("inline_test_photo"),
                    onSuccess = { successes.incrementAndGet() })
            }
        }
        ui.waitUntil(10_000) { successes.get() >= 1 }
        val initial = ui.onNodeWithTag("inline_test_photo").captureToImage()
        val red = initial.toPixelMap()[initial.width / 2, initial.height / 2]
        assertTrue(red.red > .8f && red.blue < .2f)
        val before = successes.get()
        ui.runOnIdle { source.value = second }
        ui.waitUntil(10_000) { successes.get() > before }
        val changed = ui.onNodeWithTag("inline_test_photo").captureToImage()
        val blue = changed.toPixelMap()[changed.width / 2, changed.height / 2]
        assertTrue(blue.blue > .8f && blue.red < .2f)
        ui.runOnIdle { source.value = "data:image/png;base64,YmFk" }
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.chat_image_unavailable)
        ui.waitUntil(10_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(label).assertIsDisplayed()
    }
}
