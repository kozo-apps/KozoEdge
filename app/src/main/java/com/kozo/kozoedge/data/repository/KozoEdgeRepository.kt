package com.kozo.kozoedge.data.repository

import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatRefEntity
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.KozoEdgeDatabase
import com.kozo.kozoedge.data.db.KozoEdgeFts
import com.kozo.kozoedge.data.db.MessageEntity
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.data.db.PresetType
import com.kozo.kozoedge.data.db.StarterPresets
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.AppSettingsRepository
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.ResolvedChatReference
import com.kozo.kozoedge.domain.TokenEstimator
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class KozoEdgeBackupSnapshot(
    val schemaVersion: Int,
    val exportedAtEpochMs: Long,
    val models: List<ModelEntity>,
    val presets: List<PresetEntity>,
    val chats: List<ChatEntity>,
    val messages: List<MessageEntity>,
)

class KozoEdgeRepository(
    private val database: KozoEdgeDatabase,
    private val settingsStore: AppSettingsRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val modelDao = database.modelDao()
    private val presetDao = database.presetDao()
    private val chatDao = database.chatDao()
    private val messageDao = database.messageDao()
    private val chatRefDao = database.chatRefDao()

    private val json = Json { prettyPrint = true }

    // --- Settings ---

    val settingsFlow: Flow<AppSettings> = settingsStore.settingsFlow

    suspend fun getSettings(): AppSettings = settingsStore.getSettings()
    suspend fun setDefaultModelId(modelId: String?) = settingsStore.setDefaultModelId(modelId)
    suspend fun setAutoUnloadOnBackground(enabled: Boolean) = settingsStore.setAutoUnloadOnBackground(enabled)
    suspend fun setOutputReserveTokens(tokens: Int) = settingsStore.setOutputReserveTokens(tokens)
    suspend fun setPreferredBackend(backend: PreferredBackend) = settingsStore.setPreferredBackend(backend)
    suspend fun setEnableThinking(enabled: Boolean) = settingsStore.setEnableThinking(enabled)
    suspend fun setCpuThreadCount(threads: Int) = settingsStore.setCpuThreadCount(threads)
    suspend fun setMaxContextOverrideTokens(tokens: Int) = settingsStore.setMaxContextOverrideTokens(tokens)

    // --- Initialization ---

    suspend fun seedStarterPresetsIfNeeded() {
        if (presetDao.getAll().isEmpty()) {
            presetDao.insertAllIgnore(StarterPresets.ALL)
        }
    }

    // --- Models ---

    fun observeModels(): Flow<List<ModelEntity>> = modelDao.observeAll()
    suspend fun getModels(): List<ModelEntity> = modelDao.getAll()
    suspend fun getModelById(id: String): ModelEntity? = modelDao.getById(id)
    suspend fun upsertModel(model: ModelEntity) = modelDao.upsert(model)
    suspend fun updateModelStatus(id: String, status: ModelStatus) = modelDao.updateStatus(id, status)
    suspend fun updateModelDownloadResult(
        id: String,
        filePath: String,
        sizeBytes: Long,
        status: ModelStatus,
    ) = modelDao.updateDownloadResult(id, filePath, sizeBytes, status)

    suspend fun deleteModelRecord(id: String) {
        modelDao.deleteById(id)
        if (settingsStore.getSettings().defaultModelId == id) {
            settingsStore.setDefaultModelId(null)
        }
    }

    // --- Presets ---

    fun observePresets(): Flow<List<PresetEntity>> = presetDao.observeAll()
    suspend fun getPresets(): List<PresetEntity> = presetDao.getAll()
    suspend fun getPresetById(id: String): PresetEntity? = presetDao.getById(id)

    suspend fun savePreset(
        id: String? = null,
        name: String,
        type: PresetType,
        systemPrompt: String,
        defaultModelId: String?,
    ): PresetEntity {
        val entity = PresetEntity(
            id = id ?: UUID.randomUUID().toString(),
            name = name.trim(),
            type = type,
            systemPrompt = systemPrompt.trim(),
            defaultModelId = defaultModelId?.takeIf { it.isNotBlank() },
        )
        presetDao.upsert(entity)
        return entity
    }

    suspend fun deletePreset(id: String) = presetDao.deleteById(id)

    // --- Chats ---

    fun observeChats(searchQuery: String = ""): Flow<List<ChatEntity>> {
        val q = searchQuery.trim()
        return if (q.isEmpty()) chatDao.observeAll() else chatDao.searchChats(q)
    }

    fun observeChat(chatId: String): Flow<ChatEntity?> = chatDao.observeById(chatId)
    suspend fun getChat(chatId: String): ChatEntity? = chatDao.getById(chatId)
    suspend fun getAllChats(): List<ChatEntity> = chatDao.getAll()

    /**
     * Creates a new chat, snapshotting [preset.systemPrompt] (or custom [customSystemPrompt])
     * into `chats.system_prompt` so future edits to the preset never mutate this chat.
     */
    suspend fun createChat(
        title: String,
        preset: PresetEntity? = null,
        customSystemPrompt: String? = null,
        explicitModelId: String? = null,
    ): ChatEntity {
        val snapshotPrompt = when {
            !customSystemPrompt.isNullOrBlank() -> customSystemPrompt.trim()
            preset != null -> preset.systemPrompt
            else -> StarterPresets.ALL.first().systemPrompt
        }
        val chosenModelId = explicitModelId?.takeIf { it.isNotBlank() }
            ?: preset?.defaultModelId?.takeIf { it.isNotBlank() }

        val chat = ChatEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifBlank { "New Chat" },
            modelId = chosenModelId,
            systemPrompt = snapshotPrompt,
            summary = null,
            updatedAt = clock(),
        )
        chatDao.upsert(chat)
        return chat
    }

    suspend fun updateChatTitle(chatId: String, title: String) {
        chatDao.updateTitle(chatId, title.trim().ifBlank { "Untitled Chat" }, clock())
    }

    suspend fun updateChatModel(chatId: String, modelId: String?) {
        chatDao.updateModelId(chatId, modelId, clock())
    }

    suspend fun updateChatSummary(chatId: String, summary: String?) {
        chatDao.updateSummary(chatId, summary?.trim()?.takeIf { it.isNotEmpty() }, clock())
    }

    suspend fun deleteChat(chatId: String) {
        chatDao.deleteById(chatId)
    }

    // --- Messages ---

    fun observeMessages(chatId: String): Flow<List<MessageEntity>> = messageDao.observeForChat(chatId)
    suspend fun getMessages(chatId: String): List<MessageEntity> = messageDao.getForChat(chatId)

    suspend fun appendMessage(
        chatId: String,
        role: MessageRole,
        content: String,
        modelId: String? = null,
    ): MessageEntity {
        val now = clock()
        val message = MessageEntity(
            id = UUID.randomUUID().toString(),
            chatId = chatId,
            role = role,
            content = content,
            modelId = modelId,
            tokenCount = TokenEstimator.estimateMessageTokens(content),
            createdAt = now,
        )
        messageDao.insert(message)
        chatDao.touch(chatId, now)
        return message
    }

    suspend fun updateMessageContent(messageId: String, content: String) {
        messageDao.updateContent(
            id = messageId,
            content = content,
            tokenCount = TokenEstimator.estimateMessageTokens(content),
        )
    }

    // --- Cross-Chat References (Opt-In Only) ---

    fun observeChatRefs(sourceChatId: String): Flow<List<ChatRefEntity>> =
        chatRefDao.observeForSource(sourceChatId)

    suspend fun getChatRefs(sourceChatId: String): List<ChatRefEntity> =
        chatRefDao.getForSource(sourceChatId)

    suspend fun attachChatRef(
        sourceChatId: String,
        targetChatId: String,
        mode: ChatRefMode = ChatRefMode.SUMMARY,
    ) {
        if (sourceChatId == targetChatId) return
        chatRefDao.upsert(
            ChatRefEntity(
                sourceChatId = sourceChatId,
                targetChatId = targetChatId,
                mode = mode,
            ),
        )
    }

    suspend fun detachChatRef(sourceChatId: String, targetChatId: String) {
        chatRefDao.delete(sourceChatId, targetChatId)
    }

    /**
     * Resolves attached `chat_refs` into bounded read-only excerpts for [PromptBuilder].
     * - `SUMMARY`: uses `targetChat.summary`
     * - `RECENT`: uses last [recentMessageLimit] turns from `target_chat_id`
     * - `SEARCH`: runs SQLite FTS5 `MATCH` strictly scoped to `target_chat_id`
     */
    suspend fun resolveChatReferences(
        sourceChatId: String,
        searchQuery: String,
        recentMessageLimit: Int = 6,
        searchResultLimit: Int = 5,
    ): List<ResolvedChatReference> {
        val refs = chatRefDao.getForSource(sourceChatId)
        if (refs.isEmpty()) return emptyList()

        return refs.mapNotNull { ref ->
            val targetChat = chatDao.getById(ref.targetChatId) ?: return@mapNotNull null
            val excerpts = when (ref.mode) {
                ChatRefMode.SUMMARY -> {
                    val summary = targetChat.summary?.trim()
                    if (!summary.isNullOrEmpty()) {
                        listOf("Summary: $summary")
                    } else {
                        val fallbackRecent = messageDao.getRecentForChat(targetChat.id, 3)
                        if (fallbackRecent.isEmpty()) {
                            emptyList()
                        } else {
                            listOf("(No saved summary yet; showing latest messages as fallback)") +
                                fallbackRecent.map { "${it.role.name}: ${it.content}" }
                        }
                    }
                }

                ChatRefMode.RECENT -> {
                    messageDao.getRecentForChat(targetChat.id, recentMessageLimit)
                        .map { "${it.role.name}: ${it.content}" }
                }

                ChatRefMode.SEARCH -> {
                    searchMessagesInChat(targetChat.id, searchQuery, searchResultLimit)
                        .map { "${it.role.name}: ${it.content}" }
                }
            }
            ResolvedChatReference(
                targetChatId = targetChat.id,
                targetChatTitle = targetChat.title,
                mode = ref.mode,
                excerpts = excerpts,
            )
        }
    }

    /**
     * Executes a scoped SQLite FTS5 keyword search strictly restricted to [targetChatId].
     */
    suspend fun searchMessagesInChat(
        targetChatId: String,
        rawQuery: String,
        limit: Int = 5,
    ): List<MessageEntity> {
        val raw = KozoEdgeFts.buildScopedSearchQuery(
            targetChatId = targetChatId,
            rawQuery = rawQuery,
            limit = limit,
        ) ?: return emptyList()
        return messageDao.searchFtsRaw(raw)
    }

    /**
     * Generates a concise deterministic extractive summary locally even when no LLM is loaded,
     * useful as an instant offline fallback or baseline editable summary.
     */
    suspend fun buildExtractiveSummary(chatId: String, maxChars: Int = 450): String {
        val messages = messageDao.getForChat(chatId)
        if (messages.isEmpty()) return ""
        val highlights = messages.takeLast(6).joinToString(separator = "\n") { msg ->
            val label = if (msg.role == MessageRole.USER) "User" else "Assistant"
            val snippet = msg.content.replace("\n", " ").trim().take(120)
            "- $label: $snippet"
        }
        return highlights.take(maxChars)
    }

    suspend fun exportBackupJson(): String {
        val snapshot = KozoEdgeBackupSnapshot(
            schemaVersion = KozoEdgeDatabase.SCHEMA_VERSION,
            exportedAtEpochMs = clock(),
            models = modelDao.getAll(),
            presets = presetDao.getAll(),
            chats = chatDao.getAll(),
            messages = messageDao.getAll(),
        )
        return json.encodeToString(snapshot)
    }
}
