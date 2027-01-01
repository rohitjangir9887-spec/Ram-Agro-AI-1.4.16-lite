package me.rerere.rikkahub.ui.pages.weather

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ramagro.ai.ui.components.rememberFarmMascotPowerSaverActive
import me.rerere.rikkahub.ui.context.LocalChatAnimationsEnabled
import me.rerere.rikkahub.ui.motion.LocalMotionPolicy
import me.rerere.rikkahub.weather.WeatherKind
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Decorative native Canvas artwork for Weather, not photographs of the selected area or
 * measurement/condition data. Condition and units are displayed independently by the caller.
 * No bitmap decoder, network lookup, added permissions, media player, or audio.
 */
@Composable
internal fun WeatherVisualIcon(
    kind: WeatherKind?,
    isDay: Boolean?,
    modifier: Modifier = Modifier,
    animated: Boolean = false,
) {
    val tint = muted
    // Static by default: hourly/daily/weather tables do not start animation effects.
    if (!animated || LocalInspectionMode.current || kind == null || kind == WeatherKind.Unknown) {
        Canvas(modifier) { unitArtwork { conditionArt(kind, isDay, tint, 0f) } }
        return
    }
    var visible by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val powerSaver = rememberFarmMascotPowerSaverActive()
    val appMotionEnabled = LocalChatAnimationsEnabled.current
    val reduceMotion = LocalMotionPolicy.current.reduceMotion
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val allowed = weatherVisualMotionAllowed(
        visible = visible, resumed = resumed, windowFocused = windowFocused,
        appMotionEnabled = appMotionEnabled, reduceMotion = reduceMotion,
        powerSaver = powerSaver, systemAnimatorsEnabled = ValueAnimator.areAnimatorsEnabled(),
    )
    val phase = remember { Animatable(0f) }
    // One bounded, gentle pulse on becoming visible, not an endless redraw loop.
    // Changing condition, scrolling away, backgrounding, reducing motion or entering
    // power saving cancels this effect; the static representation remains correct.
    LaunchedEffect(allowed, kind, isDay) {
        phase.snapTo(0f)
        if (allowed) {
            phase.animateTo(1f, tween(1250, easing = FastOutSlowInEasing))
            phase.animateTo(0f, tween(1550, easing = FastOutSlowInEasing))
        }
    }
    Canvas(modifier.onGloballyPositioned { coordinates ->
        visible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
    }) {
        unitArtwork { conditionArt(kind, isDay, tint, if (allowed) phase.value else 0f) }
    }
}

/** Independent local policy, testable without Android animation or Canvas. */
internal fun weatherVisualMotionAllowed(
    visible: Boolean,
    resumed: Boolean,
    windowFocused: Boolean,
    appMotionEnabled: Boolean,
    reduceMotion: Boolean,
    powerSaver: Boolean,
    systemAnimatorsEnabled: Boolean,
): Boolean = visible && resumed && windowFocused && appMotionEnabled && !reduceMotion &&
    !powerSaver && systemAnimatorsEnabled

/** Draw the 100x100 artwork without distortion, safely handling empty constraints. */
private inline fun DrawScope.unitArtwork(crossinline block: DrawScope.() -> Unit) {
    val unitScale = minOf(size.width, size.height) / 100f
    if (!unitScale.isFinite() || unitScale <= 0f) return
    withTransform({
        translate((size.width - 100f * unitScale) / 2f, (size.height - 100f * unitScale) / 2f)
        scale(unitScale, unitScale, Offset.Zero)
    }) { block() }
}

