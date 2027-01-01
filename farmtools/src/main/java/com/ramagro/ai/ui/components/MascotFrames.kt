package com.ramagro.ai.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect

/**
 * Only for our four bundled clips. Each frame replaces its rectangle without blending
 * and may clear it before the next frame. Wrap the original ALPH + VP8
 * payload as a still WebP so Android never starts an animated drawable or render thread.
 * Reject different encodings rather than displaying incomplete frames.
 */
internal class MascotFrames(private val bytes: ByteArray) {
    private fun uint(at: Int, count: Int = 3): Int {
        var result = 0
        for (i in 0 until count) result = result or ((bytes[at + i].toInt() and 255) shl (8 * i))
        return result
    }

    private fun tag(at: Int) = String(bytes, at, 4, Charsets.US_ASCII)
    private val width = uint(24) + 1
    private val height = uint(27) + 1
    private var offset = 30
    private val canvasBitmap by lazy { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    private val canvas by lazy { Canvas(canvasBitmap) }
    private val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    private val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }

    init {
        require(tag(0) == "RIFF" && tag(8) == "WEBP" && tag(12) == "VP8X")
        require(uint(4, 4) == bytes.size - 8 && uint(16, 4) == 10)
        require(width in 1..512 && height in 1..512)
    }

    fun next(): Bitmap? {
        while (offset < bytes.size) {
            val chunk = offset
            val size = uint(chunk + 4, 4)
            require(size in 0..(bytes.size - chunk - 8))
            offset += 8 + size + size % 2
            if (tag(chunk) == "ANIM") continue
            require(tag(chunk) == "ANMF" && size >= 24)
            val start = chunk + 8
            val x = uint(start) * 2
            val y = uint(start + 3) * 2
            val w = uint(start + 6) + 1
            val h = uint(start + 9) + 1
            require(x + w <= width && y + h <= height)
            require(uint(start + 12) == FRAME_MS && uint(start + 15, 1) in 2..3)
            require(tag(start + 16) == "ALPH")

            val still = ByteArray(30 + size - 16)
            bytes.copyInto(still, 0, 0, 30)
            fun put(at: Int, value: Int, count: Int) {
                repeat(count) { still[at + it] = (value ushr (it * 8)).toByte() }
            }
            put(4, still.size - 8, 4)
            put(20, 0x10, 4) // alpha, no animation
            put(24, w - 1, 3)
            put(27, h - 1, 3)
            bytes.copyInto(still, 30, start + 16, start + size)
            val part = requireNotNull(BitmapFactory.decodeByteArray(still, 0, still.size))
            try {
                require(part.width == w && part.height == h)
                val rect = Rect(x, y, x + w, y + h)
                canvas.drawBitmap(part, null, rect, replace)
                // Published frames are immutable. Never reuse a bitmap still owned by Compose.
                val frame = requireNotNull(canvasBitmap.copy(Bitmap.Config.ARGB_8888, false))
                if (uint(start + 15, 1) == 3) canvas.drawRect(rect, erase)
                return frame
            } finally {
                part.recycle()
            }
        }
        return null
    }

    companion object {
        const val FRAME_MS = 100
    }
}
