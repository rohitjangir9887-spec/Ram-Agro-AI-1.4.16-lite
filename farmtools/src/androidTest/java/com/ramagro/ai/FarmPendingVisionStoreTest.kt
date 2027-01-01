package com.ramagro.ai

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FarmPendingVisionStoreTest {
    @Test fun cancelledReservationPreservesDraftAndStableIdUntilVerifiedReceipt() {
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
        val first = FarmPendingVisionStore(context) { now }
        var lease: FarmPendingVisionReservation? = null
        try {
            first.load()?.let { first.discard(it) }
            val draft = requireNotNull(first.save(image, request, FarmVisionSelection("private text", "leaf", "disease")))
            val restored = FarmPendingVisionStore(context) { now }
            assertEquals(draft, restored.load())
            assertEquals("leaf", restored.load()?.selection?.part)
            assertNull(restored.load()?.selection?.crop)
            assertNull(restored.save(second, request, FarmVisionSelection()))

            val abandoned = requireNotNull(first.reserve(draft))
            lease = abandoned
            assertNull(restored.reserve(draft))
            assertFalse(restored.discard(draft))
            assertEquals(draft, restored.load())
            assertTrue(image.isFile)
            // Simulate a cancelled import or failed DB write; no receipt, no consume.
            first.release(abandoned)
            lease = null
            val recreated = FarmPendingVisionStore(context) { now }
            assertEquals(draft.requestId, recreated.load()?.requestId)
            val retry = requireNotNull(recreated.reserve(draft))
            lease = retry
            first.release(abandoned) // stale owner must not release this newer reservation
            assertNull(first.reserve(draft))
            assertFalse(first.commitAccepted(abandoned))
            assertTrue(recreated.commitAccepted(retry))
            recreated.release(retry)
            lease = null
            assertNull(recreated.load())
            assertFalse(image.exists())
            assertFalse(recreated.commitAccepted(retry))

            val expiring = requireNotNull(restored.save(second, request, FarmVisionSelection()))
            now += FarmPendingVisionStore.MAX_AGE_MS
            assertNull(restored.load())
            assertFalse(expiring.file.exists())
        } finally {
            lease?.let(first::release)
            first.load()?.let { first.discard(it) }
            image.delete(); second.delete()
        }
    }

    @Test fun legacyDraftMigrationPersistsOneRequestIdentifierWithoutSending() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("farm_pending_vision_v1", android.content.Context.MODE_PRIVATE)
        val dir = File(context.cacheDir, FarmVisionContract.STAGING_DIR).apply { mkdirs() }
        val image = File.createTempFile("review-", ".jpg", dir)
        image.writeBytes(byteArrayOf(1, 2, 3))
        val store = FarmPendingVisionStore(context) { 1000L }
        try {
            store.load()?.let { store.discard(it) }
            requireNotNull(store.save(image, FarmVisionContract.visibleRequest(true, true), FarmVisionSelection()))
            assertTrue(prefs.edit().remove("request_id").commit())
            val migrated = requireNotNull(store.load())
            assertEquals(migrated.requestId, java.util.UUID.fromString(migrated.requestId).toString())
            assertEquals(migrated, FarmPendingVisionStore(context) { 1000L }.load())
            assertTrue(image.isFile)
            assertTrue(store.discard(migrated))
        } finally {
            store.load()?.let { store.discard(it) }
            image.delete()
        }
    }
}
