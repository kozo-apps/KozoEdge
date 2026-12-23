package com.kozo.kozoedge.domain

import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ModelResolverTest {

    private val modelA = ModelEntity(
        id = "model_a",
        displayName = "Qwen3 0.6B",
        filePath = "/models/qwen3.litertlm",
        sizeBytes = 600_000_000L,
        sourceUrl = "https://example.com/qwen3.litertlm",
        status = ModelStatus.READY,
    )

    private val modelB = ModelEntity(
        id = "model_b",
        displayName = "Gemma 4 E2B",
        filePath = "/models/gemma4.litertlm",
        sizeBytes = 2_600_000_000L,
        sourceUrl = "https://example.com/gemma4.litertlm",
        status = ModelStatus.READY,
    )

    private val modelGlobal = ModelEntity(
        id = "model_global",
        displayName = "Global Fallback Model",
        filePath = "/models/global.litertlm",
        sizeBytes = 1_000_000_000L,
        sourceUrl = "https://example.com/global.litertlm",
        status = ModelStatus.READY,
    )

    private val modelsById = mapOf(
        modelA.id to modelA,
        modelB.id to modelB,
        modelGlobal.id to modelGlobal,
    )

    private fun chatWith(modelId: String?) = ChatEntity(
        id = "chat_1",
        mode = ChatMode.CHAT,
        title = "Test Chat",
        modelId = modelId,
        systemPrompt = "Prompt",
        summary = null,
        updatedAt = 1L,
    )

    private fun presetWith(defaultModelId: String?) = PresetEntity(
        id = "preset_1",
        name = "Default",
        mode = ChatMode.CHAT,
        systemPrompt = "Prompt",
        defaultModelId = defaultModelId,
    )

    @Test
    fun resolvesHierarchy_chatOverridesPresetAndGlobal() {
        val resolver = ModelResolver(fileChecker = { true })
        val result = resolver.resolve(
            chat = chatWith(modelA.id),
            preset = presetWith(modelB.id),
            settings = AppSettings(defaultModelId = modelGlobal.id),
            modelsById = modelsById,
        )

        assertEquals(modelA, result.resolvedModel)
        assertEquals(ModelResolutionSource.CHAT, result.source)
        assertNull(result.missingNotice)
    }

    @Test
    fun resolvesHierarchy_presetOverridesGlobalWhenChatModelIsNull() {
        val resolver = ModelResolver(fileChecker = { true })
        val result = resolver.resolve(
            chat = chatWith(null),
            preset = presetWith(modelB.id),
            settings = AppSettings(defaultModelId = modelGlobal.id),
            modelsById = modelsById,
        )

        assertEquals(modelB, result.resolvedModel)
        assertEquals(ModelResolutionSource.PRESET, result.source)
        assertNull(result.missingNotice)
    }

    @Test
    fun resolvesHierarchy_fallsBackToGlobalSettingsWhenChatAndPresetAreNull() {
        val resolver = ModelResolver(fileChecker = { true })
        val result = resolver.resolve(
            chat = chatWith(null),
            preset = presetWith(null),
            settings = AppSettings(defaultModelId = modelGlobal.id),
            modelsById = modelsById,
        )

        assertEquals(modelGlobal, result.resolvedModel)
        assertEquals(ModelResolutionSource.GLOBAL_SETTINGS, result.source)
    }

    @Test
    fun missingModelInChat_preservesOldNameAndFallsBackToGlobalDefault() {
        val missingA = modelA.copy(status = ModelStatus.MISSING)
        val resolver = ModelResolver(fileChecker = { path -> path != missingA.filePath })
        val result = resolver.resolve(
            chat = chatWith(missingA.id),
            preset = presetWith(null),
            settings = AppSettings(defaultModelId = modelGlobal.id),
            modelsById = mapOf(missingA.id to missingA, modelGlobal.id to modelGlobal),
        )

        assertEquals(modelGlobal, result.resolvedModel)
        assertEquals(ModelResolutionSource.GLOBAL_SETTINGS, result.source)
        assertNotNull(result.missingNotice)
        assertEquals("Qwen3 0.6B", result.missingNotice?.displayName)
        assertEquals(missingA.sourceUrl, result.missingNotice?.sourceUrl)
    }

    @Test
    fun readyDbRecordWithDeletedDiskFile_isFlaggedStaleMissingAndFallsBack() {
        val resolver = ModelResolver(fileChecker = { path -> path == modelGlobal.filePath })
        val result = resolver.resolve(
            chat = chatWith(modelA.id),
            preset = presetWith(null),
            settings = AppSettings(defaultModelId = modelGlobal.id),
            modelsById = modelsById,
        )

        assertEquals(modelGlobal, result.resolvedModel)
        assertEquals(listOf(modelA.id), result.staleMissingModelIds)
        assertEquals("Qwen3 0.6B", result.missingNotice?.displayName)
    }

    @Test
    fun warmModelSwitchBanner_triggersWhenWarmDiffersAndSuppressesOnKeepOverride() {
        val resolver = ModelResolver(fileChecker = { true })

        val prompt = resolver.evaluateWarmSwitchPrompt(
            preferredModel = modelB,
            warmLoadedModel = modelA,
            keepWarmOverrideForChat = false,
        )
        assertNotNull(prompt)
        assertEquals(modelB, prompt?.preferredModel)
        assertEquals(modelA, prompt?.warmLoadedModel)

        val suppressed = resolver.evaluateWarmSwitchPrompt(
            preferredModel = modelB,
            warmLoadedModel = modelA,
            keepWarmOverrideForChat = true,
        )
        assertNull(suppressed)

        val sameModel = resolver.evaluateWarmSwitchPrompt(
            preferredModel = modelA,
            warmLoadedModel = modelA,
            keepWarmOverrideForChat = false,
        )
        assertNull(sameModel)
    }
}
