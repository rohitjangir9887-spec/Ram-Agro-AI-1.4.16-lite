package me.rerere.rikkahub.ui.components.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import com.ramagro.ai.ui.components.rememberFarmMascotPowerSaverActive
import me.rerere.rikkahub.weather.WeatherKind
import me.rerere.rikkahub.ui.context.LocalChatAnimationsEnabled
import me.rerere.rikkahub.ui.pages.weather.DaylightArc
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Decorative Home art only: never treated as a measurement, a radar image or field GPS. */
internal enum class HomeWeatherArt { Neutral, Sun, Moon, SunCloud, MoonCloud, Cloud, Rain, Storm, Snow, Fog }

internal fun homeWeatherArt(kind: WeatherKind?, isDay: Boolean?, fresh: Boolean): HomeWeatherArt {
    if (!fresh || kind == null || kind == WeatherKind.Unknown) return HomeWeatherArt.Neutral
    return when (kind) {
        WeatherKind.Clear -> when (isDay) {
            true -> HomeWeatherArt.Sun
            false -> HomeWeatherArt.Moon
            null -> HomeWeatherArt.Neutral
        }
        WeatherKind.MainlyClear, WeatherKind.PartlyCloudy -> when (isDay) {
            true -> HomeWeatherArt.SunCloud
            false -> HomeWeatherArt.MoonCloud
            null -> HomeWeatherArt.Cloud
        }
        WeatherKind.Overcast -> HomeWeatherArt.Cloud
        WeatherKind.Drizzle, WeatherKind.FreezingRain, WeatherKind.Rain, WeatherKind.Showers -> HomeWeatherArt.Rain
        WeatherKind.Thunderstorm -> HomeWeatherArt.Storm
        WeatherKind.Snow, WeatherKind.SnowShowers -> HomeWeatherArt.Snow
        WeatherKind.Fog -> HomeWeatherArt.Fog
        WeatherKind.Unknown -> HomeWeatherArt.Neutral
    }
}

/** A subtle tone, blended into the current theme's own charcoal/light surface, not a new theme. */
internal enum class HomeWeatherTone { Neutral, Sunshine, Night, OvercastDay, OvercastNight, RainDay, RainNight, Snow, Fog, Storm }
internal fun homeWeatherTone(art: HomeWeatherArt, isDay: Boolean?): HomeWeatherTone = when (art) {
    HomeWeatherArt.Neutral -> HomeWeatherTone.Neutral
    HomeWeatherArt.Sun, HomeWeatherArt.SunCloud -> HomeWeatherTone.Sunshine
    HomeWeatherArt.Moon, HomeWeatherArt.MoonCloud -> HomeWeatherTone.Night
    HomeWeatherArt.Cloud -> if (isDay == false) HomeWeatherTone.OvercastNight else HomeWeatherTone.OvercastDay
    HomeWeatherArt.Rain -> if (isDay == false) HomeWeatherTone.RainNight else HomeWeatherTone.RainDay
    HomeWeatherArt.Storm -> HomeWeatherTone.Storm
    HomeWeatherArt.Snow -> HomeWeatherTone.Snow
    HomeWeatherArt.Fog -> HomeWeatherTone.Fog
}

internal fun homeWeatherAccent(tone: HomeWeatherTone): Color = when (tone) {
    HomeWeatherTone.Neutral -> Color(0xff777777)
    HomeWeatherTone.Sunshine -> Color(0xffd5a43b)
    HomeWeatherTone.Night -> Color(0xff766abd)
    HomeWeatherTone.OvercastDay -> Color(0xff8194a5)
    HomeWeatherTone.OvercastNight -> Color(0xff475d84)
    HomeWeatherTone.RainDay -> Color(0xff447f9e)
    HomeWeatherTone.RainNight -> Color(0xff393c8f)
    HomeWeatherTone.Snow -> Color(0xffb4d6de)
    HomeWeatherTone.Fog -> Color(0xff728b8c)
    HomeWeatherTone.Storm -> Color(0xff74598c)
}

internal fun homeWeatherMotionAllowed(art: HomeWeatherArt, appMotion: Boolean,
    visible: Boolean, focused: Boolean, powerSaver: Boolean): Boolean =
    art != HomeWeatherArt.Neutral && appMotion && visible && focused && !powerSaver

/** Smooth staggered falls; each drop fades at loop boundaries instead of jumping. */
internal fun homeWeatherDropProgress(phase: Float, index: Int): Float {
    val p = phase.takeIf { it.isFinite() } ?: 0f
    val shifted = p + index * .23f
    return ((shifted % 1f) + 1f) % 1f
}

