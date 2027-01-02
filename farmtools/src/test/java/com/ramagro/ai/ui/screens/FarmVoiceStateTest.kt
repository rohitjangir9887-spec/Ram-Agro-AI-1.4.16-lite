package com.ramagro.ai.ui.screens

import org.junit.Assert.*
import org.junit.Test

class FarmVoiceStateTest {
    @Test fun permissionDoesNotStartIfDeniedOrBackgrounded() {
        val pending = FarmVoiceState().begin(FarmVoiceMode.Device, false)
        assertEquals(FarmVoicePhase.Permission, pending.phase)
        assertFalse(pending.activeMic)
        assertEquals(FarmVoiceError.Permission, pending.permission(pending.epoch, false, true).error)
        assertEquals(FarmVoiceError.Interrupted, pending.permission(pending.epoch, true, false).error)
        assertEquals(FarmVoicePhase.Starting, pending.permission(pending.epoch, true, true).phase)
    }
    @Test fun onlyActualPartialAndFinalTextAreShownAndNotUsableWhileListening() {
        val started = FarmVoiceState().edit("Crop question").begin(FarmVoiceMode.Device, true)
        val id = started.epoch
        val listening = started.ready(id).partial(id, "soil")
        assertEquals("Crop question soil", listening.transcript)
        assertFalse(listening.canUse)
        val final = listening.partial(id, "soil moisture").result(id, "soil moisture today")
        assertEquals("Crop question soil moisture today", final.transcript)
        assertTrue(final.canUse)
        assertEquals("Edited", final.edit("Edited").transcript)
    }
    @Test fun interruptedOrTimedOutAttemptCannotReviveThroughLateCallback() {
        val started = FarmVoiceState().begin(FarmVoiceMode.Device, true)
        val id = started.epoch
        val partial = started.ready(id).partial(id, "partial").stop(id)
        val interrupted = partial.fail(id, FarmVoiceError.Timeout)
        assertTrue(interrupted.canUse)
        assertFalse(interrupted.activeMic)
        assertEquals("partial", interrupted.transcript)
        assertEquals(interrupted, interrupted.result(id, "late"))
        val retried = interrupted.begin(FarmVoiceMode.System, true)
        assertNotEquals(id, retried.epoch)
        assertEquals(retried, retried.ready(id))
        assertEquals(FarmVoiceMode.System, retried.mode)
    }
    @Test fun duplicateStartAndUnrealRmsCannotAlterActiveSession() {
        val started = FarmVoiceState().begin(FarmVoiceMode.Device, true)
        val id = started.epoch
        assertEquals(started, started.begin(FarmVoiceMode.System, true))
        val listening = started.ready(id)
        assertEquals(listening, listening.volume(id, Float.NaN))
        assertEquals(1f, listening.volume(id, 100f).rms, 0f)
        assertEquals(0f, listening.volume(id, -100f).rms, 0f)
        assertEquals(1200, listening.partial(id, "x".repeat(1300)).transcript.length)
    }
    @Test fun localeMustActuallyBeInstalledAndNeverUsesWrongRegion() {
        assertTrue(farmVoiceHasInstalledLanguage("hi-IN", listOf("hi_IN")))
        assertTrue(farmVoiceHasInstalledLanguage("en-IN", listOf("en")))
        assertFalse(farmVoiceHasInstalledLanguage("en-IN", listOf("en-US")))
        assertFalse(farmVoiceHasInstalledLanguage("hi-IN", emptyList()))
    }
    @Test fun noRecognitionNeverFabricatesTextOrPermitsSubmission() {
        val started = FarmVoiceState().begin(FarmVoiceMode.Device, true)
        val failed = started.result(started.epoch, " ")
        assertEquals(FarmVoiceError.NoSpeech, failed.error)
        assertFalse(failed.canUse)
        assertEquals("", failed.transcript)
    }
}
