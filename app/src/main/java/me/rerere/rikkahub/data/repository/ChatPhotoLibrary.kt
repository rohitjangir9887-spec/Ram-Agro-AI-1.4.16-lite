package me.rerere.rikkahub.data.repository

import java.io.File
import kotlin.uuid.Uuid

/** App-owned photo + exact still-saved conversation reference; no user path shown in the UI. */
internal data class ChatLibraryPhoto(
    val attachmentId: String,
    val chatId: Uuid,
    val chatTitle: String,
    val file: File,
    val updatedAt: Long,
) {
    val stableKey: String get() = "$attachmentId:$chatId"
}

internal data class ChatLibraryChat(val id: Uuid, val title: String, val updatedAt: Long)

/** Never resolve a network/content URI, sibling app file, traversal or escaping symlink. */
internal fun resolveChatLibraryFile(uploadDirectory: File, rawPath: String): File? {
    if (rawPath.isBlank()) return null
    return runCatching {
        val original = File(rawPath)
        if (!original.isAbsolute) return@runCatching null
        val root = uploadDirectory.canonicalFile
        val file = original.canonicalFile
        if (root.isDirectory && file != root && file.toPath().startsWith(root.toPath()) &&
            file.isFile && file.length() > 0L) file else null
    }.getOrNull()
}
