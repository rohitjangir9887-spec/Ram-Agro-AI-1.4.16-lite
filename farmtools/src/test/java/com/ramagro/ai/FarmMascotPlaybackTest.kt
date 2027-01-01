package com.ramagro.ai

import com.ramagro.ai.ui.components.FarmMascotPhase
import com.ramagro.ai.ui.components.FarmMascotPlayback
import com.ramagro.ai.ui.components.farmMascotMotionAllowed
import org.junit.Assert.*
import org.junit.Test

class FarmMascotPlaybackTest {
    @Test fun welcomeAndIdleEachPlayOnlyOnce() {
        val initial = FarmMascotPlayback()
        assertSame(initial, initial.visibility(false))
        val welcome = initial.visibility(true)
        assertEquals(FarmMascotPhase.Welcome, welcome.phase)
        val idle = welcome.complete(welcome.revision, true)
        assertEquals(FarmMascotPhase.Idle, idle.phase)
        val still = idle.complete(idle.revision, true)
        assertEquals(FarmMascotPhase.Still, still.phase)
        assertEquals(still, still.visibility(false).visibility(true))
    }

    @Test fun reducedMotionOrInvisibilityStopsAndDoesNotReplay() {
        val welcome = FarmMascotPlayback().visibility(true)
        val stopped = welcome.visibility(false)
        assertEquals(FarmMascotPhase.Still, stopped.phase)
        assertTrue(stopped.welcomed)
        assertEquals(stopped, stopped.visibility(true))
        assertEquals(stopped, stopped.complete(welcome.revision, true))
        assertEquals(stopped, stopped.tap(false))
    }

    @Test fun batterySaverStopsCurrentPlaybackAndDoesNotReplayOnExit() {
        fun allowed(powerSaver: Boolean) = farmMascotMotionAllowed(
            enabled = true, resumed = true, visible = true,
            systemMotion = true, powerSaver = powerSaver, focused = true,
        )
        assertTrue(allowed(false))
        assertFalse(farmMascotMotionAllowed(false, true, true, true, false, true))
        assertFalse(farmMascotMotionAllowed(true, false, true, true, false, true))
        assertFalse(farmMascotMotionAllowed(true, true, false, true, false, true))
        assertFalse(farmMascotMotionAllowed(true, true, true, false, false, true))
        assertFalse(farmMascotMotionAllowed(true, true, true, true, false, false))
        val initial = FarmMascotPlayback()
        assertFalse(allowed(true))
        assertSame(initial, initial.visibility(allowed(true)))
        val welcome = initial.visibility(allowed(false))
        assertEquals(FarmMascotPhase.Welcome, welcome.phase)
        val stopped = welcome.visibility(allowed(true))
        assertEquals(FarmMascotPhase.Still, stopped.phase)
        assertEquals(stopped, stopped.tap(allowed(true)))
        assertEquals(stopped, stopped.complete(welcome.revision, true))
        assertEquals(stopped, stopped.visibility(allowed(false)))
        assertEquals(FarmMascotPhase.Tap, stopped.tap(allowed(false)).phase)
    }

    @Test fun tapInterruptsAndRepeatedTapCannotRestartAnActiveReaction() {
        val welcome = FarmMascotPlayback().visibility(true)
        val reaction = welcome.tap(true)
        assertEquals(FarmMascotPhase.Tap, reaction.phase)
        assertSame(reaction, reaction.tap(true))
        assertSame(reaction, reaction.complete(welcome.revision, true))
        val still = reaction.complete(reaction.revision, true)
        assertEquals(FarmMascotPhase.Still, still.phase)
        assertEquals(FarmMascotPhase.Tap, still.tap(true).phase)
    }

    @Test fun decodeOrTimeoutFailureReturnsToStillRatherThanRetrying() {
        val welcome = FarmMascotPlayback().visibility(true)
        val stopped = welcome.complete(welcome.revision, false)
        assertEquals(FarmMascotPhase.Still, stopped.phase)
        assertEquals(stopped, stopped.visibility(true))
    }
    @Test fun weatherDoesNotPlayGreetingOrIdleAndTapsAreFinite() {
        val weather = FarmMascotPlayback().visibility(true, weather = true)
        assertEquals(FarmMascotPhase.Weather, weather.phase)
        assertSame(weather, weather.tap(true, weather = true))
        val still = weather.complete(weather.revision, true)
        assertEquals(FarmMascotPhase.Still, still.phase)
        assertEquals(still, still.visibility(false, weather = true).visibility(true, weather = true))
        assertEquals(FarmMascotPhase.Weather, still.tap(true, weather = true).phase)
    }
}