private fun DrawScope.conditionArt(kind: WeatherKind?, isDay: Boolean?, neutral: Color, pulse: Float) {
    if (kind == null || kind == WeatherKind.Unknown) {
        drawCircle(neutral.copy(alpha = .45f), 23f, Offset(50f, 50f), style = Stroke(3.3f))
        drawLine(neutral, Offset(41f, 50f), Offset(59f, 50f), 3.3f, StrokeCap.Round)
        return
    }
    val clear = kind == WeatherKind.Clear
    val mixed = kind == WeatherKind.MainlyClear || kind == WeatherKind.PartlyCloudy
    if (clear && isDay == null) {
        // Don't claim day or night when the model gives no local daylight status.
        drawCircle(neutral.copy(alpha = .55f), 22f, Offset(50f, 50f), style = Stroke(3.3f))
        drawCircle(neutral.copy(alpha = .23f), 15f, Offset(50f, 50f))
        return
    }
    if ((clear || mixed) && isDay != null) {
        val centre = if (mixed) Offset(37f, 36f - 2f * pulse) else Offset(50f, 50f - 3f * pulse)
        if (isDay) amberSun(centre, if (mixed) 20f else 26f, pulse)
        else goldMoon(centre, if (mixed) 25f else 31f, pulse)
    }
    if (clear) return

    val precip = kind in setOf(WeatherKind.Drizzle, WeatherKind.FreezingRain, WeatherKind.Rain,
        WeatherKind.Showers, WeatherKind.Snow, WeatherKind.SnowShowers, WeatherKind.Thunderstorm)
    val cloudX = if (mixed) 7f else 0f
    val cloudY = if (mixed) 6f - 1.5f * pulse else if (precip) -8f else -1.5f * pulse
    // One shaded connected silhouette with soft highlights, not disjoint flat circles.
    withTransform({ translate(cloudX, cloudY) }) {
        cloudArt(if (kind == WeatherKind.Thunderstorm) Color(0xff8290a4) else Color(0xff9db4ca))
    }
    when (kind) {
        WeatherKind.Drizzle, WeatherKind.FreezingRain, WeatherKind.Rain, WeatherKind.Showers -> {
            // A fixed set of falling droplets; offset is strictly decorative.
            listOf(29f, 50f, 71f).forEachIndexed { i, x ->
                val y = 74f + i % 2 * 3f + pulse * 4f
                drawLine(
                    Color(0xff2e7dac), Offset(x + 1f, y + 1f), Offset(x - 3f, y + 10f),
                    strokeWidth = if (kind == WeatherKind.Drizzle) 2.6f else 4.5f, cap = StrokeCap.Round,
                )
                drawLine(
                    Color(0xff88dcff), Offset(x, y), Offset(x - 3f, y + 8f),
                    strokeWidth = if (kind == WeatherKind.Drizzle) 1.6f else 3.2f, cap = StrokeCap.Round,
                )
            }
        }
        WeatherKind.Snow, WeatherKind.SnowShowers -> listOf(28f, 50f, 72f).forEach { x ->
            snowStar(Offset(x, 80f + pulse * 3f), 5f)
        }
        WeatherKind.Fog -> for (i in 0..1) {
            drawLine(neutral.copy(alpha = .8f), Offset(19f + i * 7f, 76f + i * 8f),
                Offset(81f - i * 7f, 76f + i * 8f), 2.6f, StrokeCap.Round)
        }
        WeatherKind.Thunderstorm -> {
            val bolt = Path().apply {
                moveTo(52f, 54f); lineTo(38f, 76f); lineTo(49f, 75f)
                lineTo(43f, 94f); lineTo(68f, 68f); lineTo(55f, 69f); close()
            }
            drawPath(bolt, Brush.verticalGradient(listOf(Color(0xffffee7d), Color(0xfff0a328)), 54f, 94f))
        }
        else -> Unit
    }
}

private fun DrawScope.amberSun(c: Offset, r: Float, pulse: Float) {
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xffffd96b).copy(alpha = .31f + .12f * pulse), Color.Transparent),
            c, r * 1.83f,
        ), r * 1.83f, c,
    )
    repeat(8) { i ->
        val angle = i * PI / 4
        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        val start = c + direction * (r * 1.22f)
        val end = c + direction * (r * (1.55f + .06f * pulse))
        drawLine(Color(0xffb9791b), start + Offset(0f, 1.4f), end + Offset(0f, 1.4f), 5f, StrokeCap.Round)
        drawLine(Color(0xffffcf52), start, end, 4.7f, StrokeCap.Round)
        drawLine(Color(0xfffeeaba), start + Offset(-.8f, -.8f), end + Offset(-.8f, -.8f), 1.5f,
            StrokeCap.Round)
    }
    ball(c, r, Color(0xfffff3b2), Color(0xffffca39), Color(0xffd77c0e))
}

