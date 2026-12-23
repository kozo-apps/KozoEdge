package com.kozo.kozoedge.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import kotlinx.serialization.Serializable

@Serializable
enum class ModelStatus {
    DOWNLOADING,
    READY,
    MISSING,
}

@Serializable
enum class ChatMode {
    CHAT,
    K_AI,
}

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
}

@Serializable
enum class ChatRefMode {
    RECENT,
    SUMMARY,
    SEARCH,
}

@Serializable
@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "source_url")
    val sourceUrl: String?,
    @ColumnInfo(name = "status")
    val status: ModelStatus,
    @ColumnInfo(name = "max_context_tokens")
    val maxContextTokens: Int = DEFAULT_MAX_CONTEXT_TOKENS,
    @ColumnInfo(name = "supports_thinking", defaultValue = "0")
    val supportsThinking: Boolean = false,
    @ColumnInfo(name = "supports_vision", defaultValue = "0")
    val supportsVision: Boolean = false,
    @ColumnInfo(name = "min_ram_gb", defaultValue = "4")
    val minRamGb: Int = 4,
) {
    companion object {
        const val DEFAULT_MAX_CONTEXT_TOKENS = 4096
    }
}

@Serializable
@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "mode", defaultValue = "'CHAT'")
    val mode: ChatMode = ChatMode.CHAT,
    @ColumnInfo(name = "system_prompt")
    val systemPrompt: String,
    // Nullable soft reference to models.id — never a strict FK so deleting a model never deletes presets.
    @ColumnInfo(name = "default_model_id")
    val defaultModelId: String?,
)

@Serializable
@Entity(
    tableName = "chats",
    indices = [
        Index(value = ["updated_at"]),
        Index(value = ["model_id"]),
        Index(value = ["mode", "updated_at"]),
    ],
)
data class ChatEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "mode", defaultValue = "'CHAT'")
    val mode: ChatMode = ChatMode.CHAT,
    @ColumnInfo(name = "title")
    val title: String,
    // Nullable soft reference to models.id — never a cascading FK so chats stay readable if a model is removed.
    @ColumnInfo(name = "model_id")
    val modelId: String?,
    // Snapshot copied from preset or custom input at chat creation time; isolated from later preset edits.
    @ColumnInfo(name = "system_prompt")
    val systemPrompt: String,
    @ColumnInfo(name = "summary")
    val summary: String?,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Serializable
@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["chat_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["chat_id", "created_at"]),
    ],
)
data class MessageEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "chat_id")
    val chatId: String,
    @ColumnInfo(name = "role")
    val role: MessageRole,
    @ColumnInfo(name = "content")
    val content: String,
    @ColumnInfo(name = "thought_content")
    val thoughtContent: String? = null,
    // Nullable soft reference tracking which model authored an assistant reply.
    @ColumnInfo(name = "model_id")
    val modelId: String?,
    @ColumnInfo(name = "ttft_ms")
    val ttftMs: Long? = null,
    @ColumnInfo(name = "tokens_per_sec")
    val tokensPerSec: Double? = null,
    @ColumnInfo(name = "attachment_path")
    val attachmentPath: String? = null,
    @ColumnInfo(name = "token_count")
    val tokenCount: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Serializable
@Entity(
    tableName = "chat_refs",
    primaryKeys = ["source_chat_id", "target_chat_id"],
    foreignKeys = [
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_chat_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ChatEntity::class,
            parentColumns = ["id"],
            childColumns = ["target_chat_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["source_chat_id"]),
        Index(value = ["target_chat_id"]),
    ],
)
data class ChatRefEntity(
    @ColumnInfo(name = "source_chat_id")
    val sourceChatId: String,
    @ColumnInfo(name = "target_chat_id")
    val targetChatId: String,
    @ColumnInfo(name = "mode")
    val mode: ChatRefMode = ChatRefMode.SUMMARY,
)

class KozoEdgeConverters {
    @TypeConverter
    fun fromModelStatus(status: ModelStatus): String = status.name

    @TypeConverter
    fun toModelStatus(value: String): ModelStatus = ModelStatus.valueOf(value)

    @TypeConverter
    fun fromChatMode(mode: ChatMode): String = mode.name

    @TypeConverter
    fun toChatMode(value: String): ChatMode = ChatMode.valueOf(value)

    @TypeConverter
    fun fromMessageRole(role: MessageRole): String = role.name

    @TypeConverter
    fun toMessageRole(value: String): MessageRole = MessageRole.valueOf(value)

    @TypeConverter
    fun fromChatRefMode(mode: ChatRefMode): String = mode.name

    @TypeConverter
    fun toChatRefMode(value: String): ChatRefMode = ChatRefMode.valueOf(value)
}
