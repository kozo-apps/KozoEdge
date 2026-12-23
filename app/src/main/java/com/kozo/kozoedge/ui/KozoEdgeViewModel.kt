package com.kozo.kozoedge.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kozo.kozoedge.KozoEdgeApplication
import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.ChatRefEntity
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.MessageEntity
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.CuratedModelCatalogItem
import com.kozo.kozoedge.domain.DeviceRamDetector
import com.kozo.kozoedge.domain.HardwareRamAdvisor
import com.kozo.kozoedge.domain.ModelCatalog
import com.kozo.kozoedge.domain.ModelResolutionResult
import com.kozo.kozoedge.domain.ModelResolutionSource
import com.kozo.kozoedge.domain.PromptBuilder
import com.kozo.kozoedge.domain.RamTier
import com.kozo.kozoedge.domain.RankedCatalogModel
import com.kozo.kozoedge.domain.TokenBudget
import com.kozo.kozoedge.domain.WarmModelSwitchPrompt
import com.kozo.kozoedge.download.CopiedAttachment
import com.kozo.kozoedge.download.DownloadProgressSnapshot
import com.kozo.kozoedge.download.ModelDownloadWorker
import com.kozo.kozoedge.download.StorageSpaceInfo
import com.kozo.kozoedge.inference.EnginePhase
import com.kozo.kozoedge.inference.InferenceEngineState
import com.kozo.kozoedge.inference.LlmSamplerConfig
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

data class AttachedChatUi(
    val ref: ChatRefEntity,
    val targetChat: ChatEntity,
)

