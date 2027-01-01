package com.ramagro.ai

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FarmPendingVisionStoreTest {
    @Test fun pendingPhotoSurvivesStoreRecreationAndRequiresAnExplicitClaim() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, FarmVisionContract.STAGING_DIR).apply { mkdirs() }
        val image = File.createTempFile("review-", ".jpg", dir)
        val second = File.createTempFile("review-", ".jpg", dir)
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        second.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        bitmap.recycle()
        var now = 1000L
        val request = FarmVisionContract.visibleRequest(true, true)
        try {
            val first = FarmPendingVisionStore(context) { now }
            first.load()?.let { first.discard(it) }
            val draft = requireNotNull(first.save(image, request, FarmVisionSelection("private text", "leaf", "disease")))
            val restored = FarmPendingVisionStore(context) { now }
            assertEquals(draft, restored.load())
            assertEquals("leaf", restored.load()?.selection?.part)
            assertNull(restored.load()?.selection?.crop)
            assertNull(restored.save(second, request, FarmVisionSelection()))
            assertTrue(image.isFile)
            assertEquals(draft, restored.claim(draft))
            assertNull(restored.claim(draft))
            assertNull(restored.load())
            assertTrue(image.isFile) // claimant owns deletion, not the next launch.
            assertTrue(restored.restoreUnsent(draft))
            assertEquals(draft, first.load())
            assertFalse(restored.restoreUnsent(draft))
            assertEquals(draft, first.claim(draft))
            val expiring = requireNotNull(restored.save(second, request, FarmVisionSelection()))
            now += FarmPendingVisionStore.MAX_AGE_MS
            assertNull(restored.load())
            assertFalse(expiring.file.exists())
            assertFalse(restored.restoreUnsent(draft))
        } finally { image.delete(); second.delete() }
    }
}
