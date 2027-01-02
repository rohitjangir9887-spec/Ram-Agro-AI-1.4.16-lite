package com.ramagro.ai
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class FarmLocalVisionInstrumentedTest {
    @Test fun realBundledRecognitionAndInvalidSource() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.filesDir,"upload").apply { mkdirs() }
        val image = File(dir,"crop-photo-${UUID.randomUUID()}.jpg")
        val bmp = Bitmap.createBitmap(1200,600,Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=120f; typeface=Typeface.DEFAULT }
            canvas.drawText("WHEAT 123",75f,200f,paint)
            canvas.drawText("नमस्ते",75f,420f,paint)
            image.outputStream().use { assertTrue(bmp.compress(Bitmap.CompressFormat.JPEG,95,it)) }
            val started = SystemClock.elapsedRealtime()
            val uri = android.net.Uri.fromFile(image).toString()
            val visual = FarmLocalVision.analyze(ctx, uri, "hi")
            assertEquals(FarmLocalVisionStatus.NotRequested,visual.ocrStatus)
            assertTrue(visual.ocrText.isEmpty())
            assertTrue(visual.labels.all { it.score in 0.6f..1f }); assertNotEquals(FarmLocalVisionStatus.Failed,visual.labelsStatus)
            val result = FarmLocalVision.analyze(ctx, uri, "hi", FarmLocalVisionMode.OcrOnly)
            Log.i("RamAgroVisionTest", "Synthetic visual then explicit bundled OCR elapsedMs=${SystemClock.elapsedRealtime()-started}")
            assertEquals(FarmLocalVisionStatus.Success,result.ocrStatus)
            assertTrue(result.ocrText.uppercase().contains("WHEAT")); assertTrue(result.ocrText.any { it in '\u0900'..'\u097f' })
            assertEquals(FarmLocalVisionStatus.NotRequested,result.labelsStatus)
            assertTrue(result.labels.isEmpty())
            val blocked = FarmLocalVision.analyze(ctx,"https://invalid.example/image.jpg","en")
            assertEquals(FarmLocalVisionStatus.NotRequested,blocked.ocrStatus); assertEquals(FarmLocalVisionStatus.Failed,blocked.labelsStatus)
            val blockedOcr = FarmLocalVision.analyze(ctx,"https://invalid.example/image.jpg","en",FarmLocalVisionMode.OcrOnly)
            assertEquals(FarmLocalVisionStatus.Failed,blockedOcr.ocrStatus); assertEquals(FarmLocalVisionStatus.NotRequested,blockedOcr.labelsStatus)
        } finally { bmp.recycle(); image.delete() }
    }
}
