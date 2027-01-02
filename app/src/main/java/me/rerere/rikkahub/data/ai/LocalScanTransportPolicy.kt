package me.rerere.rikkahub.data.ai


/** Fail closed on any original-owner, conversation or durable receipt mismatch. */
internal fun localScanTransportAllowed(
    photoOwners: Set<String>,
    activeConversation: String?,
    localConversation: Boolean,
    receiptAllowed: Boolean,
    attachmentAllowed: Boolean,
): Boolean {
    if (!attachmentAllowed) return false
    if (photoOwners.isNotEmpty() && (!localConversation || activeConversation == null ||
            activeConversation !in photoOwners)) return false
    return if (localConversation || photoOwners.isNotEmpty()) receiptAllowed else true
}
