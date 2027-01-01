package me.rerere.rikkahub.ui.components.chat

import org.junit.Assert.*
import org.junit.Test

class FarmShortcutPreferencesTest {
    @Test fun missingOrMalformedPreferencesKeepHomeAvailable() {
        assertEquals(emptySet<String>(), readHiddenFarmShortcuts { null })
        assertEquals(emptySet<String>(), readHiddenFarmShortcuts { throw ClassCastException("old type") })
        assertEquals(emptySet<String>(), readHiddenFarmShortcuts { throw SecurityException("storage denied") })
    }

    @Test fun readCopiesOnlyKnownKeysWithoutMutatingSource() {
        val original = mutableSetOf("market", "unknown")
        val result = readHiddenFarmShortcuts { original }
        assertEquals(setOf("market"), result)
        assertEquals(setOf("market", "unknown"), original)
        original.clear()
        assertEquals(setOf("market"), result)
    }

    @Test fun writeCopiesKnownKeysAndReturnsActualResult() {
        val original = mutableSetOf("natural", "unknown")
        assertTrue(saveHiddenFarmShortcuts(original) { value ->
            assertEquals(setOf("natural"), value)
            assertNotSame(original, value)
            true
        })
        assertEquals(setOf("natural", "unknown"), original)
        assertFalse(saveHiddenFarmShortcuts(original) { false })
    }

    @Test fun writeFailuresDoNotCrashHomeOrClaimSuccess() {
        assertFalse(saveHiddenFarmShortcuts(setOf("photo")) { throw IllegalStateException("write failed") })
        assertFalse(saveHiddenFarmShortcuts(setOf("remind")) { throw SecurityException("storage denied") })
    }
}
