package me.rerere.rikkahub.data.repository

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ChatPhotoLibraryTest {
    @Test fun acceptsOnlyExistingNonemptyFilesWithinDedicatedUploadDirectory() {
        val temp = Files.createTempDirectory("chat-library-test").toFile()
        try {
            val uploads = File(temp, "upload").apply { mkdir() }
            val good = File(uploads, "photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val other = File(temp, "private.jpg").apply { writeBytes(byteArrayOf(1)) }
            val empty = File(uploads, "empty.jpg").apply { createNewFile() }
            assertEquals(good.canonicalFile, resolveChatLibraryFile(uploads, good.absolutePath))
            assertNull(resolveChatLibraryFile(uploads, other.absolutePath))
            assertNull(resolveChatLibraryFile(uploads, File(uploads, "../private.jpg").absolutePath))
            assertNull(resolveChatLibraryFile(uploads, empty.absolutePath))
            assertNull(resolveChatLibraryFile(uploads, "https://example.invalid/photo.png"))
            assertNull(resolveChatLibraryFile(uploads, "content://media/photo"))
            assertNull(resolveChatLibraryFile(uploads, "photo.jpg"))
            assertNull(resolveChatLibraryFile(uploads, uploads.absolutePath))
            good.delete()
            assertNull(resolveChatLibraryFile(uploads, good.absolutePath))
        } finally { temp.deleteRecursively() }
    }
}
