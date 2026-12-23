package com.kozo.kozoedge.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ModelDao {
    @Query("SELECT * FROM models ORDER BY display_name ASC")
    fun observeAll(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models ORDER BY display_name ASC")
    suspend fun getAll(): List<ModelEntity>

    @Query("SELECT * FROM models WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ModelEntity?

    @Query("SELECT * FROM models WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ModelEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(model: ModelEntity)

    @Query("UPDATE models SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: ModelStatus)

    @Query("UPDATE models SET file_path = :filePath, size_bytes = :sizeBytes, status = :status WHERE id = :id")
    suspend fun updateDownloadResult(id: String, filePath: String, sizeBytes: Long, status: ModelStatus)

    @Query("DELETE FROM models WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY mode ASC, name ASC")
    fun observeAll(): Flow<List<PresetEntity>>

    @Query("SELECT * FROM presets WHERE mode = :mode ORDER BY name ASC")
    fun observeByMode(mode: ChatMode): Flow<List<PresetEntity>>

    @Query("SELECT * FROM presets ORDER BY mode ASC, name ASC")
    suspend fun getAll(): List<PresetEntity>

    @Query("SELECT * FROM presets WHERE mode = :mode ORDER BY name ASC")
    suspend fun getByMode(mode: ChatMode): List<PresetEntity>

    @Query("SELECT * FROM presets WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: PresetEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(presets: List<PresetEntity>)

    @Update
    suspend fun update(preset: PresetEntity)

    @Query("DELETE FROM presets WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE mode = :mode ORDER BY updated_at DESC")
    fun observeByMode(mode: ChatMode): Flow<List<ChatEntity>>

    @Query(
        """
        SELECT * FROM chats
        WHERE title LIKE '%' || :query || '%'
           OR COALESCE(summary, '') LIKE '%' || :query || '%'
        ORDER BY updated_at DESC
        """,
    )
    fun searchChats(query: String): Flow<List<ChatEntity>>

    @Query(
        """
        SELECT * FROM chats
        WHERE mode = :mode
          AND (title LIKE '%' || :query || '%'
               OR COALESCE(summary, '') LIKE '%' || :query || '%')
        ORDER BY updated_at DESC
        """,
    )
    fun searchChatsByMode(mode: ChatMode, query: String): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats ORDER BY updated_at DESC")
    suspend fun getAll(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE mode = :mode ORDER BY updated_at DESC")
    suspend fun getByMode(mode: ChatMode): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    suspend fun getById(chatId: String): ChatEntity?

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    fun observeById(chatId: String): Flow<ChatEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chat: ChatEntity)

    @Query("UPDATE chats SET title = :title, updated_at = :updatedAt WHERE id = :chatId")
    suspend fun updateTitle(chatId: String, title: String, updatedAt: Long)

    @Query("UPDATE chats SET model_id = :modelId, updated_at = :updatedAt WHERE id = :chatId")
    suspend fun updateModelId(chatId: String, modelId: String?, updatedAt: Long)

    @Query("UPDATE chats SET summary = :summary, updated_at = :updatedAt WHERE id = :chatId")
    suspend fun updateSummary(chatId: String, summary: String?, updatedAt: Long)

    @Query("UPDATE chats SET updated_at = :updatedAt WHERE id = :chatId")
    suspend fun touch(chatId: String, updatedAt: Long)

    @Query("DELETE FROM chats WHERE id = :chatId")
    suspend fun deleteById(chatId: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chat_id = :chatId ORDER BY created_at ASC, rowid ASC")
    fun observeForChat(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chat_id = :chatId ORDER BY created_at ASC, rowid ASC")
    suspend fun getForChat(chatId: String): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY created_at ASC, rowid ASC")
    suspend fun getAll(): List<MessageEntity>

    @Query(
        """
        SELECT * FROM (
            SELECT * FROM messages
            WHERE chat_id = :chatId
            ORDER BY created_at DESC, id DESC
            LIMIT :limit
        ) ORDER BY created_at ASC, id ASC
        """,
    )
    suspend fun getRecentForChat(chatId: String, limit: Int): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("UPDATE messages SET content = :content, token_count = :tokenCount WHERE id = :id")
    suspend fun updateContent(id: String, content: String, tokenCount: Int)

    @Query("DELETE FROM messages WHERE chat_id = :chatId")
    suspend fun deleteForChat(chatId: String)

    /**
     * Executes an FTS5 MATCH query strictly scoped to a target chat via [KozoEdgeFts.buildScopedSearchQuery].
     */
    @RawQuery
    suspend fun searchFtsRaw(query: RoomRawQuery): List<MessageEntity>
}

@Dao
interface ChatRefDao {
    @Query("SELECT * FROM chat_refs WHERE source_chat_id = :sourceChatId ORDER BY target_chat_id ASC")
    fun observeForSource(sourceChatId: String): Flow<List<ChatRefEntity>>

    @Query("SELECT * FROM chat_refs WHERE source_chat_id = :sourceChatId ORDER BY target_chat_id ASC")
    suspend fun getForSource(sourceChatId: String): List<ChatRefEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chatRef: ChatRefEntity)

    @Query("DELETE FROM chat_refs WHERE source_chat_id = :sourceChatId AND target_chat_id = :targetChatId")
    suspend fun delete(sourceChatId: String, targetChatId: String)

    @Query("DELETE FROM chat_refs WHERE source_chat_id = :sourceChatId")
    suspend fun deleteAllForSource(sourceChatId: String)
}