private fun DrawScope.goldMoon(c: Offset, r: Float, pulse: Float) {
    drawCircle(
        Brush.radialGradient(listOf(Color(0xffecca80).copy(alpha = .18f + pulse * .06f), Color.Transparent),
            c, r * 1.38f), r * 1.38f, c,
    )
    val crescent = Path().apply {
        moveTo(c.x + r * .34f, c.y - r * .96f)
        cubicTo(c.x - r * 1.10f, c.y - r * 1.16f, c.x - r * 1.23f, c.y + r * .79f,
            c.x - r * .12f, c.y + r * .98f)
        cubicTo(c.x + r * .52f, c.y + r, c.x + r * .92f, c.y + r * .70f, c.x + r * .99f, c.y + r * .23f)
        cubicTo(c.x + r * .06f, c.y + r * .67f, c.x - r * .34f, c.y - r * .40f,
            c.x + r * .34f, c.y - r * .96f)
        close()
    }
    drawPath(crescent, Brush.linearGradient(listOf(Color(0xfffff2c6), Color(0xffffd87b), Color(0xffba7924)),
        Offset(c.x - r, c.y - r), Offset(c.x + r * .65f, c.y + r)))
    clipPath(crescent) {
        listOf(Offset(-.42f, -.24f), Offset(-.56f, .26f), Offset(-.23f, .57f), Offset(.28f, .71f))
            .forEachIndexed { i, point ->
                drawCircle(Color(0xffad7831).copy(alpha = .16f), r * (.08f + .035f * (i % 2)), c + point * r)
            }
    }
}

private fun DrawScope.cloudArt(shade: Color) {
    val body = Path().apply {
        moveTo(12f, 69f)
        cubicTo(3f, 62f, 10f, 43f, 26f, 43f)
        cubicTo(25f, 21f, 57f, 15f, 64f, 38f)
        cubicTo(81f, 30f, 96f, 44f, 93f, 59f)
        cubicTo(96f, 71f, 85f, 79f, 72f, 78f)
        lineTo(24f, 78f)
        quadraticTo(15f, 78f, 12f, 69f)
        close()
    }
    val cloudLights = listOf(
        Triple(Offset(27f, 47f), 26f, .76f),
        Triple(Offset(48f, 28f), 36f, .91f),
        Triple(Offset(76f, 44f), 29f, .80f),
        Triple(Offset(50f, 55f), 34f, .32f),
    )
    drawPath(body, Brush.verticalGradient(listOf(Color(0xfffaffff), Color(0xffd9e6f0), shade), 22f, 79f))
    clipPath(body) {
        cloudLights.forEach { (centre, radius, alpha) ->
            drawCircle(Brush.radialGradient(
                listOf(Color.White.copy(alpha = alpha), Color.White.copy(alpha = .16f), Color.Transparent),
                centre, radius), radius, centre)
        }
        val underside = Path().apply {
            moveTo(8f, 66f); cubicTo(34f, 54f, 70f, 73f, 96f, 61f)
            lineTo(96f, 84f); lineTo(8f, 84f); close()
        }
        drawPath(underside, Brush.verticalGradient(listOf(Color.Transparent, shade.copy(alpha = .53f)), 61f, 82f))
    }
}

private fun DrawScope.snowStar(c: Offset, radius: Float) {
    repeat(3) { i ->
        val a = i * PI / 3
        val v = Offset(cos(a).toFloat(), sin(a).toFloat()) * radius
        drawLine(Color(0xffbceeff), c - v, c + v, 1.8f, StrokeCap.Round)
    }
}

private fun DrawScope.ball(c: Offset, r: Float, top: Color, mid: Color, bottom: Color) {
    drawCircle(Brush.radialGradient(
        listOf(top, mid, bottom), Offset(c.x - r * .31f, c.y - r * .36f), r * 1.36f,
    ), r, c)
    drawOval(Color.White.copy(alpha = .14f), Offset(c.x - r * .52f, c.y - r * .62f),
        Size(r * .46f, r * .22f))
}

