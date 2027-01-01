package com.ramagro.ai.ui.components

/** Gate all WebP playback and tap reactions; power saving always wins. */
internal fun farmMascotMotionAllowed(
    enabled: Boolean,
    resumed: Boolean,
    visible: Boolean,
    systemMotion: Boolean,
    powerSaver: Boolean,
    focused: Boolean,
): Boolean = enabled && resumed && visible && systemMotion && !powerSaver && focused

internal enum class FarmMascotPhase { Still, Welcome, Idle, Tap, Weather }

/** A bounded local playback sequence; returning to visibility never restarts a consumed welcome. */
internal data class FarmMascotPlayback(
    val welcomed: Boolean = false,
    val phase: FarmMascotPhase = FarmMascotPhase.Still,
    val revision: Long = 0,
) {
    private fun next(to: FarmMascotPhase) = copy(welcomed = true, phase = to, revision = revision + 1)

    fun visibility(allowed: Boolean, weather: Boolean = false): FarmMascotPlayback = when {
        !allowed && phase != FarmMascotPhase.Still -> next(FarmMascotPhase.Still)
        allowed && !welcomed -> next(if (weather) FarmMascotPhase.Weather else FarmMascotPhase.Welcome)
        else -> this
    }

    fun tap(allowed: Boolean, weather: Boolean = false): FarmMascotPlayback {
        val reaction = if (weather) FarmMascotPhase.Weather else FarmMascotPhase.Tap
        return if (allowed && phase != reaction) next(reaction) else this
    }

    fun complete(playedRevision: Long, finished: Boolean): FarmMascotPlayback = when {
        playedRevision != revision || phase == FarmMascotPhase.Still -> this
        finished && phase == FarmMascotPhase.Welcome -> next(FarmMascotPhase.Idle)
        else -> next(FarmMascotPhase.Still)
    }
}