@Composable
internal fun HomeWeatherArtwork(art: HomeWeatherArt, motionEnabled: Boolean, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    val powerSaver = rememberFarmMascotPowerSaverActive()
    val allowed = homeWeatherMotionAllowed(art, motionEnabled, visible, focused, powerSaver)
    // The caller's motionEnabled already includes the actual Home lifecycle/resume,
    // animator scale and accessibility setting. Do not keep a loop alive offscreen.
    val animatedPhase = if (allowed) {
        rememberInfiniteTransition(label = "home-weather-motion").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(
                durationMillis = when (art) {
                    HomeWeatherArt.Rain, HomeWeatherArt.Storm -> 1400
                    HomeWeatherArt.Snow -> 2400
                    else -> 3800
                }, easing = LinearEasing), RepeatMode.Restart),
            label = "home-weather-phase"
        )
    } else null
    Canvas(modifier.clipToBounds().onGloballyPositioned { coordinates ->
        visible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
    }) {
        val unit = minOf(size.width / 100f, size.height / 100f)
        if (!unit.isFinite() || unit <= 0f) return@Canvas
        val phase = animatedPhase?.value ?: .25f
        withTransform({
            translate((size.width - 100f * unit) / 2f, (size.height - 100f * unit) / 2f)
            scale(unit, unit, Offset.Zero)
        }) { drawHomeCondition(art, phase) }
    }
}

private fun DrawScope.drawHomeCondition(art: HomeWeatherArt, phase: Float) {
    val pulse = ((sin(phase * 2.0 * PI) + 1.0) * .5).toFloat()
    when (art) {
        HomeWeatherArt.Neutral -> {
            drawCircle(Color(0xffb0b9bd).copy(alpha = .45f), 23f, Offset(50f, 50f), style = Stroke(2.5f))
            drawLine(Color(0xffb0b9bd), Offset(38f, 50f), Offset(62f, 50f), 3f, StrokeCap.Round)
        }
        HomeWeatherArt.Sun -> drawSun(Offset(50f, 50f), 24f, pulse)
        HomeWeatherArt.Moon -> drawMoon(Offset(50f, 48f), 27f, pulse)
        HomeWeatherArt.SunCloud, HomeWeatherArt.MoonCloud -> {
            if (art == HomeWeatherArt.SunCloud) drawSun(Offset(35f, 33f), 21f, pulse)
            else drawMoon(Offset(35f, 34f), 23f, pulse)
            withTransform({ translate(8f, 9f - pulse * 2f) }) { drawCloud(false) }
        }
        HomeWeatherArt.Cloud -> withTransform({ translate(0f, 3f - pulse * 3f) }) { drawCloud(false) }
        HomeWeatherArt.Rain, HomeWeatherArt.Storm, HomeWeatherArt.Snow, HomeWeatherArt.Fog -> {
            val storm = art == HomeWeatherArt.Storm
            withTransform({ translate(0f, -8f - pulse * 2f) }) { drawCloud(storm) }
            when (art) {
                HomeWeatherArt.Rain, HomeWeatherArt.Storm -> {
                    // Real current precipitation only; stale and unknown reports never enter this branch.
                    for (i in 0..3) {
                        val f = homeWeatherDropProgress(phase, i)
                        val x = 26f + i * 16f
                        val y = 69f + f * 22f
                        val alpha = (minOf(f * 5f, (1f - f) * 5f, 1f)).coerceIn(0f, 1f)
                        drawLine(Color(0xff4aa6d7).copy(alpha = alpha * .68f), Offset(x + 1f, y),
                            Offset(x - 3f, y + 8f), 4.4f, StrokeCap.Round)
                        drawLine(Color(0xffb2e9ff).copy(alpha = alpha), Offset(x, y),
                            Offset(x - 4f, y + 7f), 2.1f, StrokeCap.Round)
                    }
                    if (storm) {
                        val bolt = Path().apply {
                            moveTo(53f, 55f); lineTo(43f, 72f); lineTo(51f, 72f)
                            lineTo(46f, 87f); lineTo(64f, 65f); lineTo(55f, 65f); close()
                        }
                        // A steady lightning symbol, never a full-screen flashing effect.
                        drawPath(bolt, Color(0xffffd46f))
                    }
                }
                HomeWeatherArt.Snow -> for (i in 0..3) {
                    val f = homeWeatherDropProgress(phase, i)
                    val x = 26f + i * 16f + sin(f * PI * 2).toFloat() * 2f
                    val alpha = minOf(f * 5f, (1f - f) * 5f, 1f).coerceIn(0f, 1f)
                    drawCircle(Color(0xffedf6ff).copy(alpha = alpha), 2.4f, Offset(x, 69f + f * 22f))
                }
                HomeWeatherArt.Fog -> repeat(2) { i ->
                    val y = 73f + i * 8f
                    drawLine(Color(0xffc9d8df).copy(alpha = .65f + pulse * .2f),
                        Offset(18f + i * 7f, y), Offset(82f - i * 7f, y), 2.5f, StrokeCap.Round)
                }
                else -> Unit
            }
        }
    }
}