/**
 * Local abstract farm landscape for the weather card's *decorative* background.
 * Use a rounded-clipped parent, inset content, and native text over the dark upper area.
 * It is deliberately dark in both modes for readable white text; not a radar or field photo.
 */
@Composable
internal fun WeatherFarmBackdrop(modifier: Modifier = Modifier, isDay: Boolean? = null) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val night = isDay == false
        val low = if (night) Color(0xff14221f) else Color(0xff273d25)
        drawRect(Brush.verticalGradient(
            listOf(Color(0xff14221f), Color(0xff1c3126), low), 0f, h,
        ))
        // Unknown daylight uses a neutral scene with neither sun nor moon.
        if (isDay != null) {
            val c = Offset(w * .79f, h * .70f)
            val glow = minOf(w, h) * .31f
            drawCircle(Brush.radialGradient(listOf(
                (if (night) Color(0xffa6b6d7) else Color(0xffd39d49)).copy(alpha = .29f),
                Color.Transparent), c, glow), glow, c)
            drawCircle(
                (if (night) Color(0xffb6bfcc) else Color(0xffd3a85c)).copy(alpha = .72f),
                minOf(w, h) * .043f, c,
            )
        }
        val hill = Path().apply {
            moveTo(0f, h * .79f)
            cubicTo(w * .20f, h * .72f, w * .38f, h * .68f, w * .56f, h * .79f)
            cubicTo(w * .73f, h * .67f, w * .89f, h * .70f, w, h * .76f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(hill, Color(0xff182e20))
        val field = Path().apply {
            moveTo(0f, h * .87f)
            quadraticTo(w * .48f, h * .76f, w, h * .84f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(field, Brush.verticalGradient(
            listOf(Color(0xff455936), Color(0xff101d16)), h * .8f, h,
        ))
        clipPath(field) {
            repeat(7) { i ->
                val x = w * (i - 1f) / 4f
                val row = Path().apply {
                    moveTo(w * .60f, h * .80f)
                    quadraticTo(x * .72f + w * .22f, h * .91f, x, h)
                    lineTo(x + w * .083f, h)
                    quadraticTo(x * .72f + w * .28f, h * .91f, w * .63f, h * .80f)
                    close()
                }
                drawPath(row, Color(0xff70914a).copy(alpha = if (night) .18f else .31f))
            }
        }
        // Retain contrast for overlaid labels, including the compact cards.
        drawRect(Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = .20f), Color.Transparent, Color.Black.copy(alpha = .20f)),
            0f, h,
        ))
    }
}

