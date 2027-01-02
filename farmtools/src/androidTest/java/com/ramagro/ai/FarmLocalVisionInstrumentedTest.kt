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
            val result = FarmLocalVision.analyze(ctx,android.net.Uri.fromFile(image).toString(),"hi")
            Log.i("RamAgroVisionTest", "Synthetic bundled OCR/label elapsedMs=${SystemClock.elapsedRealtime()-started}")
            assertEquals(FarmLocalVisionStatus.Success,result.ocrStatus)
            assertTrue(result.ocrText.uppercase().contains("WHEAT")); assertTrue(result.ocrText.any { it in '\u0900'..'\u097f' })
            assertTrue(result.labels.all { it.score in 0.6f..1f }); assertNotEquals(FarmLocalVisionStatus.Failed,result.labelsStatus)
            val blocked = FarmLocalVision.analyze(ctx,"https://invalid.example/image.jpg","en")
            assertEquals(FarmLocalVisionStatus.Failed,blocked.ocrStatus); assertEquals(FarmLocalVisionStatus.Failed,blocked.labelsStatus)
        } finally { bmp.recycle(); image.delete() }
    }
}
