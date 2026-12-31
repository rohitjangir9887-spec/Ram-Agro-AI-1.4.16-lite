package me.rerere.rikkahub.ui.components.chat

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import me.rerere.rikkahub.ui.context.LocalChatAnimationsEnabled
import me.rerere.rikkahub.ui.motion.LocalMotionPolicy

internal const val AGRO_ORBIT_PERIOD_MS = 7_200L
internal fun agroLogoOrbitAngle(elapsedMs: Long): Float =
    (elapsedMs.coerceAtLeast(0L) % AGRO_ORBIT_PERIOD_MS).toFloat() * 360f / AGRO_ORBIT_PERIOD_MS

/**
 * A small decorative halo around the existing stock app logo, not an avatar or a new button.
 * No bitmap allocations, external media, model/network requests, or continuously recomposed UI.
 */
@Composable
internal fun AgroLogoOrbit(visible: Boolean, modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val motion = visible && LocalChatAnimationsEnabled.current &&
        !LocalMotionPolicy.current.reduceMotion && ValueAnimator.areAnimatorsEnabled()
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lifecycle, motion) {
        if (motion) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val start = SystemClock.uptimeMillis()
            // A slowly moving highlight needs only ~16 updates/s, not a full-screen 60fps loop.
            while (ValueAnimator.areAnimatorsEnabled()) {
                angle.floatValue = agroLogoOrbitAngle(SystemClock.uptimeMillis() - start)
                delay(64)
            }
        }
    }
    Canvas(modifier) {
        if (size.minDimension <= 0f) return@Canvas
        val radius = size.minDimension / 2f - 2.4.dp.toPx()
        if (radius <= 0f) return@Canvas
        val topLeft = Offset(center.x - radius, center.y - radius)
        val bounds = Size(radius * 2f, radius * 2f)
        val track = Color(0xFF58BD77)
        val aqua = Color(0xFF55D4B4)
        drawCircle(track.copy(alpha = 0.30f), radius = radius, style = Stroke(0.75.dp.toPx()))
        // With reduced motion, only the quiet static track is shown.
        if (motion) {
            val head = angle.floatValue - 90f
            drawArc(track.copy(alpha = 0.14f), head - 82f, 82f, false, topLeft, bounds,
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            drawArc(track.copy(alpha = 0.70f), head - 76f, 55f, false, topLeft, bounds,
                style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
            drawArc(aqua.copy(alpha = 0.96f), head - 21f, 21f, false, topLeft, bounds,
                style = Stroke(1.45.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}
