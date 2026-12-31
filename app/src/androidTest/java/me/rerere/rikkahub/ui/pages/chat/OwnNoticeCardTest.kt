package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

class OwnNoticeCardTest {
    @get:Rule val compose = createComposeRule()

    @Test fun showsActualOwnNoticeContentAndChannel() {
        compose.setContent {
            MaterialTheme {
                OwnNoticeCard(OwnNotice("Task completed", "Your requested reply", 1700000000000L, "Scheduled tasks"))
            }
        }
        compose.onNodeWithText("Task completed").assertExists()
        compose.onNodeWithText("Your requested reply").assertExists()
        compose.onNodeWithText("Scheduled tasks").assertExists()
    }
}
