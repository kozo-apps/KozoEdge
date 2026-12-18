package com.kozo.kozoedge.domain

import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.data.settings.AppSettings
import java.io.File

enum class ModelResolutionSource {
    CHAT,
    PRESET,
    GLOBAL_SETTINGS,
    NONE,
}

data class MissingModelNotice(
    val modelId: String,
    val displayName: String,
    val sourceUrl: String?,
    val sourceLevel: ModelResolutionSource,
)

data class ModelResolutionResult(
    val resolvedModel: ModelEntity?,
    val source: ModelResolutionSource,
    val missingNotice: MissingModelNotice? = null,
    val staleMissingModelIds: List<String> = emptyList(),
)

data class WarmModelSwitchPrompt(
    val preferredModel: ModelEntity,
    val warmLoadedModel: ModelEntity,
)

fun interface ModelFileChecker {
    fun exists(filePath: String): Boolean
}

/**
 * Resolves the target model using the 3-level hierarchy:
 * 1. `chats.model_id`
 * 2. `presets.default_model_id`
 * 3. `settings.default_model_id`
 *
 * Verifies file existence before considering a model READY; if a referenced model is
 * missing or deleted on disk, preserves its name in [ModelResolutionResult.missingNotice]
 * and falls back gracefully to the next valid level.
 */
class ModelResolver(
    private val fileChecker: ModelFileChecker = ModelFileChecker { path ->
        path.isNotBlank() && File(path).let { it.exists() && it.isFile && it.length() > 0L }
    },
) {
    fun resolve(
        chat: ChatEntity?,
        preset: PresetEntity?,
        settings: AppSettings,
        modelsById: Map<String, ModelEntity>,
    ): ModelResolutionResult {
        val candidates = listOf(
            chat?.modelId to ModelResolutionSource.CHAT,
            preset?.defaultModelId to ModelResolutionSource.PRESET,
            settings.defaultModelId to ModelResolutionSource.GLOBAL_SETTINGS,
        )

        var firstMissingNotice: MissingModelNotice? = null
        val staleMissingIds = mutableListOf<String>()

        for ((candidateId, level) in candidates) {
            if (candidateId.isNullOrBlank()) continue
            val model = modelsById[candidateId]
            if (model == null) {
                if (firstMissingNotice == null) {
                    firstMissingNotice = MissingModelNotice(
                        modelId = candidateId,
                        displayName = "Deleted model ($candidateId)",
                        sourceUrl = null,
                        sourceLevel = level,
                    )
                }
                continue
            }

            val filePresent = fileChecker.exists(model.filePath)
            if (model.status == ModelStatus.READY && filePresent) {
                return ModelResolutionResult(
                    resolvedModel = model,
                    source = level,
                    missingNotice = firstMissingNotice,
                    staleMissingModelIds = staleMissingIds,
                )
            }

            if (model.status == ModelStatus.READY && !filePresent) {
                staleMissingIds.add(model.id)
            }

            if (model.status == ModelStatus.MISSING || !filePresent) {
                if (firstMissingNotice == null) {
                    firstMissingNotice = MissingModelNotice(
                        modelId = model.id,
                        displayName = model.displayName,
                        sourceUrl = model.sourceUrl,
                        sourceLevel = level,
                    )
                }
            }
        }

        return ModelResolutionResult(
            resolvedModel = null,
            source = ModelResolutionSource.NONE,
            missingNotice = firstMissingNotice,
            staleMissingModelIds = staleMissingIds,
        )
    }

    /**
     * Returns a warm-model switch prompt when another model [warmLoadedModel] is already loaded
     * in RAM and differs from the chat's resolved preferred model [preferredModel].
     */
    fun evaluateWarmSwitchPrompt(
        preferredModel: ModelEntity?,
        warmLoadedModel: ModelEntity?,
        keepWarmOverrideForChat: Boolean,
    ): WarmModelSwitchPrompt? {
        if (keepWarmOverrideForChat) return null
        if (preferredModel == null || warmLoadedModel == null) return null
        if (preferredModel.id == warmLoadedModel.id) return null
        return WarmModelSwitchPrompt(
            preferredModel = preferredModel,
            warmLoadedModel = warmLoadedModel,
        )
    }
}
