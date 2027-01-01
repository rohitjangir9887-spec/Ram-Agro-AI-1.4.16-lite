package com.ramagro.ai

import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.ramagro.ai.ui.components.MascotFrames
import org.junit.Assert.*
import org.junit.Test

class FarmMascotAssetInstrumentedTest {
    private val resources get() = InstrumentationRegistry.getInstrumentation().targetContext.resources

    @Test fun packagedGesturesPlayToTheEndWithTransparency() {
        for ((id, count) in mapOf(
            R.drawable.farmer_omni_welcome to 85,
            R.drawable.farmer_omni_idle to 82,
            R.drawable.farmer_omni_tap to 90,
            R.drawable.farmer_omni_weather to 87,
        )) {
            val frames = MascotFrames(resources.openRawResource(id).use { it.readBytes() })
            val weather = id == R.drawable.farmer_omni_weather
            repeat(count) {
                val bitmap = requireNotNull(frames.next())
                assertEquals(if (weather) 360 else 320, bitmap.width)
                assertEquals(if (weather) 262 else 281, bitmap.height)
                assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
                assertTrue((bitmap.width / 4..bitmap.width * 3 / 4 step 8).any {
                    Color.alpha(bitmap.getPixel(it, bitmap.height / 2)) > 200
                })
                bitmap.recycle()
            }
            assertNull(frames.next())
        }
    }

    @Test fun weatherPlaybackCannotOverwriteAnAlreadyDisplayedFrame() {
        val bytes = resources.openRawResource(R.drawable.farmer_omni_weather).use { it.readBytes() }
        val frames = MascotFrames(bytes)
        val first = requireNotNull(frames.next())
        repeat(8) { requireNotNull(frames.next()).recycle() }
        assertFalse(first.isMutable)
        assertTrue(first.sameAs(requireNotNull(MascotFrames(bytes).next())))
        assertTrue(runCatching { MascotFrames(bytes.copyOf(bytes.size - 1)).next() }.isFailure)
    }
}