data class KozoEdgeUiState(
    val activeChatMode: ChatMode = ChatMode.CHAT,
    val chats: List<ChatEntity> = emptyList(),
    val allChats: List<ChatEntity> = emptyList(),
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
    val pendingAttachment: CopiedAttachment? = null,
    val storageInfo: StorageSpaceInfo = StorageSpaceInfo(0L, 0L),
    val installedModelBytes: Long = 0L,
    val detectedRamBytes: Long = 4L * 1024L * 1024L * 1024L,
    val effectiveRamTier: RamTier = RamTier.GB_4,
    val npuLibraryPresent: Boolean = false,
    val rankedCatalog: List<RankedCatalogModel> = emptyList(),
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

    private val detectedRamBytes: Long = DeviceRamDetector.detectTotalRamBytes(app)
    private val npuLibraryPresent: Boolean = DeviceRamDetector.isNpuLibraryPresent(app)

    private val activeChatMode = MutableStateFlow(ChatMode.CHAT)
    private val chatSearchQuery = MutableStateFlow("")
    private val selectedChatId = MutableStateFlow<String?>(null)
    private val composerDraft = MutableStateFlow("")
    private val pendingAttachment = MutableStateFlow<CopiedAttachment?>(null)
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

    private val chatsFlow = combine(activeChatMode, chatSearchQuery) { mode, query ->
        mode to query
    }.flatMapLatest { (mode, query) ->
        repository.observeChatsByMode(mode, query)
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
        val activeMode: ChatMode,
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
        val attachment: CopiedAttachment?,
        val keepWarmIds: Set<String>,
        val budget: TokenBudget,
        val banner: String?,
        val backupJson: String?,
    )

    private val coreBundleFlow = combine(
        activeChatMode,
        chatsFlow,
        allChatsFlow,
        selectedChatFlow,
        messagesFlow,
    ) { mode, chats, allChats, selectedChat, messages ->
        CoreDataBundle(mode, chats, allChats, selectedChat, messages, emptyList())
    }.combine(refsFlow) { core, refs ->
        core.copy(refs = refs)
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
        pendingAttachment,
        keepWarmChatIds,
        liveBudget,
    ) { query, draft, attachment, keepIds, budget ->
        UiMetaBundle(query, draft, attachment, keepIds, budget, null, null)
    }.combine(statusBannerMessage) { meta, banner ->
        meta.copy(banner = banner)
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

        val effectiveTier = HardwareRamAdvisor.effectiveRamTier(
            detectedBytes = detectedRamBytes,
            manualOverrideGb = config.settings.ramOverrideGb,
        )
        val rankedCatalog = HardwareRamAdvisor.rankCatalog(
            catalog = ModelCatalog.ITEMS,
            effectiveRamGb = effectiveTier.gb,
        )

        KozoEdgeUiState(
            activeChatMode = core.activeMode,
            chats = core.chats,
            allChats = core.allChats,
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
            pendingAttachment = meta.attachment,
            storageInfo = storageManager.getStorageSpace(),
            installedModelBytes = storageManager.totalInstalledModelBytes(),
            detectedRamBytes = detectedRamBytes,
            effectiveRamTier = effectiveTier,
            npuLibraryPresent = npuLibraryPresent,
            rankedCatalog = rankedCatalog,
            statusBannerMessage = meta.banner,
            exportedBackupJson = meta.backupJson,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = KozoEdgeUiState(
            detectedRamBytes = detectedRamBytes,
            effectiveRamTier = HardwareRamAdvisor.detectTierFromBytes(detectedRamBytes),
            npuLibraryPresent = npuLibraryPresent,
            rankedCatalog = HardwareRamAdvisor.rankCatalog(
                catalog = ModelCatalog.ITEMS,
                effectiveRamGb = HardwareRamAdvisor.detectTierFromBytes(detectedRamBytes).gb,
            ),
        ),
    )

    init {
        viewModelScope.launch {
            repository.seedStarterPresetsIfNeeded()
            storageManager.reconcileModelFiles()
            val existingInDefaultMode = repository.getChatsByMode(ChatMode.CHAT)
            if (existingInDefaultMode.isNotEmpty() && selectedChatId.value == null) {
                selectedChatId.value = existingInDefaultMode.first().id
            }
        }

        viewModelScope.launch {
            combine(
                selectedChatFlow,
                messagesFlow,
                refsFlow,
                composerDraft,
                pendingAttachment,
            ) { chat, messages, _, draft, attachment ->
                Tuple5(chat, messages, draft, attachment, Unit)
            }.combine(repository.settingsFlow) { tuple, settings ->
                Tuple5(tuple.a, tuple.b, tuple.c, tuple.d, settings)
            }.collect { (chat, messages, draft, attachment, settings) ->
                if (chat == null) {
                    liveBudget.value = TokenBudget(
                        systemPromptTokens = 0,
                        referencedContextTokens = 0,
                        historyTokens = 0,
                        pendingUserTokens = 0,
                        outputReserveTokens = settings.outputReserveTokens,
                        maxContextTokens = settings.maxContextOverrideTokens,
                        trimmedTurnCount = 0,
                    )
                    return@collect
                }
                val resolvedRefs = repository.resolveChatReferences(
                    sourceChatId = chat.id,
                    searchQuery = draft,
                )
                val maxTokens = settings.maxContextOverrideTokens
                val pendingText = buildPendingPromptText(draft, attachment)
                val built = promptBuilder.build(
                    chatSystemPrompt = chat.systemPrompt,
                    referencedChats = resolvedRefs,
                    historyMessages = messages,
                    pendingUserMessage = pendingText,
                    maxContextTokens = maxTokens,
                    outputReserveTokens = settings.outputReserveTokens,
                )
                liveBudget.value = built.budget
            }
        }
    }

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    // --- Chat Mode & Navigation (Lazy: NEVER loads an LLM on open) ---

    fun selectChatMode(mode: ChatMode) {
        if (activeChatMode.value == mode) return
        activeChatMode.value = mode
        viewModelScope.launch {
            val modeChats = repository.getChatsByMode(mode)
            selectedChatId.value = modeChats.firstOrNull()?.id
            composerDraft.value = ""
            pendingAttachment.value = null
        }
    }

    fun selectChat(chatId: String) {
        selectedChatId.value = chatId
        composerDraft.value = ""
        pendingAttachment.value = null
    }

    fun updateChatSearchQuery(query: String) {
        chatSearchQuery.value = query
    }

    fun updateComposerDraft(text: String) {
        composerDraft.value = text
    }

    fun attachLocalFile(uri: Uri) {
        viewModelScope.launch {
            storageManager.copyAttachmentToPrivateStorage(uri)
                .onSuccess { copied ->
                    pendingAttachment.value = copied
                }
                .onFailure { err ->
                    statusBannerMessage.value = err.message ?: "Failed to attach file."
                }
        }
    }

    fun clearPendingAttachment() {
        pendingAttachment.value = null
    }

    fun createNewChat(
        title: String,
        mode: ChatMode = activeChatMode.value,
        preset: PresetEntity? = null,
        customSystemPrompt: String? = null,
        explicitModelId: String? = null,
    ) {
        viewModelScope.launch {
            val targetMode = preset?.mode ?: mode
            val chat = repository.createChat(
                title = title,
                mode = targetMode,
                preset = preset,
                customSystemPrompt = customSystemPrompt,
                explicitModelId = explicitModelId,
            )
            activeChatMode.value = targetMode
            selectedChatId.value = chat.id
            composerDraft.value = ""
            pendingAttachment.value = null
        }
    }

    fun deleteChat(chatId: String) {
        viewModelScope.launch {
            if (inferenceManager.state.value.activeChatId == chatId) {
                inferenceManager.invalidateConversation(chatId)
            }
            repository.deleteChat(chatId)
            if (selectedChatId.value == chatId) {
                selectedChatId.value = repository.getChatsByMode(activeChatMode.value).firstOrNull()?.id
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
            inferenceManager.switchModel(
                model = target,
                backend = state.settings.preferredBackend,
                cpuThreadCount = state.settings.cpuThreadCount,
                maxContextTokens = state.settings.maxContextOverrideTokens,
            ).onFailure { err ->
                statusBannerMessage.value = err.message ?: "Failed to switch model"
            }
        }
    }

    fun selectModelForCurrentChat(model: ModelEntity) {
        val state = uiState.value
        val chatId = state.selectedChatId
        viewModelScope.launch {
            if (chatId != null) {
                repository.updateChatModel(chatId, model.id)
                keepWarmChatIds.update { it - chatId }
            } else {
                repository.setDefaultModelId(model.id)
            }
            val warmId = inferenceManager.state.value.loadedModelId
            if (warmId != null && warmId != model.id) {
                inferenceManager.switchModel(
                    model = model,
                    backend = state.settings.preferredBackend,
                    cpuThreadCount = state.settings.cpuThreadCount,
                    maxContextTokens = state.settings.maxContextOverrideTokens,
                ).onFailure { err ->
                    statusBannerMessage.value = err.message ?: "Failed to switch model"
                }
            } else if (chatId != null) {
                inferenceManager.invalidateConversation(chatId)
            }
        }
    }

    // --- Sending & Streaming Messages (Lazy-Loads Model ONLY on Send) ---

    fun sendCurrentDraft() {
        val rawDraft = composerDraft.value.trim()
        val attachment = pendingAttachment.value
        if (rawDraft.isEmpty() && attachment == null) return
        val state = uiState.value
        if (state.engineState.isGenerating) return

        val displayUserText = when {
            rawDraft.isNotEmpty() -> rawDraft
            attachment?.isImage == true -> "Describe this image."
            else -> "Summarize this attached file."
        }
        val promptUserText = buildPendingPromptText(displayUserText, attachment)

        viewModelScope.launch {
            val chat = state.selectedChat ?: repository.createChat(
                title = displayUserText.take(40),
                mode = state.activeChatMode,
                preset = state.presets.firstOrNull { it.mode == state.activeChatMode },
            ).also { selectedChatId.value = it.id }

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
                    "No ready .litertlm model available. Tap the model pill → Find more to download or import one."
                return@launch
            }

            val imagePaths = if (attachment?.isImage == true) {
                if (chosenModel.supportsVision) {
                    listOf(attachment.filePath)
                } else {
                    statusBannerMessage.value =
                        "${chosenModel.displayName} is text-only; sending message without the image."
                    emptyList()
                }
            } else {
                emptyList()
            }

            val effectiveContext = settings.maxContextOverrideTokens
            val priorHistory = repository.getMessages(chat.id)
            val resolvedRefs = repository.resolveChatReferences(
                sourceChatId = chat.id,
                searchQuery = displayUserText,
            )
            val builtPrompt = promptBuilder.build(
                chatSystemPrompt = chat.systemPrompt,
                referencedChats = resolvedRefs,
                historyMessages = priorHistory,
                pendingUserMessage = promptUserText,
                maxContextTokens = effectiveContext,
                outputReserveTokens = settings.outputReserveTokens,
            )
            liveBudget.value = builtPrompt.budget

            composerDraft.value = ""
            pendingAttachment.value = null
            if (priorHistory.isEmpty() && (chat.title == "New Chat" || chat.title == "New K.AI Chat")) {
                repository.updateChatTitle(chat.id, displayUserText.take(48))
            }
            repository.appendMessage(
                chatId = chat.id,
                role = MessageRole.USER,
                content = displayUserText,
                modelId = null,
                attachmentPath = attachment?.filePath,
            )
            repository.updateChatModel(chat.id, chosenModel.id)

            val samplerConfig = LlmSamplerConfig(
                temperature = settings.temperature,
                topK = settings.topK,
                topP = settings.topP,
            )
            val result = inferenceManager.sendMessage(
                chatId = chat.id,
                model = chosenModel,
                backend = settings.preferredBackend,
                builtPrompt = builtPrompt,
                userText = promptUserText,
                imagePaths = imagePaths,
                maxOutputTokens = settings.outputReserveTokens,
                enableThinking = settings.enableThinking,
                samplerConfig = samplerConfig,
                cpuThreadCount = settings.cpuThreadCount,
                maxContextTokens = effectiveContext,
            )

            result.onSuccess { turnResult ->
                val cleaned = turnResult.text.trim()
                if (cleaned.isNotEmpty() || !turnResult.thoughtContent.isNullOrBlank()) {
                    repository.appendMessage(
                        chatId = chat.id,
                        role = MessageRole.ASSISTANT,
                        content = cleaned.ifEmpty { "(Thought-only output)" },
                        modelId = chosenModel.id,
                        thoughtContent = turnResult.thoughtContent,
                        ttftMs = turnResult.ttftMs,
                        tokensPerSec = turnResult.tokensPerSec,
                    )
                }
            }.onFailure { err ->
                statusBannerMessage.value = err.message ?: "Model generation failed"
            }
        }
    }

    private fun buildPendingPromptText(userText: String, attachment: CopiedAttachment?): String {
        val excerpt = attachment?.textExcerpt?.takeIf { !attachment.isImage && it.isNotBlank() }
            ?: return userText
        return "[Attached file: ${attachment.displayName}]\n```\n$excerpt\n```\n\n$userText"
    }

    fun stopGeneration() {
        inferenceManager.cancelGeneration()
    }

    fun unloadModel() {
        viewModelScope.launch {
            inferenceManager.unloadEngine()
        }
    }

    fun notifyMessage(message: String) {
        statusBannerMessage.value = message
    }

    // --- Cross-Chat Referencing ---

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
        mode: ChatMode,
        systemPrompt: String,
        defaultModelId: String?,
    ) {
        viewModelScope.launch {
            repository.savePreset(
                id = id,
                name = name,
                mode = mode,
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

    fun startCatalogDownload(item: CuratedModelCatalogItem, allowMetered: Boolean) {
        startUrlDownload(
            displayName = item.displayName,
            url = item.sourceUrl,
            maxContextTokens = item.maxContextTokens,
            allowMetered = allowMetered,
            existingModelId = item.id,
            sizeBytesHint = item.sizeBytes,
            supportsThinking = item.supportsThinking,
            supportsVision = item.supportsVision,
            minRamGb = item.minRamGb,
        )
    }

    fun startUrlDownload(
        displayName: String,
        url: String,
        maxContextTokens: Int,
        allowMetered: Boolean,
        existingModelId: String? = null,
        sizeBytesHint: Long = 0L,
        supportsThinking: Boolean = false,
        supportsVision: Boolean = false,
        minRamGb: Int = 4,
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
                sizeBytes = sizeBytesHint,
                sourceUrl = cleanUrl,
                status = ModelStatus.DOWNLOADING,
                maxContextTokens = maxContextTokens.coerceAtLeast(1024),
                supportsThinking = supportsThinking,
                supportsVision = supportsVision,
                minRamGb = minRamGb,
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
        viewModelScope.launch { repository.setDefaultModelId(modelId) }
    }

    fun setAutoUnloadOnBackground(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoUnloadOnBackground(enabled) }
    }

    fun setOutputReserveTokens(tokens: Int) {
        viewModelScope.launch { repository.setOutputReserveTokens(tokens) }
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
        }
    }

    fun setCpuThreadCount(threads: Int) {
        viewModelScope.launch {
            repository.setCpuThreadCount(threads)
            if (inferenceManager.state.value.isLoaded) {
                inferenceManager.unloadEngine()
            }
        }
    }

    fun setMaxContextOverrideTokens(tokens: Int) {
        viewModelScope.launch {
            repository.setMaxContextOverrideTokens(tokens)
            if (inferenceManager.state.value.isLoaded) {
                inferenceManager.unloadEngine()
                statusBannerMessage.value = "Context window set to $tokens tokens. Model will reload on next Send."
            }
        }
    }

    fun setTemperature(temperature: Double) {
        viewModelScope.launch { repository.setTemperature(temperature) }
    }

    fun setTopK(topK: Int) {
        viewModelScope.launch { repository.setTopK(topK) }
    }

    fun setTopP(topP: Double) {
        viewModelScope.launch { repository.setTopP(topP) }
    }

    fun resetSamplerDefaults() {
        viewModelScope.launch { repository.resetSamplerDefaults() }
    }

    fun setRamOverrideGb(ramGb: Int?) {
        viewModelScope.launch { repository.setRamOverrideGb(ramGb) }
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
