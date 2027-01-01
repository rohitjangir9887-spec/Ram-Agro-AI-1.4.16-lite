package me.rerere.rikkahub.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatBackPolicyTest {
    @Test fun localPhotoResultBelongsOnlyToInitiatingChat() {
        org.junit.Assert.assertTrue(localPhotoPickerAcceptsResult("a", "a"))
        org.junit.Assert.assertFalse(localPhotoPickerAcceptsResult("a", "b"))
        org.junit.Assert.assertFalse(localPhotoPickerAcceptsResult(null, "a"))
        assertEquals("a", localPhotoPickerOwnerAfterNavigation("a", "a"))
        val abandoned = localPhotoPickerOwnerAfterNavigation("a", "b")
        assertEquals("", abandoned)
        org.junit.Assert.assertFalse(localPhotoPickerAcceptsResult(localPhotoPickerOwnerAfterNavigation(abandoned, "a"), "a"))
        assertEquals(null, localPhotoPickerOwnerAfterNavigation(null, "a"))
    }

    @Test fun invalidLaunchTargetsNeverReachStrictUuidParsing() {
        val home = me.rerere.rikkahub.Screen.Chat(id = kotlin.uuid.Uuid.random().toString())
        fun open(id: String?) = me.rerere.rikkahub.determineInitialChatScreen(home, id, null)
        listOf(null, "", " ", "old-conversation", "null").forEach { assertEquals(home, open(it)) }
        val id = kotlin.uuid.Uuid.random().toString()
        assertEquals(id, open(id).id)
    }

    private fun action(messages: Boolean = false, temp: Boolean = false, draft: Boolean = false,
                       search: Boolean = false, share: Boolean = false, keyboard: Boolean = false,
                       drawer: Boolean = false, ready: Boolean = true) =
        chatBackAction(ready, drawer, keyboard, search, share, messages, temp, draft)

    @Test fun trueEmptyHomeUsesSystemButActiveChatReturnsHome() {
        assertEquals(ChatBackAction.SYSTEM, action())
        assertEquals(ChatBackAction.HOME, action(messages = true))
        assertEquals(ChatBackAction.HOME, action(messages = true, draft = true))
    }

    @Test fun keyboardAndDrawerRemainInControlAndSearchShareCloseFirst() {
        assertEquals(ChatBackAction.SYSTEM, action(messages = true, keyboard = true))
        assertEquals(ChatBackAction.SYSTEM, action(messages = true, drawer = true))
        assertEquals(ChatBackAction.SYSTEM, action(messages = true, ready = false))
        assertEquals(ChatBackAction.CLOSE_SEARCH, action(messages = true, search = true))
        assertEquals(ChatBackAction.CLOSE_SHARE, action(messages = true, share = true))
    }

    @Test fun temporaryAndUnsentLocalDraftRequireExplicitChoice() {
        assertEquals(ChatBackAction.CONFIRM_TEMPORARY, action(messages = true, temp = true))
        assertEquals(ChatBackAction.CONFIRM_TEMPORARY, action(temp = true, draft = true))
        assertEquals(ChatBackAction.CONFIRM_UNSENT, action(draft = true))
        assertEquals(ChatBackAction.HOME, action(temp = true))
    }
    @Test fun presetOnlyRootDoesNotLoopBackToAnotherIdenticalPreset() {
        val preset = me.rerere.ai.ui.UIMessage.assistant("Welcome")
        val assistant = me.rerere.rikkahub.data.model.Assistant(presetMessages = listOf(preset))
        org.junit.Assert.assertFalse(chatHasReturnableContent(listOf(preset), assistant))
        org.junit.Assert.assertTrue(chatHasReturnableContent(listOf(preset, me.rerere.ai.ui.UIMessage.user("Hello")), assistant))
        org.junit.Assert.assertTrue(chatHasReturnableContent(listOf(me.rerere.ai.ui.UIMessage.assistant("A real reply")), assistant))
    }
}
