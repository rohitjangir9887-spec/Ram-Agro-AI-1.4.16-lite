package me.rerere.rikkahub.ui.pages.onboarding

import android.app.Application
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OnboardingDisplayNameTest {
    @Test fun savesOnlyExistingProfileNicknameIncludingHindi() {
        val before = Settings()
        val updated = before.withOnboardingDisplayName("  किसान रोहित  ")
        assertEquals("किसान रोहित", updated.displaySetting.userNickname)
        assertEquals(before.copy(displaySetting = before.displaySetting.copy(userNickname = "किसान रोहित")), updated)
        assertEquals(before.setupCompleted, updated.setupCompleted)
    }
    @Test fun blankOrControlOnlyInputNeverErasesExistingName() {
        val before = Settings().withOnboardingDisplayName("Rohit")
        assertSame(before, before.withOnboardingDisplayName("  "))
        assertSame(before, before.withOnboardingDisplayName("\n\t"))
    }
    @Test fun inputIsBoundedAndControlCharactersRemoved() {
        val after = Settings().withOnboardingDisplayName("A\nB" + "x".repeat(100))
        assertEquals(ONBOARDING_NAME_MAX_LENGTH, after.displaySetting.userNickname.length)
        assertTrue(after.displaySetting.userNickname.startsWith("AB"))
        assertFalse(after.displaySetting.userNickname.any { it.isISOControl() })
    }
}
