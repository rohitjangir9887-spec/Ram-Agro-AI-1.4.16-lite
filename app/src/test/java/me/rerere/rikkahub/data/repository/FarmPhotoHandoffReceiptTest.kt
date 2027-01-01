package me.rerere.rikkahub.data.repository

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.toMessageNode
import me.rerere.rikkahub.data.model.ChatAttachmentMetadataKeys
import me.rerere.rikkahub.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class FarmPhotoHandoffReceiptTest {
    private val id = Uuid.random()
    private val request = "Reviewed question"
    private val attached = UIMessagePart.Image("file:///app/upload/photo.jpg",
        buildJsonObject { put(ChatAttachmentMetadataKeys.FILE_ID, "fixture-attachment") })

    private fun turn(role: MessageRole = MessageRole.USER, messageId: Uuid = id,
        prompt: String = request, image: UIMessagePart.Image = attached) =
        UIMessage(id = messageId, role = role, parts = listOf(UIMessagePart.Text(prompt), image))

    private fun conversation(vararg turns: UIMessage) =
        Conversation.ofId(id = id, messages = turns.map { it.toMessageNode() })

    @Test fun onlyPersistedMatchingTurnAndAttachmentAcknowledgesLocalAcceptance() {
        assertEquals(FarmPhotoReceipt.MISSING, reviewedFarmPhotoReceipt(null, id, request))
        assertEquals(FarmPhotoReceipt.ACCEPTED, reviewedFarmPhotoReceipt(conversation(turn()), id, request))
        assertEquals(FarmPhotoReceipt.CONFLICT, reviewedFarmPhotoReceipt(conversation(), id, request))
        assertEquals(FarmPhotoReceipt.CONFLICT, reviewedFarmPhotoReceipt(conversation(turn(messageId = Uuid.random())), id, request))
        assertEquals(FarmPhotoReceipt.CONFLICT, reviewedFarmPhotoReceipt(conversation(turn(prompt = "different")), id, request))
        assertEquals(FarmPhotoReceipt.CONFLICT, reviewedFarmPhotoReceipt(conversation(turn(role = MessageRole.ASSISTANT)), id, request))
        assertEquals(FarmPhotoReceipt.CONFLICT, reviewedFarmPhotoReceipt(conversation(turn(image = attached.copy(metadata = null))), id, request))
    }

    @Test fun acceptedReplyOrEditedTurnDoesNotAuthorizeResendingOriginal() {
        val original = turn()
        val edited = turn(messageId = Uuid.random(), prompt = "Edited question")
        val node = original.toMessageNode().copy(messages = listOf(original, edited), selectIndex = 1)
        val updated = Conversation.ofId(id = id, messages = listOf(node, UIMessage.assistant("Reply").toMessageNode()))
        assertEquals(FarmPhotoReceipt.ACCEPTED, reviewedFarmPhotoReceipt(updated, id, request))
        assertEquals(FarmPhotoReceipt.CONFLICT, reviewedFarmPhotoReceipt(conversation(original, original), id, request))
    }
}
