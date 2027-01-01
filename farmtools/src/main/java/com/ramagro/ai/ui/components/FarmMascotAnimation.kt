package com.ramagro.ai.ui.components

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ramagro.ai.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Native API 28+ animated WebP decoder; no media player, network, audio, or added dependency. */
internal fun decodeFarmMascot(resources: android.content.res.Resources, id: Int): AnimatedImageDrawable? =
    runCatching {
        (ImageDecoder.decodeDrawable(ImageDecoder.createSource(resources, id)) as? AnimatedImageDrawable)
            ?.apply { repeatCount = 0 }
    }.getOrNull()

private fun FarmMascotPhase.resource(): Int? = when (this) {
    FarmMascotPhase.Welcome -> R.drawable.farmer_omni_welcome
    FarmMascotPhase.Idle -> R.drawable.farmer_omni_idle
    FarmMascotPhase.Tap -> R.drawable.farmer_omni_tap
    FarmMascotPhase.Weather -> R.drawable.farmer_omni_weather
    FarmMascotPhase.Still -> null
}

private val motionScaleNames = listOf(
    Settings.Global.ANIMATOR_DURATION_SCALE,
    Settings.Global.TRANSITION_ANIMATION_SCALE,
    Settings.Global.WINDOW_ANIMATION_SCALE,
)

private fun motionAllowed(resolver: ContentResolver): Boolean =
    ValueAnimator.areAnimatorsEnabled() && motionScaleNames.all {
        runCatching { Settings.Global.getFloat(resolver, it, 1f) > 0f }.getOrDefault(false)
    }

@Composable private fun rememberMascotSystemMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var allowed by remember(resolver) { mutableStateOf(motionAllowed(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { allowed = motionAllowed(resolver) }
        }
        motionScaleNames.forEach { name ->
            runCatching { resolver.registerContentObserver(Settings.Global.getUriFor(name), false, observer) }
        }
        onDispose { runCatching { resolver.unregisterContentObserver(observer) } }
    }
    return allowed
}

/** Observe the current local power-saver mode without requesting permissions.
 * Failure to read or observe the setting keeps cosmetic motion off. */
@Composable
fun rememberFarmMascotPowerSaverActive(): Boolean {
    val localContext = LocalContext.current
    val context = localContext.applicationContext ?: localContext
    fun readPowerSaver(): Boolean =
        runCatching { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode ?: true }
            .getOrDefault(true)
    var powerSaver by remember(context) { mutableStateOf(readPowerSaver()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                    powerSaver = readPowerSaver()
                }
            }
        }
        val listening = runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        // Close the race between reading the initial value and registering.
        powerSaver = if (listening) readPowerSaver() else true
        onDispose {
            if (listening) runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return powerSaver
}

private data class MascotRender(val revision: Long, val drawable: AnimatedImageDrawable)

/**
 * Fully local, single asset set shared by both Homes. Play welcome, then one idle, then still.
 * Weather plays its own guide gesture once. Taps play one reaction, then still.
 * Invisible/background/reduced-motion always cancels it.
 */
@Composable
fun FarmMascotAnimation(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tapLabel: String,
    tapTag: String,
    bottomEnd: Boolean = false,
    weather: Boolean = false,
) {
    val imageAlignment = if (bottomEnd) Alignment.BottomEnd else Alignment.Center
    if (LocalInspectionMode.current) {
        Image(painterResource(R.drawable.farmer_mascot), null, modifier,
            contentScale = ContentScale.Fit, alignment = imageAlignment)
        return
    }

    val resources = LocalContext.current.resources
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var visible by remember { mutableStateOf(false) }
    val systemMotion = rememberMascotSystemMotion()
    val powerSaver = rememberFarmMascotPowerSaverActive()
    val allowed = farmMascotMotionAllowed(
        enabled, resumed, visible, systemMotion, powerSaver, LocalWindowInfo.current.isWindowFocused,
    )
    var welcomed by rememberSaveable(weather) { mutableStateOf(false) }
    var playback by remember(weather) { mutableStateOf(FarmMascotPlayback(welcomed = welcomed)) }
    var render by remember { mutableStateOf<MascotRender?>(null) }
    fun update(next: FarmMascotPlayback) {
        playback = next
        welcomed = next.welcomed
    }
    LaunchedEffect(allowed, weather) { update(playback.visibility(allowed, weather)) }

    LaunchedEffect(allowed, playback.revision) {
        val command = playback
        val res = command.phase.resource()
        if (!allowed || res == null) return@LaunchedEffect
        val drawable = withContext(Dispatchers.IO) { decodeFarmMascot(resources, res) }
        if (drawable == null) {
            update(playback.complete(command.revision, finished = false))
            return@LaunchedEffect
        }
        val completed = CompletableDeferred<Unit>()
        val callback = object : Animatable2.AnimationCallback() {
            override fun onAnimationEnd(drawable: Drawable?) { completed.complete(Unit) }
        }
        var finished = false
        try {
            drawable.registerAnimationCallback(callback)
            render = MascotRender(command.revision, drawable)
            // The AndroidView must first attach the requested drawable to an actual ImageView.
            withFrameNanos { }
            drawable.start()
            // All four animations are <10 seconds and repeatCount=0. Never wait indefinitely.
            finished = withTimeoutOrNull(12_000L) { completed.await(); true } ?: false
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: RuntimeException) {
            // A device WebP decoder can fail after construction. Keep the still mascot.
            finished = false
        } finally {
            runCatching { drawable.stop() }
            runCatching { drawable.unregisterAnimationCallback(callback) }
            if (render?.revision == command.revision) render = null
        }
        update(playback.complete(command.revision, finished))
    }

    Box(modifier.onGloballyPositioned { coords ->
        visible = coords.isAttached && !coords.boundsInWindow().isEmpty
    }) {
        val current = render?.takeIf { allowed && it.revision == playback.revision }?.drawable
        if (current == null) {
            Image(painterResource(R.drawable.farmer_mascot), null, Modifier.matchParentSize(),
                contentScale = ContentScale.Fit, alignment = imageAlignment)
        } else {
            AndroidView(
                modifier = Modifier.matchParentSize(),
                factory = { context ->
                    ImageView(context).apply {
                        scaleType = if (bottomEnd) ImageView.ScaleType.FIT_END else ImageView.ScaleType.FIT_CENTER
                        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        setImageDrawable(current)
                    }
                },
                update = { image -> if (image.drawable !== current) image.setImageDrawable(current) },
            )
        }
        if (allowed) Box(Modifier.matchParentSize().testTag(tapTag)
            .semantics { contentDescription = tapLabel }
            .clickable(role = Role.Button, onClickLabel = tapLabel) { update(playback.tap(allowed, weather)) })
    }
}
