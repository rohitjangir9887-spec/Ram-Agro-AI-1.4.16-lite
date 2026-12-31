package me.rerere.rikkahub.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import me.rerere.rikkahub.data.db.entity.ChatAttachmentEntity

/** Narrow projection: no OCR text, message content, unused device files or deleted rows. */
data class SavedChatPhotoRow(
    val attachmentId: String,
    val filePath: String,
    val chatId: String,
    val chatTitle: String,
    val updatedAt: Long,
    val createdAt: Long,
)

@Dao
interface ChatAttachmentDao {
    @Query("""
        SELECT a.id AS attachmentId, a.file_path AS filePath, c.id AS chatId, c.title AS chatTitle,
               c.update_at AS updatedAt, a.created_at AS createdAt
        FROM chat_attachment a
        INNER JOIN conversation_attachment_ref r ON r.attachment_id = a.id
        INNER JOIN ConversationEntity c ON c.id = r.conversation_id
        WHERE a.deleted = 0 AND a.kind = 'IMAGE' AND a.mime LIKE 'image/%' AND a.file_path != ''
        ORDER BY c.update_at DESC, a.created_at DESC, a.id, c.id
    """)
    fun observeSavedChatPhotos(): Flow<List<SavedChatPhotoRow>>

    @Query("""
        SELECT a.id AS attachmentId, a.file_path AS filePath, c.id AS chatId, c.title AS chatTitle,
               c.update_at AS updatedAt, a.created_at AS createdAt
        FROM chat_attachment a
        INNER JOIN conversation_attachment_ref r ON r.attachment_id = a.id
        INNER JOIN ConversationEntity c ON c.id = r.conversation_id
        WHERE a.deleted = 0 AND a.kind = 'IMAGE' AND a.mime LIKE 'image/%' AND a.file_path != ''
          AND a.id = :attachmentId AND c.id = :chatId
        LIMIT 1
    """)
    suspend fun getSavedChatPhoto(attachmentId: String, chatId: String): SavedChatPhotoRow?

    @Query("SELECT * FROM chat_attachment")
    fun observeAll(): Flow<List<ChatAttachmentEntity>>

    @Query("SELECT * FROM chat_attachment")
    suspend fun getAll(): List<ChatAttachmentEntity>

    @Query("SELECT * FROM chat_attachment WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ChatAttachmentEntity?

    @Query("SELECT * FROM chat_attachment WHERE file_path = :filePath LIMIT 1")
    suspend fun getByFilePath(filePath: String): ChatAttachmentEntity?

    @Query("SELECT * FROM chat_attachment WHERE sha256 = :sha256 AND deleted = 0 LIMIT 1")
    suspend fun getActiveBySha256(sha256: String): ChatAttachmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ChatAttachmentEntity)

    @Update
    suspend fun update(entity: ChatAttachmentEntity)

    @Query("DELETE FROM chat_attachment WHERE id = :id")
    suspend fun deleteById(id: String)
}
