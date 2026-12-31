package com.ramagro.ai

import com.ramagro.ai.ui.components.FarmMascotPhase
import com.ramagro.ai.ui.components.FarmMascotPlayback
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
