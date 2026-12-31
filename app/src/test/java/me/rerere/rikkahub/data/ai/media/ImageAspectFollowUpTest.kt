package me.rerere.rikkahub.data.ai.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ImageAspectRatio
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test

class ImageAspectFollowUpTest {
    private val previous = listOf(
        UIMessage.user("Create an image of a wheat field"),
        UIMessage(role = MessageRole.ASSISTANT, parts = listOf(
            UIMessagePart.Image("file:///app/upload/generated-photo.jpg"), UIMessagePart.Text("Image created."))),
    )

    @Test fun englishHindiAndHinglishRatioOnlyAreNotMeetingRequests() {
        listOf("1:1 me", "1 : 1 में", "square", "photo 1:1 me kar do", "फोटो 1:1 में कर दो").forEach {
            assertEquals(it, ImageAspectRatio.SQUARE, parseImageAspectFollowUp(it))
        }
        assertEquals(ImageAspectRatio.PORTRAIT, parseImageAspectFollowUp("9:16 me"))
        assertEquals(ImageAspectRatio.LANDSCAPE, parseImageAspectFollowUp("16:9"))
        listOf("1:1 chat", "1:1 meeting", "1:1 call", "we are already in a 1:1 chat", "1:1?", "send this photo").forEach {
            assertNull(it, parseImageAspectFollowUp(it))
        }
    }

    @Test fun contextualRatioChangesActualImageLocallyWithNoProviderOrDifferentConversation() = runBlocking {
        var calls = 0
        suspend fun adjust(history: List<UIMessage>, text: String, user: Boolean = true, hindi: Boolean = false,
                           attachments: List<UIMessagePart> = emptyList()) =
            directImageAspectFollowUp(listOf(UIMessagePart.Text(text)) + attachments, user, history, hindi) { url, ratio ->
                calls++
                assertEquals("file:///app/upload/generated-photo.jpg", url)
                assertEquals(ImageAspectRatio.SQUARE, ratio)
                "file:///app/upload/generated-resized.jpg"
            }

        val result = adjust(previous, "1:1 me", hindi = true).orEmpty()
        assertEquals(UIMessagePart.Image("file:///app/upload/generated-resized.jpg"), result.first())
        assertTrue((result.last() as UIMessagePart.Text).text.contains("मूल तस्वीर सुरक्षित"))
        assertNull(adjust(previous, "1:1 chat"))
        assertNull(adjust(emptyList(), "1:1 me"))
        assertNull(adjust(previous, "1:1 me", user = false))
        assertNull(adjust(previous + UIMessage.user("hi") + UIMessage.assistant("Hello"), "1:1 me"))
        assertEquals(1, calls)
        assertNotNull(adjust(emptyList(), "1:1 me", attachments = listOf(UIMessagePart.Image("file:///app/upload/generated-photo.jpg"))))
        assertEquals(2, calls)
        assertNull(adjust(emptyList(), "What is this?", attachments = listOf(UIMessagePart.Image("file:///app/upload/generated-photo.jpg"))))
        assertEquals(2, calls)
    }

    @Test fun failedOrAmbiguousGenerationNeverReplaysAndCropErrorIsOnlyAnHonestTextNote() = runBlocking {
        val failHistory = listOf(UIMessage.user("/image wheat"), UIMessage.assistant("Could not confirm the result"))
        var calls = 0
        val request = listOf(UIMessagePart.Text("1:1 me"))
        val fail = directImageAspectFollowUp(request, true, failHistory, false) { _, _ -> calls++; error("should not call") }
        assertTrue((fail?.single() as UIMessagePart.Text).text.contains("has not been repeated"))
        assertEquals(0, calls)
        val cropFailed = directImageAspectFollowUp(request, true, previous, false) { _, _ ->
            calls++; null
        }
        assertTrue((cropFailed?.single() as UIMessagePart.Text).text.contains("No NVIDIA request was submitted"))
        assertEquals(1, calls)
        assertTrue(runCatching {
            directImageAspectFollowUp(request, true, previous, false) { _, _ -> throw CancellationException() }
        }.exceptionOrNull() is CancellationException)
    }

    @Test fun cropBoundsUseExactAspectRatioWithoutStretchingOrChangingOriginal() {
        assertEquals(CenterCrop(120, 0, 480, 480), centerCropForRatio(720, 480, ImageAspectRatio.SQUARE))
        assertEquals(CenterCrop(225, 0, 270, 480), centerCropForRatio(720, 480, ImageAspectRatio.PORTRAIT))
        assertEquals(CenterCrop(0, 37, 720, 405), centerCropForRatio(720, 480, ImageAspectRatio.LANDSCAPE))
        assertNull(centerCropForRatio(0, 480, ImageAspectRatio.SQUARE))
    }
}