/** Soil illustration only. Layer ranges, temperatures and moisture must remain explicit text. */
@Composable
internal fun SoilProfileVisual(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        unitArtwork {
            val front = Path().apply {
                moveTo(15f, 33f); lineTo(61f, 48f); lineTo(61f, 94f); lineTo(15f, 79f); close()
            }
            val side = Path().apply {
                moveTo(61f, 48f); lineTo(88f, 31f); lineTo(88f, 77f); lineTo(61f, 94f); close()
            }
            val top = Path().apply {
                moveTo(15f, 33f); lineTo(43f, 18f); lineTo(88f, 31f); lineTo(61f, 48f); close()
            }
            drawOval(Color.Black.copy(alpha = .27f), Offset(9f, 82f), Size(82f, 14f))
            // Four bands of earth and stone: not to physical scale or measured site data.
            val bands = listOf(Color(0xff684126), Color(0xff985b34), Color(0xffb78a52), Color(0xff665448))
            clipPath(front) {
                bands.forEachIndexed { i, colour ->
                    val y = 33f + i * 11.5f
                    val layer = Path().apply {
                        moveTo(15f, y); lineTo(61f, y + 15f)
                        lineTo(61f, y + 26.5f); lineTo(15f, y + 11.5f); close()
                    }
                    drawPath(layer, Brush.linearGradient(listOf(colour, darker(colour, .74f)),
                        Offset(15f, y), Offset(61f, y + 18f)))
                }
                soilTexture(17f, 34f, 43f, 60f)
                rootArt()
            }
            clipPath(side) {
                bands.forEachIndexed { i, colour ->
                    val y = 48f + i * 11.5f
                    val layer = Path().apply {
                        moveTo(61f, y); lineTo(88f, y - 17f)
                        lineTo(88f, y - 5.5f); lineTo(61f, y + 11.5f); close()
                    }
                    drawPath(layer, Brush.linearGradient(listOf(darker(colour, .71f), darker(colour, .46f)),
                        Offset(61f, y), Offset(88f, y)))
                }
                soilTexture(62f, 35f, 27f, 58f)
            }
            drawPath(top, Brush.linearGradient(listOf(Color(0xff9ec34b), Color(0xff476d27)),
                Offset(27f, 22f), Offset(78f, 46f)))
            clipPath(top) {
                repeat(20) { i ->
                    val x = 21f + (i * 13 % 61)
                    val y = 23f + (i * 11 % 23)
                    drawLine(if (i % 3 == 0) Color(0xffd0dd76) else Color(0xff537b2d),
                        Offset(x, y), Offset(x - 1.7f, y - 3.1f), 1f, StrokeCap.Round)
                }
            }
            // A plant shoot and its two differently lit leaves.
            drawLine(Color(0xff315a26), Offset(53f, 34f), Offset(52f, 8f), 3f, StrokeCap.Round)
            leaf(Offset(53f, 20f), Offset(28f, 7f), Color(0xffbee75e), Color(0xff396d28), 8f)
            leaf(Offset(53f, 14f), Offset(78f, 3f), Color(0xffc9ed75), Color(0xff568a2e), 7f)
        }
    }
}

private fun darker(c: Color, v: Float): Color = Color(c.red * v, c.green * v, c.blue * v, c.alpha)

private fun DrawScope.soilTexture(x: Float, y: Float, w: Float, h: Float) {
    // Bounded deterministic stipple, avoiding bitmap allocation or a random state on draws.
    repeat(31) { i ->
        val px = x + (i * 197 % 100) / 100f * w
        val py = y + (i * 173 % 100) / 100f * h
        val r = if (i % 4 == 0) 1.6f else .7f
        drawCircle(if (i % 3 == 0) Color(0xffe2be85).copy(alpha = .38f) else
            Color(0xff211c17).copy(alpha = .32f), r, Offset(px, py))
    }
}

private fun DrawScope.rootArt() {
    val root = Path().apply {
        moveTo(46f, 40f); cubicTo(42f, 54f, 47f, 60f, 42f, 74f)
        moveTo(43f, 54f); quadraticTo(37f, 56f, 33f, 63f)
        moveTo(45f, 61f); quadraticTo(50f, 65f, 54f, 71f)
        moveTo(40f, 67f); lineTo(36f, 72f)
    }
    drawPath(root, Color(0xffe4c68c).copy(alpha = .74f), style = Stroke(1.2f, cap = StrokeCap.Round))
}

/** Distinct miniature crop artwork; stable English catalogue ID, not a localized label. */
@Composable
internal fun CropVisual(crop: String, modifier: Modifier = Modifier) {
    val key = remember(crop) { crop.trim().lowercase(Locale.ROOT).replace('-', '_').replace(' ', '_') }
    Canvas(modifier) {
        unitArtwork {
            drawOval(Color.Black.copy(alpha = .29f), Offset(14f, 81f), Size(72f, 11f))
            when (key) {
                "garlic" -> bulbArt(false)
                "onion" -> bulbArt(true)
                "peas", "pea", "green_peas" -> peaArt()
                "cabbage" -> cabbageArt()
                "beetroot", "beet" -> rootVegetable(false)
                "carrot" -> rootVegetable(true)
                "potato", "potatoes" -> potatoArt()
                "corn", "maize", "sweet_corn" -> cornArt()
                "tomato", "tomatoes" -> tomatoArt()
                "cucumber" -> longGreenArt(false)
                "zucchini", "courgette" -> longGreenArt(true)
                "pepper", "bell_pepper", "capsicum" -> pepperArt()
                "rose" -> flowerArt(Color(0xffff97a3), Color(0xffb12446), 5)
                "sunflower" -> flowerArt(Color(0xffffe17b), Color(0xffe69b23), 12)
                "marigold", "chrysanthemum" -> flowerArt(Color(0xffffce69), Color(0xffd78a24), 10)
                "jasmine", "tuberose" -> flowerArt(Color(0xfffdfcf1), Color(0xffd6d8bc), 6)
                "hibiscus", "dahlia", "zinnia" -> flowerArt(Color(0xfff9ade6), Color(0xffae478f), 8)
                "lotus", "petunia", "daisy" -> flowerArt(Color(0xffe7c7ff), Color(0xff987cc0), 7)
                else -> sproutArt()
            }
        }
    }
}

