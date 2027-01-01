package me.rerere.rikkahub.data.repository

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.chatAttachmentId
import kotlin.uuid.Uuid

/** Receipt is the actual persisted user turn, not a loading flag or a generation job. */
internal enum class FarmPhotoReceipt { MISSING, ACCEPTED, CONFLICT }

internal fun reviewedFarmPhotoReceipt(
    conversation: Conversation?,
    requestId: Uuid,
    request: String,
): FarmPhotoReceipt {
    if (conversation == null) return FarmPhotoReceipt.MISSING
    if (conversation.id != requestId) return FarmPhotoReceipt.CONFLICT
    // A farmer may have edited or regenerated the turn; find the original version too.
    val turn = conversation.messageNodes.flatMap { it.messages }
        .filter { it.id == requestId }.singleOrNull() ?: return FarmPhotoReceipt.CONFLICT
    val text = turn.parts.filterIsInstance<UIMessagePart.Text>().singleOrNull()
    val image = turn.parts.filterIsInstance<UIMessagePart.Image>().singleOrNull()
    return if (turn.role == MessageRole.USER && turn.parts.size == 2 && text?.text == request &&
        !image?.chatAttachmentId().isNullOrBlank()
    ) FarmPhotoReceipt.ACCEPTED else FarmPhotoReceipt.CONFLICT
}
