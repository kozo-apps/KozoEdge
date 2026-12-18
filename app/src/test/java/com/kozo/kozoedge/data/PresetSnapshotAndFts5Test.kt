package com.kozo.kozoedge.data

import android.content.Context
import android.content.ContextWrapper
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.KozoEdgeDatabase
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.db.PresetType
import com.kozo.kozoedge.data.repository.KozoEdgeRepository
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.AppSettingsRepository
import com.kozo.kozoedge.data.settings.PreferredBackend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class InMemorySettingsRepository : AppSettingsRepository {
    private val state = MutableStateFlow(AppSettings())
    override val settingsFlow: Flow<AppSettings> = state
    override suspend fun getSettings(): AppSettings = state.value
    override suspend fun setDefaultModelId(modelId: String?) {
        state.value = state.value.copy(defaultModelId = modelId)
    }

    override suspend fun setAutoUnloadOnBackground(enabled: Boolean) {
        state.value = state.value.copy(autoUnloadOnBackground = enabled)
    }

    override suspend fun setOutputReserveTokens(tokens: Int) {
        state.value = state.value.copy(outputReserveTokens = tokens)
    }

    override suspend fun setPreferredBackend(backend: PreferredBackend) {
        state.value = state.value.copy(preferredBackend = backend)
    }

    override suspend fun setEnableThinking(enabled: Boolean) {
        state.value = state.value.copy(enableThinking = enabled)
    }

    override suspend fun setCpuThreadCount(threads: Int) {
        state.value = state.value.copy(cpuThreadCount = threads)
    }

    override suspend fun setMaxContextOverrideTokens(tokens: Int) {
        state.value = state.value.copy(maxContextOverrideTokens = tokens)
    }
}

private class JvmTestContext : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this
}

class PresetSnapshotAndFts5Test {
    private lateinit var database: KozoEdgeDatabase
    private lateinit var repository: KozoEdgeRepository

    @Before
    fun setUp() {
        database = KozoEdgeDatabase.createInMemory(JvmTestContext())
        repository = KozoEdgeRepository(database, InMemorySettingsRepository())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun presetSnapshotIsolation_editingOrDeletingPresetNeverMutatesExistingChat() = runTest {
        val originalPrompt = "You are a strict Kotlin compiler tutor."
        val preset = repository.savePreset(
            name = "Kotlin Tutor",
            type = PresetType.DEFAULT,
            systemPrompt = originalPrompt,
            defaultModelId = "model_1",
        )

        val chat = repository.createChat(
            title = "Coroutines Lesson",
            preset = preset,
        )
        assertEquals(originalPrompt, chat.systemPrompt)

        // Mutate the preset afterwards
        repository.savePreset(
            id = preset.id,
            name = "Kotlin Tutor v2",
            type = PresetType.ROLEPLAY,
            systemPrompt = "Completely different pirate roleplay prompt!",
            defaultModelId = "model_2",
        )

        val afterEdit = repository.getChat(chat.id)
        assertNotNull(afterEdit)
        assertEquals(originalPrompt, afterEdit?.systemPrompt)
        assertEquals("model_1", afterEdit?.modelId)

        // Deleting the preset must also leave the existing chat's snapshot intact
        repository.deletePreset(preset.id)
        val afterDelete = repository.getChat(chat.id)
        assertEquals(originalPrompt, afterDelete?.systemPrompt)
    }

    @Test
    fun fts5Search_isStrictlyScopedToTargetChatId() = runTest {
        val targetChat = repository.createChat(title = "Architecture Decisions")
        val unrelatedChat = repository.createChat(title = "Private Journal")
        val sourceChat = repository.createChat(title = "Active Thread")

        repository.appendMessage(
            chatId = targetChat.id,
            role = MessageRole.USER,
            content = "We decided to use LiteRT-LM with bundled SQLite FTS5 indexing.",
        )
        repository.appendMessage(
            chatId = targetChat.id,
            role = MessageRole.ASSISTANT,
            content = "Confirmed: LiteRT-LM weights live outside the APK.",
            modelId = "model_a",
        )
        // Put the exact same keywords in an unrelated chat that MUST NOT leak!
        repository.appendMessage(
            chatId = unrelatedChat.id,
            role = MessageRole.USER,
            content = "SECRET_LEAK_TOKEN LiteRT-LM SQLite FTS5 private diary entry.",
        )

        val hits = repository.searchMessagesInChat(
            targetChatId = targetChat.id,
            rawQuery = "LiteRT-LM FTS5",
            limit = 5,
        )

        assertTrue("Expected FTS5 matches inside targetChat", hits.isNotEmpty())
        assertTrue(
            "Every FTS5 match must belong strictly to targetChat",
            hits.all { it.chatId == targetChat.id },
        )
        assertTrue(
            "Unrelated chat text must never leak into scoped search",
            hits.none { it.content.contains("SECRET_LEAK_TOKEN") },
        )

        // Also verify end-to-end reference resolution in SEARCH mode
        repository.attachChatRef(
            sourceChatId = sourceChat.id,
            targetChatId = targetChat.id,
            mode = ChatRefMode.SEARCH,
        )
        val resolved = repository.resolveChatReferences(
            sourceChatId = sourceChat.id,
            searchQuery = "bundled SQLite",
        )
        assertEquals(1, resolved.size)
        assertEquals(ChatRefMode.SEARCH, resolved.first().mode)
        assertTrue(resolved.first().excerpts.any { it.contains("FTS5") })
        assertTrue(resolved.first().excerpts.none { it.contains("SECRET_LEAK_TOKEN") })
    }

    @Test
    fun deletingModelRecordOrMarkingMissing_preservesReadableChatHistory() = runTest {
        val model = ModelEntity(
            id = "m_qwen",
            displayName = "Qwen3 0.6B",
            filePath = "/tmp/qwen.litertlm",
            sizeBytes = 600_000_000L,
            sourceUrl = "https://example.com/qwen.litertlm",
            status = ModelStatus.READY,
        )
        repository.upsertModel(model)
        val chat = repository.createChat(title = "Offline Notes", explicitModelId = model.id)
        repository.appendMessage(chat.id, MessageRole.USER, "Remember my recipe.")
        repository.appendMessage(chat.id, MessageRole.ASSISTANT, "Saved locally.", modelId = model.id)

        repository.updateModelStatus(model.id, ModelStatus.MISSING)
        repository.deleteModelRecord(model.id)

        val persistedChat = repository.getChat(chat.id)
        val persistedMessages = repository.getMessages(chat.id)
        assertNotNull("Chat must remain readable after model removal", persistedChat)
        assertEquals(2, persistedMessages.size)
        assertEquals(model.id, persistedMessages.last().modelId)
    }
}