private fun DrawScope.leaf(a: Offset, b: Offset, light: Color, dark: Color, breadth: Float) {
    val delta = b - a
    val length = delta.getDistance().coerceAtLeast(1f)
    val side = Offset(-delta.y / length, delta.x / length) * breadth
    val mid = a + delta * .54f
    val path = Path().apply {
        moveTo(a.x, a.y)
        quadraticTo((mid + side).x, (mid + side).y, b.x, b.y)
        quadraticTo((mid - side).x, (mid - side).y, a.x, a.y)
        close()
    }
    drawPath(path, Brush.linearGradient(listOf(light, dark), mid - side, mid + side))
    drawLine(dark.copy(alpha = .55f), a, b, .9f, StrokeCap.Round)
}

private fun DrawScope.bulbArt(onion: Boolean) {
    val pale = if (onion) Color(0xffffc3a4) else Color(0xfffffae9)
    val mid = if (onion) Color(0xffd38a73) else Color(0xffe8d9b6)
    val deep = if (onion) Color(0xff924c51) else Color(0xffa7997b)
    val bulb = Path().apply {
        moveTo(48f, 12f); cubicTo(42f, 30f, 22f, 35f, 18f, 57f)
        cubicTo(12f, 83f, 43f, 89f, 55f, 86f)
        cubicTo(85f, 86f, 89f, 63f, 77f, 47f)
        cubicTo(64f, 31f, 60f, 27f, 56f, 12f); close()
    }
    drawPath(bulb, Brush.linearGradient(listOf(pale, mid, deep), Offset(27f, 24f), Offset(77f, 81f)))
    clipPath(bulb) {
        for (dx in -12..12 step 8) {
            val ribs = Path().apply {
                moveTo(51f + dx * .3f, 22f)
                cubicTo(21f + dx, 46f, 30f + dx, 76f, 52f + dx * .4f, 86f)
            }
            drawPath(ribs, deep.copy(alpha = .44f), style = Stroke(1.5f))
        }
    }
    drawLine(Color(0xffae9470), Offset(49f, 19f), Offset(51f, 8f), 5f, StrokeCap.Round)
    if (!onion) {
        ball(Offset(79f, 77f), 11f, pale, mid, deep)
        drawOval(pale, Offset(74f, 65f), Size(10f, 12f))
    }
}

private fun DrawScope.peaArt() {
    val pod = Path().apply {
        moveTo(13f, 69f); quadraticTo(39f, 24f, 85f, 23f)
        cubicTo(93f, 52f, 54f, 85f, 22f, 82f); close()
    }
    drawPath(pod, Brush.linearGradient(
        listOf(Color(0xffd5ed82), Color(0xff669f38), Color(0xff315b25)), Offset(23f, 38f), Offset(61f, 80f),
    ))
    listOf(Offset(30f, 66f), Offset(46f, 57f), Offset(62f, 46f), Offset(75f, 36f)).forEach { c ->
        ball(c, 9.3f, Color(0xffe4efad), Color(0xff9ad04b), Color(0xff4f7a2c))
    }
    drawLine(Color(0xff4c7e2d), Offset(83f, 26f), Offset(93f, 15f), 3f, StrokeCap.Round)
}

