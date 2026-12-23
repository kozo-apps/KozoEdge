package com.kozo.kozoedge.data

import android.content.Context
import android.content.ContextWrapper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.KozoEdgeDatabase
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.repository.KozoEdgeRepository
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.AppSettingsRepository
import com.kozo.kozoedge.data.settings.PreferredBackend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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

    override suspend fun setTemperature(temperature: Double) {
        state.value = state.value.copy(temperature = temperature)
    }

    override suspend fun setTopK(topK: Int) {
        state.value = state.value.copy(topK = topK)
    }

    override suspend fun setTopP(topP: Double) {
        state.value = state.value.copy(topP = topP)
    }

    override suspend fun resetSamplerDefaults() {
        state.value = state.value.copy(
            temperature = AppSettings.DEFAULT_TEMPERATURE,
            topK = AppSettings.DEFAULT_TOP_K,
            topP = AppSettings.DEFAULT_TOP_P,
        )
    }

    override suspend fun setRamOverrideGb(ramGb: Int?) {
        state.value = state.value.copy(ramOverrideGb = ramGb)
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
    fun modeFiltering_strictlyIsolatesChatAndKAiListsAndSearch() = runTest {
        val chatA = repository.createChat(title = "Kotlin Architecture", mode = ChatMode.CHAT)
        val chatB = repository.createChat(title = "Daily Notes", mode = ChatMode.CHAT)
        val kaiA = repository.createChat(title = "Starship Captain Architecture", mode = ChatMode.K_AI)

        val chatList = repository.observeChatsByMode(ChatMode.CHAT).first()
        val kaiList = repository.observeChatsByMode(ChatMode.K_AI).first()

        assertEquals(setOf(chatA.id, chatB.id), chatList.map { it.id }.toSet())
        assertEquals(listOf(kaiA.id), kaiList.map { it.id })

        val chatSearch = repository.observeChatsByMode(ChatMode.CHAT, "Architecture").first()
        val kaiSearch = repository.observeChatsByMode(ChatMode.K_AI, "Architecture").first()

        assertEquals(listOf(chatA.id), chatSearch.map { it.id })
        assertEquals(listOf(kaiA.id), kaiSearch.map { it.id })
    }

    @Test
    fun presetSnapshotIsolation_editingOrDeletingPresetNeverMutatesExistingChat() = runTest {
        val originalPrompt = "You are a strict Kotlin compiler tutor."
        val preset = repository.savePreset(
            name = "Kotlin Tutor",
            mode = ChatMode.CHAT,
            systemPrompt = originalPrompt,
            defaultModelId = "model_1",
        )

        val chat = repository.createChat(
            title = "Coroutines Lesson",
            mode = ChatMode.CHAT,
            preset = preset,
        )
        assertEquals(originalPrompt, chat.systemPrompt)

        repository.savePreset(
            id = preset.id,
            name = "Kotlin Tutor v2",
            mode = ChatMode.K_AI,
            systemPrompt = "Completely different pirate roleplay prompt!",
            defaultModelId = "model_2",
        )

        val afterEdit = repository.getChat(chat.id)
        assertNotNull(afterEdit)
        assertEquals(originalPrompt, afterEdit?.systemPrompt)
        assertEquals("model_1", afterEdit?.modelId)
        assertEquals(ChatMode.CHAT, afterEdit?.mode)

        repository.deletePreset(preset.id)
        val afterDelete = repository.getChat(chat.id)
        assertEquals(originalPrompt, afterDelete?.systemPrompt)
    }

    @Test
    fun messagePerfThoughtAndAttachmentMetadata_arePersistedCorrectly() = runTest {
        val chat = repository.createChat(title = "Reasoning Test", mode = ChatMode.CHAT)
        val userMsg = repository.appendMessage(
            chatId = chat.id,
            role = MessageRole.USER,
            content = "Analyze this diagram.",
            attachmentPath = "/files/attachments/img_01.png",
        )
        val aiMsg = repository.appendMessage(
            chatId = chat.id,
            role = MessageRole.ASSISTANT,
            content = "It shows an MVVM pipeline.",
            modelId = "cat_gemma4_e2b",
            thoughtContent = "Step 1: inspect nodes. Step 2: summarize.",
            ttftMs = 140L,
            tokensPerSec = 34.2,
        )

        val saved = repository.getMessages(chat.id)
        assertEquals(2, saved.size)
        assertEquals(userMsg.attachmentPath, saved[0].attachmentPath)
        assertEquals(aiMsg.thoughtContent, saved[1].thoughtContent)
        assertEquals(140L, saved[1].ttftMs)
        assertEquals(34.2, saved[1].tokensPerSec ?: 0.0, 0.001)
    }

    @Test
    fun fts5Search_isStrictlyScopedToTargetChatId() = runTest {
        val targetChat = repository.createChat(title = "Architecture Decisions", mode = ChatMode.CHAT)
        val unrelatedChat = repository.createChat(title = "Private Journal", mode = ChatMode.K_AI)
        val sourceChat = repository.createChat(title = "Active Thread", mode = ChatMode.CHAT)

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
        assertTrue(hits.all { it.chatId == targetChat.id })
        assertTrue(hits.none { it.content.contains("SECRET_LEAK_TOKEN") })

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
    fun migration1To2_upgradesTablesAndMapsPresetTypesToModes() = runTest {
        val conn = BundledSQLiteDriver().open(":memory:")
        try {
            // Exact v1 DDL from app/schemas/com.kozo.kozoedge.data.db.KozoEdgeDatabase/1.json
            conn.execSQL(
                "CREATE TABLE IF NOT EXISTS `models` (`id` TEXT NOT NULL, `display_name` TEXT NOT NULL, `file_path` TEXT NOT NULL, `size_bytes` INTEGER NOT NULL, `source_url` TEXT, `status` TEXT NOT NULL, `max_context_tokens` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            conn.execSQL(
                "CREATE TABLE IF NOT EXISTS `presets` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `system_prompt` TEXT NOT NULL, `default_model_id` TEXT, PRIMARY KEY(`id`))",
            )
            conn.execSQL(
                "CREATE TABLE IF NOT EXISTS `chats` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `model_id` TEXT, `system_prompt` TEXT NOT NULL, `summary` TEXT, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            conn.execSQL("CREATE INDEX IF NOT EXISTS `index_chats_updated_at` ON `chats` (`updated_at`)")
            conn.execSQL("CREATE INDEX IF NOT EXISTS `index_chats_model_id` ON `chats` (`model_id`)")
            conn.execSQL(
                "CREATE TABLE IF NOT EXISTS `messages` (`id` TEXT NOT NULL, `chat_id` TEXT NOT NULL, `role` TEXT NOT NULL, `content` TEXT NOT NULL, `model_id` TEXT, `token_count` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`chat_id`) REFERENCES `chats`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )

            // Seed v1 rows
            conn.execSQL(
                "INSERT INTO `models` VALUES ('m1', 'Qwen3 0.6B', '/m/qwen.litertlm', 343490560, NULL, 'READY', 4096)",
            )
            conn.execSQL(
                "INSERT INTO `presets` VALUES ('p_def', 'Default', 'DEFAULT', 'Be helpful.', 'm1')",
            )
            conn.execSQL(
                "INSERT INTO `presets` VALUES ('p_rp', 'Roleplay', 'ROLEPLAY', 'Stay in character.', NULL)",
            )
            conn.execSQL(
                "INSERT INTO `chats` VALUES ('c1', 'Old Chat', 'm1', 'Be helpful.', NULL, 100)",
            )
            conn.execSQL(
                "INSERT INTO `messages` VALUES ('msg1', 'c1', 'USER', 'Hi', NULL, 7, 101)",
            )

            // Run explicit MIGRATION_1_2
            KozoEdgeDatabase.MIGRATION_1_2.migrate(conn)

            // Verify preset type -> mode mapping
            val presetModes = mutableMapOf<String, String>()
            conn.prepare("SELECT id, mode FROM presets").use { stmt ->
                while (stmt.step()) {
                    presetModes[stmt.getText(0)] = stmt.getText(1)
                }
            }
            assertEquals("CHAT", presetModes["p_def"])
            assertEquals("K_AI", presetModes["p_rp"])

            // Verify chats default mode and preserved snapshot
            conn.prepare("SELECT mode, system_prompt FROM chats WHERE id = 'c1'").use { stmt ->
                assertTrue(stmt.step())
                assertEquals("CHAT", stmt.getText(0))
                assertEquals("Be helpful.", stmt.getText(1))
            }

            // Verify models new default columns
            conn.prepare("SELECT supports_thinking, supports_vision, min_ram_gb FROM models WHERE id = 'm1'").use { stmt ->
                assertTrue(stmt.step())
                assertEquals(0L, stmt.getLong(0))
                assertEquals(0L, stmt.getLong(1))
                assertEquals(4L, stmt.getLong(2))
            }

            // Verify messages new nullable columns
            conn.prepare("SELECT thought_content, ttft_ms, tokens_per_sec, attachment_path FROM messages WHERE id = 'msg1'").use { stmt ->
                assertTrue(stmt.step())
                assertTrue(stmt.isNull(0))
                assertTrue(stmt.isNull(1))
                assertTrue(stmt.isNull(2))
                assertTrue(stmt.isNull(3))
            }

            // Verify new index exists
            var foundIndex = false
            conn.prepare("SELECT name FROM sqlite_master WHERE type='index' AND name='index_chats_mode_updated_at'").use { stmt ->
                foundIndex = stmt.step()
            }
            assertTrue("Expected index_chats_mode_updated_at after MIGRATION_1_2", foundIndex)
        } finally {
            conn.close()
        }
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
