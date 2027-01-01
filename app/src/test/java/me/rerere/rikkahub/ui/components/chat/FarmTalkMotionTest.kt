package me.rerere.rikkahub.ui.components.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class FarmTalkMotionTest {
    @Test
    fun onlyVisibleFocusedMotionOutsidePowerSaverAnimates() {
        // Include all 16 combinations so no one disabled gate can be overridden by others.
        for (parent in listOf(false, true)) {
            for (visible in listOf(false, true)) {
                for (focused in listOf(false, true)) {
                    for (powerSaver in listOf(false, true)) {
                        assertEquals(
                            "parent=$parent visible=$visible focused=$focused powerSaver=$powerSaver",
                            parent && visible && focused && !powerSaver,
                            farmTalkMotionAllowed(parent, visible, focused, powerSaver),
                        )
                    }
                }
            }
        }
    }
}