private fun DrawScope.cabbageArt() {
    ball(Offset(50f, 53f), 35f, Color(0xffd8ec9c), Color(0xff8ebf48), Color(0xff446d2e))
    leaf(Offset(50f, 80f), Offset(17f, 32f), Color(0xffb3d16d), Color(0xff5d8f36), 19f)
    leaf(Offset(50f, 79f), Offset(81f, 38f), Color(0xffb9d777), Color(0xff47772e), 20f)
    leaf(Offset(49f, 83f), Offset(48f, 22f), Color(0xffe0eda3), Color(0xff81b545), 20f)
}

private fun DrawScope.rootVegetable(carrot: Boolean) {
    val point = if (carrot) Color(0xffffb75f) else Color(0xffeaa4cc)
    val mid = if (carrot) Color(0xffed8327) else Color(0xffbd426f)
    val deep = if (carrot) Color(0xffaf4e16) else Color(0xff723051)
    if (carrot) {
        val shape = Path().apply {
            moveTo(35f, 34f); quadraticTo(46f, 20f, 75f, 40f)
            quadraticTo(74f, 56f, 25f, 87f)
            quadraticTo(20f, 69f, 35f, 34f); close()
        }
        drawPath(shape, Brush.linearGradient(listOf(point, mid, deep), Offset(33f, 32f), Offset(64f, 71f)))
        clipPath(shape) {
            repeat(4) { i ->
                drawLine(deep.copy(alpha = .64f), Offset(32f + i, 46f + i * 8f),
                    Offset(44f + i, 52f + i * 8f), 1.4f, StrokeCap.Round)
            }
        }
    } else {
        ball(Offset(51f, 59f), 29f, point, mid, deep)
        drawLine(deep, Offset(50f, 84f), Offset(43f, 91f), 2f, StrokeCap.Round)
    }
    leaf(Offset(53f, 38f), Offset(32f, 12f), Color(0xffbddb6d), Color(0xff408035), 7f)
    leaf(Offset(53f, 38f), Offset(58f, 5f), Color(0xffcfdd7a), Color(0xff4d8431), 7f)
    leaf(Offset(54f, 36f), Offset(83f, 15f), Color(0xffa5ca4e), Color(0xff356c28), 7f)
}

private fun DrawScope.potatoArt() {
    ball(Offset(36f, 62f), 23f, Color(0xfff9deb1), Color(0xffd2a06b), Color(0xff9d6c3d))
    ball(Offset(64f, 51f), 27f, Color(0xfffae7bd), Color(0xffdcb382), Color(0xffa67748))
    listOf(Offset(23f, 58f), Offset(38f, 74f), Offset(57f, 44f), Offset(75f, 57f)).forEach { c ->
        drawOval(Color(0xff9e7048).copy(alpha = .64f), c, Size(5f, 3f))
    }
}

private fun DrawScope.cornArt() {
    val ear = Path().apply {
        moveTo(25f, 76f); cubicTo(10f, 61f, 45f, 15f, 73f, 9f)
        cubicTo(100f, 11f, 79f, 60f, 43f, 83f); close()
    }
    drawPath(ear, Brush.linearGradient(listOf(Color(0xfffff0a5), Color(0xffffcb42), Color(0xffce902a)),
        Offset(35f, 15f), Offset(76f, 74f)))
    clipPath(ear) {
        repeat(7) { i ->
            repeat(5) { j ->
                val x = 35f + j * 8f + (i % 2) * 3f
                val y = 14f + i * 8f
                drawRoundRect(Color(0xffa8781c).copy(alpha = .48f), Offset(x, y),
                    Size(6f, 7f), CornerRadius(2f), style = Stroke(.8f))
            }
        }
    }
    leaf(Offset(37f, 86f), Offset(14f, 42f), Color(0xffadc75b), Color(0xff46772e), 14f)
    leaf(Offset(37f, 87f), Offset(85f, 53f), Color(0xffb8cf65), Color(0xff3e702c), 13f)
}

