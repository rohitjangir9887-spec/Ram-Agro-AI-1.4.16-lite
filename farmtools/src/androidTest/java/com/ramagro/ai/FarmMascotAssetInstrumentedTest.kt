package com.ramagro.ai

import android.graphics.Color
import android.graphics.ImageDecoder
import androidx.test.platform.app.InstrumentationRegistry
import com.ramagro.ai.ui.components.decodeFarmMascot
import org.junit.Assert.*
import org.junit.Test

class FarmMascotAssetInstrumentedTest {
    @Test fun actualPackagedWebpsDecodeAsFiniteTransparentAnimations() {
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val expected = mapOf(
            R.drawable.farmer_omni_welcome to (320 to 281),
            R.drawable.farmer_omni_idle to (320 to 281),
            R.drawable.farmer_omni_tap to (320 to 281),
            R.drawable.farmer_omni_weather to (360 to 262),
        )
        for ((id, dimensions) in expected) {
            val drawable = requireNotNull(decodeFarmMascot(res, id))
            assertEquals(0, drawable.repeatCount)
            assertFalse(drawable.isRunning)
            assertEquals(dimensions.first, drawable.intrinsicWidth)
            assertEquals(dimensions.second, drawable.intrinsicHeight)
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(res, id)) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
            assertTrue((bitmap.width / 4..bitmap.width * 3 / 4 step 8).any {
                Color.alpha(bitmap.getPixel(it, bitmap.height / 2)) > 200
            })
            bitmap.recycle()
        }
    }
}
