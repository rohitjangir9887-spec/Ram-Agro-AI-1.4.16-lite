package me.rerere.rikkahub.ui.hooks

import android.app.Application
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 35], application = Application::class)
class PremiumHapticsSafetyTest {
    private class Feedback(private val throws: Boolean = false) : HapticFeedback {
        var calls = 0
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            calls++
            if (throws) throw SecurityException("simulated OEM failure")
        }
    }

    private val patterns = listOf(
        HapticPattern.Tick, HapticPattern.Pop, HapticPattern.Thud, HapticPattern.Buildup,
        HapticPattern.Success, HapticPattern.Error, HapticPattern.DragStart, HapticPattern.DragEnd,
        HapticPattern.Send, HapticPattern.ScrollEdge, HapticPattern.Selection, HapticPattern.Cancel,
    )

    @Test fun failingFeedbackDoesNotAbortClickHandlers() {
        val feedback = Feedback(throws = true)
        val haptics = PremiumHaptics(feedback, vibrator = null, enabled = true)
        var completedClicks = 0
        patterns.forEach {
            haptics.perform(it)
            completedClicks++
        }
        assertEquals(patterns.size, completedClicks)
        assertEquals(patterns.size, feedback.calls)
    }

    @Test fun availableFeedbackStillRunsOncePerRequest() {
        val feedback = Feedback()
        val haptics = PremiumHaptics(feedback, vibrator = null, enabled = true)
        patterns.forEach(haptics::perform)
        assertEquals(patterns.size, feedback.calls)
    }

    @Test fun disabledFeedbackNeverInvokesPlatform() {
        val feedback = Feedback(throws = true)
        val haptics = PremiumHaptics(feedback, vibrator = null, enabled = false)
        patterns.forEach(haptics::perform)
        assertEquals(0, feedback.calls)
    }
}
