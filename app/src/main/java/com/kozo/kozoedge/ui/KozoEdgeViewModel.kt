package com.kozo.kozoedge.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kozo.kozoedge.KozoEdgeApplication
import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatRefEntity
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.MessageEntity
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.data.db.PresetType
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.ModelResolutionResult
import com.kozo.kozoedge.domain.ModelResolutionSource
import com.kozo.kozoedge.domain.PromptBuilder
import com.kozo.kozoedge.domain.TokenBudget
import com.kozo.kozoedge.domain.WarmModelSwitchPrompt
import com.kozo.kozoedge.download.DownloadProgressSnapshot
import com.kozo.kozoedge.download.ModelDownloadWorker
import com.kozo.kozoedge.download.StorageSpaceInfo
import com.kozo.kozoedge.inference.InferenceEngineState
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CuratedModelCatalogItem(
    val displayName: String,
    val description: String,
    val approxSizeLabel: String,
    val sourceUrl: String,
    val maxContextTokens: Int,
)

data class AttachedChatUi(
    val ref: ChatRefEntity,
    val targetChat: ChatEntity,
)

data class KozoEdgeUiState(
    val chats: List<ChatEntity> = emptyList(),
    val chatSearchQuery: String = "",
    val selectedChatId: String? = null,
    val selectedChat: ChatEntity? = null,
    val messages: List<MessageEntity> = emptyList(),
    val attachedRefs: List<AttachedChatUi> = emptyList(),
    val models: List<ModelEntity> = emptyList(),
    val modelsById: Map<String, ModelEntity> = emptyMap(),
    val presets: List<PresetEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val engineState: InferenceEngineState = InferenceEngineState(),
    val downloadProgress: Map<String, DownloadProgressSnapshot> = emptyMap(),
    val resolution: ModelResolutionResult = ModelResolutionResult(null, ModelResolutionSource.NONE),
    val warmSwitchPrompt: WarmModelSwitchPrompt? = null,
    val keepWarmModelForSelectedChat: Boolean = false,
    val tokenBudget: TokenBudget = TokenBudget(
        systemPromptTokens = 0,
        referencedContextTokens = 0,
        historyTokens = 0,
        pendingUserTokens = 0,
        outputReserveTokens = AppSettings.DEFAULT_OUTPUT_RESERVE_TOKENS,
        maxContextTokens = PromptBuilder.DEFAULT_MAX_CONTEXT_TOKENS,
        trimmedTurnCount = 0,
    ),
    val composerDraft: String = "",
    val storageInfo: StorageSpaceInfo = StorageSpaceInfo(0L, 0L),
    val statusBannerMessage: String? = null,
    val exportedBackupJson: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class KozoEdgeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as KozoEdgeApplication
    private val container = app.container
    private val repository = container.repository
    private val resolver = container.modelResolver
    private val promptBuilder = container.promptBuilder
    private val storageManager = container.storageManager
    private val inferenceManager = container.inferenceManager

    companion object {
        val CURATED_CATALOG: List<CuratedModelCatalogItem> = listOf(
            CuratedModelCatalogItem(
                displayName = "Qwen3 0.6B INT4 Fast (.litertlm)",
                description = "Fastest ~328 MB INT4 build with GPU composite ops (recommended for mobile).",
                approxSizeLabel = "~328 MB",
                sourceUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
                maxContextTokens = 2048,
            ),
            CuratedModelCatalogItem(
                displayName = "Qwen3 0.6B INT8 (.litertlm)",
                description = "Compact ~586 MB dynamic INT8 build for CPU/GPU offline chat.",
                approxSizeLabel = "~586 MB",
                sourceUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
                maxContextTokens = 4096,
            ),
            CuratedModelCatalogItem(
                displayName = "Gemma 4 E2B IT (.litertlm)",
                description = "Capable ~2.6 GB instruct model for higher-RAM phones.",
                approxSizeLabel = "~2.6 GB",
                sourceUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
                maxContextTokens = 4096,
            ),
        )
    }

    private val chatSearchQuery = MutableStateFlow("")
    private val selectedChatId = MutableStateFlow<String?>(null)
    private val composerDraft = MutableStateFlow("")
    private val keepWarmChatIds = MutableStateFlow<Set<String>>(emptySet())
    private val statusBannerMessage = MutableStateFlow<String?>(null)
    private val exportedBackupJson = MutableStateFlow<String?>(null)
    private val liveBudget = MutableStateFlow(
        TokenBudget(
            systemPromptTokens = 0,
            referencedContextTokens = 0,
            historyTokens = 0,
            pendingUserTokens = 0,
            outputReserveTokens = AppSettings.DEFAULT_OUTPUT_RESERVE_TOKENS,
            maxContextTokens = PromptBuilder.DEFAULT_MAX_CONTEXT_TOKENS,
            trimmedTurnCount = 0,
        ),
    )

    private val chatsFlow = chatSearchQuery.flatMapLatest { query ->
        repository.observeChats(query)
    }

    private val allChatsFlow = repository.observeChats("")

    private val selectedChatFlow = selectedChatId.flatMapLatest { id ->
        if (id == null) flowOf(null) else repository.observeChat(id)
    }

    private val messagesFlow = selectedChatId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeMessages(id)
    }

    private val refsFlow = selectedChatId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList()) else repository.observeChatRefs(id)
    }

    private val downloadsFlow = ModelDownloadWorker.observeDownloads(app)

    private data class CoreDataBundle(
        val chats: List<ChatEntity>,
        val allChats: List<ChatEntity>,
        val selectedChat: ChatEntity?,
        val messages: List<MessageEntity>,
        val refs: List<ChatRefEntity>,
    )

    private data class ConfigBundle(
        val models: List<ModelEntity>,
        val presets: List<PresetEntity>,
        val settings: AppSettings,
        val engineState: InferenceEngineState,
        val downloads: Map<String, DownloadProgressSnapshot>,
    )

    private data class UiMetaBundle(
        val searchQuery: String,
        val draft: String,
        val keepWarmIds: Set<String>,
        val budget: TokenBudget,
        val banner: String?,
        val backupJson: String?,
    )

    private val coreBundleFlow = combine(
        chatsFlow,
        allChatsFlow,
        selectedChatFlow,
        messagesFlow,
        refsFlow,
    ) { chats, allChats, selectedChat, messages, refs ->
        CoreDataBundle(chats, allChats, selectedChat, messages, refs)
    }

    private val configBundleFlow = combine(
        repository.observeModels(),
        repository.observePresets(),
        repository.settingsFlow,
        inferenceManager.state,
        downloadsFlow,
    ) { models, presets, settings, engineState, downloads ->
        ConfigBundle(models, presets, settings, engineState, downloads)
    }

    private val uiMetaFlow = combine(
        chatSearchQuery,
        composerDraft,
        keepWarmChatIds,
        liveBudget,
        statusBannerMessage,
    ) { query, draft, keepIds, budget, banner ->
        UiMetaBundle(query, draft, keepIds, budget, banner, null)
    }.combine(exportedBackupJson) { meta, backup ->
        meta.copy(backupJson = backup)
    }

    val uiState: StateFlow<KozoEdgeUiState> = combine(
        coreBundleFlow,
        configBundleFlow,
        uiMetaFlow,
    ) { core, config, meta ->
        val modelsById = config.models.associateBy { it.id }
        val allChatsById = core.allChats.associateBy { it.id }
        val attachedRefs = core.refs.mapNotNull { ref ->
            val target = allChatsById[ref.targetChatId] ?: return@mapNotNull null
            AttachedChatUi(ref = ref, targetChat = target)
        }

        val resolution = resolver.resolve(
            chat = core.selectedChat,
            preset = null,
            settings = config.settings,
            modelsById = modelsById,
        )

        val warmModel = config.engineState.loadedModelId?.let { modelsById[it] }
        val keepWarmForChat = core.selectedChat != null && core.selectedChat.id in meta.keepWarmIds
        val warmPrompt = resolver.evaluateWarmSwitchPrompt(
            preferredModel = resolution.resolvedModel,
            warmLoadedModel = warmModel,
            keepWarmOverrideForChat = keepWarmForChat,
        )

        KozoEdgeUiState(
            chats = core.chats,
            chatSearchQuery = meta.searchQuery,
            selectedChatId = core.selectedChat?.id,
            selectedChat = core.selectedChat,
            messages = core.messages,
            attachedRefs = attachedRefs,
            models = config.models,
            modelsById = modelsById,
            presets = config.presets,
            settings = config.settings,
            engineState = config.engineState,
            downloadProgress = config.downloads,
            resolution = resolution,
            warmSwitchPrompt = warmPrompt,
            keepWarmModelForSelectedChat = keepWarmForChat,
            tokenBudget = meta.budget,
            composerDraft = meta.draft,
            storageInfo = storageManager.getStorageSpace(),
            statusBannerMessage = meta.banner,
            exportedBackupJson = meta.backupJson,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = KozoEdgeUiState(),
    )

    init {
        viewModelScope.launch {
            repository.seedStarterPresetsIfNeeded()
            storageManager.reconcileModelFiles()
            val existing = repository.getAllChats()
            if (existing.isNotEmpty() && selectedChatId.value == null) {
                selectedChatId.value = existing.first().id
            }
        }

        // Recompute live token budget whenever active chat, messages, refs, draft, or settings change.
        viewModelScope.launch {
            combine(
                selectedChatFlow,
                messagesFlow,
                refsFlow,
                composerDraft,
                repository.settingsFlow,
            ) { chat, messages, refs, draft, settings ->
                Tuple5(chat, messages, refs, draft, settings)
            }.collect { (chat, messages, _, draft, settings) ->
                if (chat == null) {
                    liveBudget.value = TokenBudget(
                        systemPromptTokens = 0,
                        referencedContextTokens = 0,
                        historyTokens = 0,
                        pendingUserTokens = 0,
                        outputReserveTokens = settings.outputReserveTokens,
                        maxContextTokens = PromptBuilder.DEFAULT_MAX_CONTEXT_TOKENS,
                        trimmedTurnCount = 0,
                    )
                    return@collect
                }
                val resolvedRefs = repository.resolveChatReferences(
                    sourceChatId = chat.id,
                    searchQuery = draft,
                )
                val modelsById = repository.getModels().associateBy { it.id }
                val activeModel = resolver.resolve(chat, null, settings, modelsById).resolvedModel
                val modelMax = activeModel?.maxContextTokens
                    ?: PromptBuilder.DEFAULT_MAX_CONTEXT_TOKENS
                val maxTokens = minOf(modelMax, settings.maxContextOverrideTokens)
                val built = promptBuilder.build(
                    chatSystemPrompt = chat.systemPrompt,
                    referencedChats = resolvedRefs,
                    historyMessages = messages,
                    pendingUserMessage = draft,
                    maxContextTokens = maxTokens,
                    outputReserveTokens = settings.outputReserveTokens,
                )
                liveBudget.value = built.budget
            }
        }
    }

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    // --- Chat Navigation (Lazy: NEVER loads an LLM on open) ---

    fun selectChat(chatId: String) {
        selectedChatId.value = chatId
        composerDraft.value = ""
    }

    fun updateChatSearchQuery(query: String) {
        chatSearchQuery.value = query
    }

    fun updateComposerDraft(text: String) {
        composerDraft.value = text
    }

    fun createNewChat(
        title: String,
        preset: PresetEntity?,
        customSystemPrompt: String?,
        explicitModelId: String? = null,
    ) {
        viewModelScope.launch {
            val chat = repository.createChat(
                title = title,
                preset = preset,
                customSystemPrompt = customSystemPrompt,
                explicitModelId = explicitModelId,
            )
            selectedChatId.value = chat.id
            composerDraft.value = ""
        }
    }

    fun deleteChat(chatId: String) {
        viewModelScope.launch {
            if (inferenceManager.state.value.activeChatId == chatId) {
                inferenceManager.invalidateConversation(chatId)
            }
            repository.deleteChat(chatId)
            if (selectedChatId.value == chatId) {
                selectedChatId.value = repository.getAllChats().firstOrNull()?.id
            }
        }
    }

    // --- Warm-Model Switch & Mid-Chat Model Selection ---

    fun keepWarmModelForCurrentChat() {
        val chatId = selectedChatId.value ?: return
        keepWarmChatIds.update { it + chatId }
    }

    fun switchToPreferredModel() {
        val state = uiState.value
        val chatId = state.selectedChatId ?: return
        val target = state.resolution.resolvedModel ?: return
        keepWarmChatIds.update { it - chatId }
        viewModelScope.launch {
            val effectiveContext = minOf(target.maxContextTokens, state.settings.maxContextOverrideTokens)
            inferenceManager.switchModel(
                model = target,
                backend = state.settings.preferredBackend,
                cpuThreadCount = state.settings.cpuThreadCount,
                maxContextTokens = effectiveContext,
            ).onFailure { err ->
                statusBannerMessage.value = err.message ?: "Failed to switch model"
            }
        }
    }

    fun warmupResolvedModel() {
        val state = uiState.value
        val target = state.resolution.resolvedModel ?: return
        if (state.engineState.isLoaded || state.engineState.phase == com.kozo.kozoedge.inference.EnginePhase.LOADING) {
            return
        }
        viewModelScope.launch {
            val effectiveContext = minOf(target.maxContextTokens, state.settings.maxContextOverrideTokens)
            inferenceManager.switchModel(
                model = target,
                backend = state.settings.preferredBackend,
                cpuThreadCount = state.settings.cpuThreadCount,
                maxContextTokens = effectiveContext,
            ).onFailure { err ->
                statusBannerMessage.value = err.message ?: "Failed to warm up model"
            }
        }
    }

    fun selectModelForCurrentChat(model: ModelEntity) {
        val state = uiState.value
        val chatId = state.selectedChatId ?: return
        viewModelScope.launch {
            repository.updateChatModel(chatId, model.id)
            keepWarmChatIds.update { it - chatId }
            val warmId = inferenceManager.state.value.loadedModelId
            if (warmId != null && warmId != model.id) {
                val effectiveContext = minOf(model.maxContextTokens, state.settings.maxContextOverrideTokens)
                inferenceManager.switchModel(
                    model = model,
                    backend = state.settings.preferredBackend,
                    cpuThreadCount = state.settings.cpuThreadCount,
                    maxContextTokens = effectiveContext,
                ).onFailure { err ->
                    statusBannerMessage.value = err.message ?: "Failed to switch model"
                }
            } else {
                inferenceManager.invalidateConversation(chatId)
            }
        }
    }

    // --- Sending & Streaming Messages (Lazy-Loads Model ONLY on Send) ---

    fun sendCurrentDraft() {
        val text = composerDraft.value.trim()
        if (text.isEmpty()) return
        val state = uiState.value
        if (state.engineState.isGenerating) return

        viewModelScope.launch {
            val chat = state.selectedChat ?: repository.createChat(
                title = text.take(40),
                preset = state.presets.firstOrNull(),
            ).also { selectedChatId.value = it.id }

            // Reconcile model files before resolving so deleted binaries are marked MISSING.
            storageManager.reconcileModelFiles()
            val modelsById = repository.getModels().associateBy { it.id }
            val settings = repository.getSettings()
            val resolution = resolver.resolve(chat, null, settings, modelsById)

            for (staleId in resolution.staleMissingModelIds) {
                repository.updateModelStatus(staleId, ModelStatus.MISSING)
            }

            val warmModel = inferenceManager.state.value.loadedModelId?.let { modelsById[it] }
            val chosenModel = if (chat.id in keepWarmChatIds.value && warmModel != null) {
                warmModel
            } else {
                resolution.resolvedModel
            }

            if (chosenModel == null) {
                statusBannerMessage.value =
                    "No ready .litertlm model available. Import or download a model in the Models tab first."
                return@launch
            }

            val effectiveContext = minOf(chosenModel.maxContextTokens, settings.maxContextOverrideTokens)

            // Capture Room history BEFORE appending the new user turn so ConversationConfig.initialMessages
            // replays prior turns and sendMessageStream sends the new user turn once.
            val priorHistory = repository.getMessages(chat.id)
            val resolvedRefs = repository.resolveChatReferences(
                sourceChatId = chat.id,
                searchQuery = text,
            )
            val builtPrompt = promptBuilder.build(
                chatSystemPrompt = chat.systemPrompt,
                referencedChats = resolvedRefs,
                historyMessages = priorHistory,
                pendingUserMessage = text,
                maxContextTokens = effectiveContext,
                outputReserveTokens = settings.outputReserveTokens,
            )
            liveBudget.value = builtPrompt.budget

            composerDraft.value = ""
            if (priorHistory.isEmpty() && chat.title == "New Chat") {
                repository.updateChatTitle(chat.id, text.take(48))
            }
            repository.appendMessage(
                chatId = chat.id,
                role = MessageRole.USER,
                content = text,
                modelId = null,
            )
            repository.updateChatModel(chat.id, chosenModel.id)

            val result = inferenceManager.sendMessage(
                chatId = chat.id,
                model = chosenModel,
                backend = settings.preferredBackend,
                builtPrompt = builtPrompt,
                userText = text,
                maxOutputTokens = settings.outputReserveTokens,
                enableThinking = settings.enableThinking,
                cpuThreadCount = settings.cpuThreadCount,
                maxContextTokens = effectiveContext,
            )

            result.onSuccess { replyText ->
                val cleaned = replyText.trim()
                if (cleaned.isNotEmpty()) {
                    repository.appendMessage(
                        chatId = chat.id,
                        role = MessageRole.ASSISTANT,
                        content = cleaned,
                        modelId = chosenModel.id,
                    )
                }
            }.onFailure { err ->
                statusBannerMessage.value = err.message ?: "Model generation failed"
            }
        }
    }

    fun stopGeneration() {
        inferenceManager.cancelGeneration()
    }

    fun unloadModel() {
        viewModelScope.launch {
            inferenceManager.unloadEngine()
        }
    }

    // --- Cross-Chat Referencing (Invalidates Active Conversation Immediately) ---

    fun attachChatRef(targetChatId: String, mode: ChatRefMode = ChatRefMode.SUMMARY) {
        val sourceChatId = selectedChatId.value ?: return
        viewModelScope.launch {
            repository.attachChatRef(sourceChatId, targetChatId, mode)
            inferenceManager.invalidateConversation(sourceChatId)
        }
    }

    fun updateChatRefMode(targetChatId: String, mode: ChatRefMode) {
        val sourceChatId = selectedChatId.value ?: return
        viewModelScope.launch {
            repository.attachChatRef(sourceChatId, targetChatId, mode)
            inferenceManager.invalidateConversation(sourceChatId)
        }
    }

    fun detachChatRef(targetChatId: String) {
        val sourceChatId = selectedChatId.value ?: return
        viewModelScope.launch {
            repository.detachChatRef(sourceChatId, targetChatId)
            inferenceManager.invalidateConversation(sourceChatId)
        }
    }

    // --- Chat Summary ---

    fun updateChatSummary(chatId: String, summary: String) {
        viewModelScope.launch {
            repository.updateChatSummary(chatId, summary)
        }
    }

    fun generateLocalSummary(chatId: String) {
        viewModelScope.launch {
            val messages = repository.getMessages(chatId)
            if (messages.isEmpty()) {
                statusBannerMessage.value = "Nothing to summarize yet."
                return@launch
            }
            val transcript = messages.takeLast(12).joinToString("\n") { msg ->
                "${msg.role.name}: ${msg.content}"
            }
            val warmResult = inferenceManager.generateSummaryIfWarm(transcript)
            val summaryText = warmResult?.getOrNull()?.takeIf { it.isNotBlank() }
                ?: repository.buildExtractiveSummary(chatId)
            repository.updateChatSummary(chatId, summaryText)
            statusBannerMessage.value = if (warmResult != null && warmResult.isSuccess) {
                "Summary generated locally with active model."
            } else {
                "Extractive summary saved locally (load a model for AI summary)."
            }
        }
    }

    // --- Presets CRUD ---

    fun savePreset(
        id: String?,
        name: String,
        type: PresetType,
        systemPrompt: String,
        defaultModelId: String?,
    ) {
        viewModelScope.launch {
            repository.savePreset(
                id = id,
                name = name,
                type = type,
                systemPrompt = systemPrompt,
                defaultModelId = defaultModelId,
            )
        }
    }

    fun deletePreset(id: String) {
        viewModelScope.launch {
            repository.deletePreset(id)
        }
    }

    // --- Models Import / Download / Delete ---

    fun isNetworkMetered(): Boolean = storageManager.isNetworkMetered()

    fun importLocalModel(uri: Uri, customName: String?, maxContextTokens: Int) {
        viewModelScope.launch {
            statusBannerMessage.value = "Importing .litertlm model..."
            storageManager.importLocalModel(uri, customName, maxContextTokens)
                .onSuccess { model ->
                    statusBannerMessage.value = "Imported ${model.displayName}."
                }
                .onFailure { err ->
                    statusBannerMessage.value = err.message ?: "Model import failed."
                }
        }
    }

    fun startUrlDownload(
        displayName: String,
        url: String,
        maxContextTokens: Int,
        allowMetered: Boolean,
        existingModelId: String? = null,
    ) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://") && !cleanUrl.startsWith("http://")) {
            statusBannerMessage.value = "Please enter a valid HTTP(S) .litertlm URL."
            return
        }
        viewModelScope.launch {
            val modelId = existingModelId ?: "dl_${UUID.randomUUID().toString().take(8)}"
            val targetFile = storageManager.targetFileForModel(modelId)
            val partFile = storageManager.partialFileForModel(modelId)
            val entity = ModelEntity(
                id = modelId,
                displayName = displayName.trim().ifBlank { "Downloaded Model" },
                filePath = targetFile.absolutePath,
                sizeBytes = 0L,
                sourceUrl = cleanUrl,
                status = ModelStatus.DOWNLOADING,
                maxContextTokens = maxContextTokens.coerceAtLeast(1024),
            )
            repository.upsertModel(entity)
            ModelDownloadWorker.enqueueDownload(
                context = app,
                model = entity,
                partFilePath = partFile.absolutePath,
                allowMetered = allowMetered,
            )
            statusBannerMessage.value = "Download queued for ${entity.displayName}."
        }
    }

    fun cancelDownload(modelId: String) {
        ModelDownloadWorker.cancelDownload(app, modelId)
        viewModelScope.launch {
            repository.updateModelStatus(modelId, ModelStatus.MISSING)
            statusBannerMessage.value = "Download paused (partial file kept for HTTP Range resume)."
        }
    }

    fun deleteModelFile(modelId: String) {
        viewModelScope.launch {
            if (inferenceManager.state.value.loadedModelId == modelId) {
                inferenceManager.unloadEngine()
            }
            storageManager.deleteModelFile(modelId)
                .onSuccess {
                    statusBannerMessage.value = "Model binary deleted. Chat history remains readable."
                }
                .onFailure { err ->
                    statusBannerMessage.value = err.message ?: "Could not delete model file."
                }
        }
    }

    // --- Settings & Backup ---

    fun setGlobalDefaultModel(modelId: String?) {
        viewModelScope.launch {
            repository.setDefaultModelId(modelId)
        }
    }

    fun setAutoUnloadOnBackground(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoUnloadOnBackground(enabled)
        }
    }

    fun setOutputReserveTokens(tokens: Int) {
        viewModelScope.launch {
            repository.setOutputReserveTokens(tokens)
        }
    }

    fun setPreferredBackend(backend: PreferredBackend) {
        viewModelScope.launch {
            repository.setPreferredBackend(backend)
            if (inferenceManager.state.value.isLoaded) {
                inferenceManager.unloadEngine()
                statusBannerMessage.value =
                    "Switched backend to ${backend.name}. Model will reload on next Send."
            }
        }
    }

    fun setEnableThinking(enabled: Boolean) {
        viewModelScope.launch {
            repository.setEnableThinking(enabled)
            inferenceManager.invalidateConversation()
            statusBannerMessage.value = if (enabled) {
                "Thinking Mode ON (slower, shows reasoning)."
            } else {
                "Fast Mode ON (thinking disabled for quicker replies)."
            }
        }
    }

    fun setCpuThreadCount(threads: Int) {
        viewModelScope.launch {
            repository.setCpuThreadCount(threads)
            if (inferenceManager.state.value.isLoaded) {
                inferenceManager.unloadEngine()
                statusBannerMessage.value = "Updated CPU threads. Model will reload on next Send."
            }
        }
    }

    fun setMaxContextOverrideTokens(tokens: Int) {
        viewModelScope.launch {
            repository.setMaxContextOverrideTokens(tokens)
            if (inferenceManager.state.value.isLoaded) {
                inferenceManager.unloadEngine()
                statusBannerMessage.value = "Updated context window to $tokens tokens. Model will reload on next Send."
            }
        }
    }

    fun exportBackupJson() {
        viewModelScope.launch {
            exportedBackupJson.value = repository.exportBackupJson()
        }
    }

    fun clearExportedBackupPreview() {
        exportedBackupJson.value = null
    }

    fun clearStatusBanner() {
        statusBannerMessage.value = null
    }
}
