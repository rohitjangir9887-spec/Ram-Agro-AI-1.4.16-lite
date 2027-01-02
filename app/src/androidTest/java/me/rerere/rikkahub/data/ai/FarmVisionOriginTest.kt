package me.rerere.rikkahub.data.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import me.rerere.common.platform.android.AndroidPlatformMediaEncoder
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.repository.ChatAttachmentRepository
import org.koin.mp.KoinPlatform.getKoin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.ByteArrayInputStream

class FarmVisionOriginTest {
    @Test fun rememberedOwnedAttachmentIsRecognizedWithoutPromptText() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val upload = File(context.filesDir, "upload").apply { mkdirs() }
        // Simulate deduplication to an existing owned image with an unrelated file name.
        val photo = File.createTempFile("origin-fixture-", ".jpg", upload)
        val ordinary = File.createTempFile("ordinary-fixture-", ".jpg", upload)
        val external = File.createTempFile("origin-fixture-", ".jpg", context.cacheDir)
        try {
            java.nio.file.Files.write(photo.toPath(), "fixture".toByteArray(java.nio.charset.StandardCharsets.UTF_8))
            val uri = Uri.fromFile(photo)
            assertFalse(FarmVisionOrigin.isReviewed(context, uri.toString()))
            FarmVisionOrigin.remember(context, uri)
            assertTrue(FarmVisionOrigin.isReviewed(context, uri.toString()))
            val scanA = java.util.UUID.randomUUID().toString()
            val scanB = java.util.UUID.randomUUID().toString()
            val ordinaryUri = Uri.fromFile(ordinary).toString()
            assertTrue(FarmVisionOrigin.localScanOwners(context, ordinaryUri).isEmpty())
            FarmVisionOrigin.rememberLocalScan(context, uri, scanA)
            assertEquals(java.util.Collections.singleton(scanA), FarmVisionOrigin.localScanOwners(context, uri.toString()))
            FarmVisionOrigin.rememberLocalScan(context, uri, scanB)
            FarmVisionOrigin.rememberLocalScan(context, uri, scanA)
            val expectedOwners = java.util.HashSet<String>()
            expectedOwners.add(scanA)
            expectedOwners.add(scanB)
            assertEquals(expectedOwners, FarmVisionOrigin.localScanOwners(context, uri.toString()))
            assertTrue(FarmVisionOrigin.localScanOwners(context, ordinaryUri).isEmpty())
            assertFalse(FarmVisionOrigin.isReviewed(context, Uri.fromFile(ordinary).toString()))
            assertFalse(FarmVisionOrigin.isReviewed(context, Uri.fromFile(external).toString()))
            assertFalse(FarmVisionOrigin.isReviewed(context, "https://example.invalid/photo.jpg"))
            assertTrue(runCatching { FarmVisionOrigin.remember(context, Uri.fromFile(external)) }.isFailure)
        } finally {
            photo.delete()
            ordinary.delete()
            external.delete()
        }
    }

    // Use a real sanitized JPEG fixture and the same Room-backed import and encoder as the host.
    @Test fun importedPhotoSurvivesCacheDeletionAndEncodesActualOwnedPixels() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val koin = getKoin()
        koin.get<SettingsStore>().settingsFlow.first { !it.init }
        val repository = koin.get<ChatAttachmentRepository>()
        val stage = File.createTempFile("review-", ".jpg", context.cacheDir)
        var importedUri: Uri? = null
        try {
            val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(System.nanoTime().toInt() or 0xff000000.toInt())
                stage.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 87, it)) }
            } finally { bitmap.recycle() }
            val imported = checkNotNull(repository.importChatFile(Uri.fromFile(stage), "crop-photo.jpg", "image/jpeg"))
            importedUri = imported.uri
            val owned = File(checkNotNull(imported.uri.path))
            assertEquals(File(context.filesDir, "upload").canonicalFile, owned.canonicalFile.parentFile)
            assertTrue(owned.isFile)
            FarmVisionOrigin.remember(context, imported.uri)
            // Host deletes its staging input. Recreate the URI and the Android encoder afterwards.
            assertTrue(stage.delete())
            val restoredUri = Uri.parse(imported.uri.toString()).toString()
            assertTrue(FarmVisionOrigin.isReviewed(context, restoredUri))
            val original = owned.readBytes()
            val encoded = AndroidPlatformMediaEncoder().encodeImage(restoredUri, true).getOrThrow()
            assertTrue(encoded.startsWith("data:image/jpeg;base64,"))
            val bytes = Base64.decode(encoded.substring("data:image/jpeg;base64,".length), Base64.DEFAULT)
            val expected = checkNotNull(BitmapFactory.decodeFile(owned.path))
            val actual = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            try {
                assertEquals(expected.width, actual.width)
                assertEquals(expected.height, actual.height)
                for (channel in listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)) {
                    assertTrue(kotlin.math.abs(channel(expected.getPixel(0, 0)) - channel(actual.getPixel(0, 0))) <= 12)
                }
            } finally { expected.recycle(); actual.recycle() }
            assertArrayEquals(original, owned.readBytes())
            val sentExif = ExifInterface(ByteArrayInputStream(bytes))
            assertNull(sentExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            assertNull(sentExif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
            val exif = ExifInterface(owned.path)
            assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
        } finally {
            stage.delete()
            importedUri?.let { uri ->
                repository.getUsageSnapshot().firstOrNull { it.uri == uri.toString() }?.let {
                    repository.deleteAttachment(it.id)
                }
            }
        }
    }

    @Test fun ordinaryLocalAndInlineJpegStripGpsAndRotateWithoutChangingOriginal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val photo = File.createTempFile("private-origin-", ".jpg", context.cacheDir)
        val bad = File.createTempFile("bad-image-", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.BLUE)
                for (y in 0 until bitmap.height) for (x in 0 until 60) bitmap.setPixel(x, y, Color.RED)
                photo.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)) }
            } finally { bitmap.recycle() }
            ExifInterface(photo.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "27/1,30/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "75/1,0/1,0/1")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
                setAttribute(ExifInterface.TAG_USER_COMMENT, "private metadata fixture")
                saveAttributes()
            }
            val original = photo.readBytes()
            assertTrue(ExifInterface(photo.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null)
            val encoder = AndroidPlatformMediaEncoder()
            for (input in listOf(Uri.fromFile(photo).toString(), "data:image/jpeg;base64," + Base64.encodeToString(original, Base64.NO_WRAP))) {
                val output = encoder.encodeImage(input, true).getOrThrow()
                assertTrue(output.startsWith("data:image/jpeg;base64,"))
                val bytes = Base64.decode(output.substring("data:image/jpeg;base64,".length), Base64.DEFAULT)
                val exif = ExifInterface(ByteArrayInputStream(bytes))
                assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
                assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))
                assertNull(exif.getAttribute(ExifInterface.TAG_USER_COMMENT))
                val pixels = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                try {
                    assertEquals(80, pixels.width)
                    assertEquals(120, pixels.height)
                    assertTrue(Color.red(pixels.getPixel(40, 20)) > 180)
                    assertTrue(Color.blue(pixels.getPixel(40, 100)) > 180)
                } finally { pixels.recycle() }
            }
            assertArrayEquals(original, photo.readBytes())
            java.nio.file.Files.write(bad.toPath(), "not a photo".toByteArray(java.nio.charset.StandardCharsets.UTF_8))
            assertTrue(encoder.encodeImage(Uri.fromFile(bad).toString(), true).isFailure)
            assertTrue(encoder.encodeImage("data:image/jpeg;base64,bm90IGFuIGltYWdl", true).isFailure)
        } finally { photo.delete(); bad.delete() }
    }

}
