package me.rerere.rikkahub.ui.pages.weather

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherVisualMotionTest {
    private fun allowed(
        visible: Boolean = true,
        resumed: Boolean = true,
        windowFocused: Boolean = true,
        appMotionEnabled: Boolean = true,
        reduceMotion: Boolean = false,
        powerSaver: Boolean = false,
        systemAnimatorsEnabled: Boolean = true,
    ) = weatherVisualMotionAllowed(
        visible, resumed, windowFocused, appMotionEnabled, reduceMotion, powerSaver, systemAnimatorsEnabled,
    )

    @Test
    fun allLocalGatesPermitMotion() = assertTrue(allowed())

    @Test
    fun offscreenNeverAnimates() = assertFalse(allowed(visible = false))

    @Test
    fun backgroundNeverAnimates() = assertFalse(allowed(resumed = false))

    @Test
    fun unfocusedWindowNeverAnimates() = assertFalse(allowed(windowFocused = false))

    @Test
    fun applicationOptOutNeverAnimates() = assertFalse(allowed(appMotionEnabled = false))

    @Test
    fun reduceMotionAlwaysWins() = assertFalse(allowed(reduceMotion = true))

    @Test
    fun powerSaverAlwaysWins() = assertFalse(allowed(powerSaver = true))

    @Test
    fun disabledSystemAnimatorsAlwaysWins() = assertFalse(allowed(systemAnimatorsEnabled = false))
}
