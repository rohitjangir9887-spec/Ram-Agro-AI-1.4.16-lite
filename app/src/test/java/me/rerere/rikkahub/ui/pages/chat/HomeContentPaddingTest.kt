package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeContentPaddingTest {
    @Test fun measuredHomeDockReservesItsEntireHeightAndNormalChatStaysUnchanged() {
        assertEquals(226.dp, homeContentBottomPadding(true, 222.dp, 140.dp, 80.dp))
        assertEquals(320.dp, homeContentBottomPadding(true, 316.dp, 140.dp, 80.dp))
        assertEquals(220.dp, homeContentBottomPadding(true, 0.dp, 140.dp, 80.dp))
        assertEquals(140.dp, homeContentBottomPadding(false, 222.dp, 140.dp, 80.dp))
    }
}
