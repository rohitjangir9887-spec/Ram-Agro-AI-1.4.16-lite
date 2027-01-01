package me.rerere.rikkahub.ui.pages.chat

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.isInitialGreeting

internal enum class ChatBackAction { SYSTEM, CLOSE_SEARCH, CLOSE_SHARE, HOME, CONFIRM_TEMPORARY, CONFIRM_UNSENT }

/** The active Chat route is replaced in place, so system Back cannot restore Home by itself. */
internal fun chatBackAction(
    initialized: Boolean,
    drawerOrOverlayOpen: Boolean,
    keyboardOpen: Boolean,
    searching: Boolean,
    sharing: Boolean,
    hasMessages: Boolean,
    temporary: Boolean,
    unsent: Boolean,
): ChatBackAction = when {
    !initialized || drawerOrOverlayOpen || keyboardOpen -> ChatBackAction.SYSTEM
    searching -> ChatBackAction.CLOSE_SEARCH
    sharing -> ChatBackAction.CLOSE_SHARE
    temporary && (hasMessages || unsent) -> ChatBackAction.CONFIRM_TEMPORARY
    hasMessages || temporary -> ChatBackAction.HOME
    unsent -> ChatBackAction.CONFIRM_UNSENT
    else -> ChatBackAction.SYSTEM // actual empty Home uses normal Android Back
}

/** A custom preset-only root is still an initial chat; creating another identical preset on Back
 * would trap users in an endless loop. Actual user turns and real assistant-only content still exit to Home. */
internal fun chatHasReturnableContent(messages: List<UIMessage>, assistant: Assistant): Boolean {
    val presetIds = assistant.presetMessages.map { it.id }.toSet()
    return messages.any { message ->
        !message.isInitialGreeting() && message.id !in presetIds &&
            !(message.role == MessageRole.ASSISTANT && message.toContentText() in assistant.alternateGreetings)
    }
}

/** A pending local picker is bound to its initiating chat. An empty owner means
 * it is still in flight but its result must be discarded after navigation. */
internal fun localPhotoPickerOwnerAfterNavigation(requestOwner: String?, activeOwner: String): String? =
    if (requestOwner == null || requestOwner == activeOwner) requestOwner else ""

internal fun localPhotoPickerAcceptsResult(requestOwner: String?, activeOwner: String): Boolean =
    !requestOwner.isNullOrBlank() && requestOwner == activeOwner
