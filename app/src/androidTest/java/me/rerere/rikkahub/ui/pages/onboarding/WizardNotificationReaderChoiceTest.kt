package me.rerere.rikkahub.ui.pages.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WizardNotificationReaderChoiceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun optionalAccessOpensSettingsOnlyAfterExplicitClick() {
        var opened = 0
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.wizard_notification_reader_settings)
        compose.setContent { MaterialTheme { WizardNotificationReaderChoice(false) { opened++ } } }
        compose.waitForIdle()
        assertEquals(0, opened)
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