private fun DrawScope.tomatoArt() {
    ball(Offset(50f, 57f), 29f, Color(0xffffa07b), Color(0xfff2563f), Color(0xffa12928))
    leaf(Offset(51f, 33f), Offset(30f, 22f), Color(0xffb2d477), Color(0xff456d2a), 5f)
    leaf(Offset(51f, 33f), Offset(69f, 20f), Color(0xffbed879), Color(0xff488131), 6f)
    drawLine(Color(0xff447332), Offset(50f, 32f), Offset(49f, 18f), 3f, StrokeCap.Round)
}

private fun DrawScope.longGreenArt(zucchini: Boolean) {
    val shape = Path().apply {
        moveTo(19f, 64f); cubicTo(10f, 54f, 52f, 12f, 72f, 15f)
        cubicTo(94f, 15f, 97f, 38f, 83f, 47f)
        cubicTo(66f, 63f, 48f, 79f, 28f, 82f)
        quadraticTo(17f, 80f, 19f, 64f); close()
    }
    drawPath(shape, Brush.linearGradient(
        if (zucchini) listOf(Color(0xffb6d678), Color(0xff4e8435), Color(0xff2f5b33))
        else listOf(Color(0xffb7dd95), Color(0xff69aa52), Color(0xff346c36)),
        Offset(39f, 25f), Offset(75f, 72f),
    ))
    if (zucchini) {
        val stripe = Path().apply {
            moveTo(22f, 64f); quadraticTo(45f, 32f, 78f, 22f)
            moveTo(31f, 76f); quadraticTo(75f, 53f, 87f, 33f)
        }
        drawPath(stripe, Color(0xffe1e9b4).copy(alpha = .42f), style = Stroke(1.5f))
    } else {
        clipPath(shape) {
            repeat(14) { i ->
                drawCircle(Color(0xffd8e6b0).copy(alpha = .56f), 1.1f,
                    Offset(23f + i * 19 % 60, 19f + i * 13 % 54))
            }
        }
    }
    drawOval(Color(0xffdae6ad), Offset(15f, 57f), Size(22f, 27f))
    drawOval(Color(0xff8db969), Offset(17f, 60f), Size(17f, 21f))
    drawOval(Color(0xffdbe7a9), Offset(20f, 63f), Size(11f, 15f))
}

private fun DrawScope.pepperArt() {
    listOf(Offset(37f, 54f), Offset(50f, 62f), Offset(63f, 54f)).forEach { c ->
        drawOval(Brush.radialGradient(
            listOf(Color(0xffffc0a1), Color(0xffed543c), Color(0xffa92e2d)),
            c + Offset(-5f, -11f), 31f), c - Offset(15f, 25f), Size(30f, 50f))
    }
    drawLine(Color(0xff668b38), Offset(50f, 34f), Offset(54f, 16f), 6f, StrokeCap.Round)
}

private fun DrawScope.flowerArt(light: Color, dark: Color, petals: Int) {
    drawLine(Color(0xff6b9c48), Offset(50f, 82f), Offset(50f, 41f), 3f, StrokeCap.Round)
    leaf(Offset(50f, 71f), Offset(26f, 56f), Color(0xffbada78), Color(0xff4f7935), 8f)
    leaf(Offset(50f, 71f), Offset(75f, 56f), Color(0xffb7d46b), Color(0xff46752d), 7f)
    val center = Offset(50f, 37f)
    repeat(petals) { i ->
        val a = i * PI * 2 / petals
        val c = center + Offset(cos(a).toFloat(), sin(a).toFloat()) * 17f
        ball(c, if (petals > 10) 9f else 12f, light, light, dark)
    }
    ball(center, 10f, Color(0xffffdc8f), Color(0xffd29b42), Color(0xff825724))
}

private fun DrawScope.sproutArt() {
    drawOval(Color(0xff816448), Offset(21f, 78f), Size(58f, 12f))
    drawLine(Color(0xff527a39), Offset(50f, 80f), Offset(51f, 25f), 4f, StrokeCap.Round)
    leaf(Offset(50f, 53f), Offset(23f, 26f), Color(0xffcde38d), Color(0xff508033), 13f)
    leaf(Offset(51f, 44f), Offset(79f, 18f), Color(0xffb3da68), Color(0xff41772f), 13f)
}
