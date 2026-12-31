package com.ramagro.ai

import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlinx.coroutines.*

class FarmVisionPhotoInstrumentedTest {
    @Test fun selectedJpegIsReencodedWithoutGpsAndOriginalIsUntouched() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, "farm-scan-staging").apply { mkdirs() }
        val original = File.createTempFile("original-", ".jpg", dir)
        var output: File? = null
        try {
            val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
            original.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }; bitmap.recycle()
            ExifInterface(original.path).apply {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "27/1,30/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "75/1,0/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E"); saveAttributes()
            }
            val old = original.readBytes()
            output = prepareFarmVisionPhoto(ctx, Uri.fromFile(original).toString())
            assertTrue(output.length() in 1..FarmVisionContract.MAX_PHOTO_BYTES)
            assertTrue(output.parentFile?.name == FarmVisionContract.STAGING_DIR)
            val exif = ExifInterface(output.path)
            assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)); assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
            assertArrayEquals(old, original.readBytes())
        } finally { output?.delete(); original.delete() }
    }
    @Test fun remoteOrArbitraryFilesAreRejectedWithoutFetching() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(runCatching { prepareFarmVisionPhoto(ctx, "https://example.invalid/secret.jpg") }.isFailure)
        assertTrue(runCatching { prepareFarmVisionPhoto(ctx, "file:///data/local/tmp/untrusted.jpg") }.isFailure)
    }

    @Test fun durableReportPhotoSurvivesSourceDeletionAndOnlyOwnedCopyCanBeRemoved() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, "farm-scan-staging").apply { mkdirs() }
        val source = File.createTempFile("test-report-", ".jpg", dir)
        var retained = ""
        try {
            val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            source.outputStream().use { assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG, 90, it)) }; bmp.recycle()
            ExifInterface(source.path).apply {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "27/1,30/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "75/1,0/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E"); saveAttributes()
            }
            retained = persistOwnedReportPhoto(ctx, Uri.fromFile(source).toString())
            val copy = resolveLocalFarmPhoto(ctx, retained) as File
            assertEquals(File(ctx.filesDir, "farm-scans").canonicalFile, copy.canonicalFile.parentFile)
            assertTrue(copy.name.startsWith("report-")); assertTrue(copy.length() > 0)
            assertNull(ExifInterface(copy.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            assertNull(ExifInterface(copy.path).getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
            assertFalse(deleteOwnedReportPhoto(ctx, Uri.fromFile(source).toString())); assertTrue(source.exists())
            assertTrue(source.delete()); assertTrue((resolveLocalFarmPhoto(ctx, retained) as File).exists())
            assertFalse(deleteOwnedReportPhoto(ctx, "https://example.invalid/secret.jpg"))
            assertTrue(deleteOwnedReportPhoto(ctx, retained)); assertFalse(copy.exists())
        } finally { if (retained.isNotBlank()) deleteOwnedReportPhoto(ctx, retained); source.delete() }
    }

    @Test fun cancelledSaveRemovesOnlyUnreferencedCopy() = runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(ctx.cacheDir,"farm-scan-staging").apply { mkdirs() }
        val source=File.createTempFile("cancel-report-",".jpg",dir)
        val created=mutableListOf<String>()
        try {
            val b=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
            source.outputStream().use { assertTrue(b.compress(Bitmap.CompressFormat.JPEG,90,it)) }; b.recycle()
            for (referenced in listOf(false,true)) {
                val ready=CompletableDeferred<String>()
                val job=launch {
                    withOwnedReportPhoto<Unit>(ctx,Uri.fromFile(source).toString(),{ referenced }) { path ->
                        ready.complete(path); awaitCancellation()
                    }
                }
                val path=withTimeout(10_000L){ready.await()}; created += path
                assertNotNull(resolveLocalFarmPhoto(ctx,path)); job.cancelAndJoin()
                assertEquals(referenced,resolveLocalFarmPhoto(ctx,path)!=null)
            }
            assertTrue(source.exists())
        } finally { created.forEach { deleteOwnedReportPhoto(ctx,it) }; source.delete() }; Unit
    }
}