private fun DrawScope.drawSun(c: Offset, r: Float, pulse: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0xffffcf52).copy(alpha = .34f + pulse * .12f),
        Color.Transparent), c, r * 1.75f), r * 1.75f, c)
    repeat(8) { i ->
        val angle = i * PI / 4 + pulse * .10
        val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        drawLine(Color(0xffffcb42), c + direction * (r * 1.23f), c + direction * (r * 1.54f),
            4f, StrokeCap.Round)
    }
    drawCircle(Brush.radialGradient(listOf(Color(0xffffefac), Color(0xffffbf26), Color(0xffdf8523)),
        c - Offset(r * .35f, r * .45f), r * 1.75f), r, c)
}

private fun DrawScope.drawMoon(c: Offset, r: Float, pulse: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0xffe9c970).copy(alpha = .16f + pulse * .1f),
        Color.Transparent), c, r * 1.5f), r * 1.5f, c)
    val moon = Path().apply {
        moveTo(c.x + .32f * r, c.y - .94f * r)
        cubicTo(c.x - 1.45f * r, c.y - .86f * r, c.x - 1.22f * r, c.y + 1.43f * r, c.x + .69f * r, c.y + .72f * r)
        cubicTo(c.x - .08f * r, c.y + .58f * r, c.x - .22f * r, c.y - .29f * r, c.x + .32f * r, c.y - .94f * r)
        close()
    }
    drawPath(moon, Brush.verticalGradient(listOf(Color(0xfffff1bd), Color(0xffffc65d), Color(0xffb7843a)),
        c.y - r, c.y + r))
}

private fun DrawScope.drawCloud(storm: Boolean) {
    val cloud = Path().apply {
        moveTo(19f, 72f)
        cubicTo(5f, 71f, 3f, 48f, 22f, 42f)
        cubicTo(24f, 19f, 50f, 15f, 61f, 36f)
        cubicTo(74f, 29f, 90f, 40f, 89f, 51f)
        cubicTo(103f, 63f, 91f, 74f, 78f, 74f)
        lineTo(19f, 72f); close()
    }
    drawPath(cloud, Brush.verticalGradient(listOf(
        if (storm) Color(0xffa9b6c6) else Color(0xfff2f5f7),
        if (storm) Color(0xff65768b) else Color(0xffc6d0d8),
        if (storm) Color(0xff405364) else Color(0xff788d9f)
    ), 23f, 74f))
}

/** Preserve the original true-time daylight arc and its bounded ray pulse, but
 * explicitly suppress decoration when scrolled out of view or power is restricted. */
@Composable
internal fun HomeVisibleDaylightArc(position: Float?, motionEnabled: Boolean, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    val powerSaver = rememberFarmMascotPowerSaverActive()
    CompositionLocalProvider(LocalChatAnimationsEnabled provides
        (motionEnabled && visible && focused && !powerSaver)) {
        DaylightArc(position, modifier.onGloballyPositioned { coordinates ->
            visible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
        })
    }
}

/** Deliberately stylized map thumbnail: no user's plot geometry, coordinate, tile or GPS call. */
@Composable
internal fun HomeFieldMapArtwork(modifier: Modifier = Modifier) {
    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        fun field(color: Color, vararg points: Pair<Float, Float>) {
            val path = Path().apply {
                moveTo(points[0].first * w, points[0].second * h)
                points.drop(1).forEach { lineTo(it.first * w, it.second * h) }
                close()
            }
            drawPath(path, color)
        }
        drawRect(Color(0xff475f2c))
        field(Color(0xff617b35), 0f to 0f, .31f to 0f, .24f to .42f, 0f to .29f)
        field(Color(0xff59752f), .31f to 0f, .67f to 0f, .59f to .48f, .24f to .42f)
        field(Color(0xff7f9346), .67f to 0f, 1f to 0f, 1f to .35f, .59f to .48f)
        field(Color(0xff3e652d), 0f to .29f, .24f to .42f, .19f to 1f, 0f to 1f)
        field(Color(0xff839a48), .24f to .42f, .59f to .48f, .55f to 1f, .19f to 1f)
        field(Color(0xff866340), .59f to .48f, 1f to .35f, 1f to 1f, .55f to 1f)
        val width = minOf(w, h) * .027f
        drawLine(Color(0xffbfc07b), Offset(0f, .29f * h), Offset(w, .53f * h), width, StrokeCap.Round)
        drawLine(Color(0xffd6bf75), Offset(.31f * w, 0f), Offset(.12f * w, h), width, StrokeCap.Round)
        drawLine(Color(0xffaaa46a), Offset(.67f * w, 0f), Offset(.55f * w, h), width, StrokeCap.Round)
    }
}
