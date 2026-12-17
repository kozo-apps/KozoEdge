package com.kozo.kozoedge.inference

import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.BuiltConversationPrompt
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class EnginePhase {
    UNLOADED,
    LOADING,
    READY,
    GENERATING,
    UNLOADING,
    ERROR,
}

data class InferenceEngineState(
    val phase: EnginePhase = EnginePhase.UNLOADED,
    val loadedModelId: String? = null,
    val loadedModelName: String? = null,
    val loadedModelPath: String? = null,
    val activeChatId: String? = null,
    val streamingChatId: String? = null,
    val streamingText: String = "",
    val lastError: String? = null,
) {
    val isLoaded: Boolean
        get() = loadedModelId != null && (phase == EnginePhase.READY || phase == EnginePhase.GENERATING)

    val isGenerating: Boolean
        get() = phase == EnginePhase.GENERATING
}

private data class ConversationSignature(
    val chatId: String,
    val modelId: String,
    val systemInstructionHash: Int,
)

/**
 * Application-scoped single-engine state machine for LiteRT-LM.
 *
 * Guarantees:
 * - All `initialize()`, `createConversation()`, `sendMessageStream()`, `cancelProcess()`,
 *   and `close()` operations execute strictly on one dedicated single-thread background dispatcher.
 * - At most one LiteRT-LM engine exists in RAM at any moment; switching models cancels active
 *   streaming, closes the conversation and engine cleanly, and ONLY THEN calls `initialize()`
 *   on the next model.
 * - Lazy-loading: opening a chat never invokes this manager; loading occurs only on Send or
 *   explicit user Switch/Load.
 * - Mid-conversation `chat_refs` edits call [invalidateConversation] so the active conversation
 *   is discarded and rebuilt with fresh `systemInstruction` and `initialMessages` on the next turn.
 */
class InferenceManager(
    private val cacheDirPath: String,
    private val engineFactory: LlmEngineFactory = LiteRtLmEngineFactory(),
    customDispatcher: CoroutineDispatcher? = null,
) {
    private val ownedDispatcher: ExecutorCoroutineDispatcher? =
        if (customDispatcher == null) {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "KozoEdge-LiteRT-Engine").apply { isDaemon = true }
            }.asCoroutineDispatcher()
        } else {
            null
        }

    private val engineDispatcher: CoroutineDispatcher = customDispatcher ?: ownedDispatcher!!
    private val scope = CoroutineScope(SupervisorJob() + engineDispatcher)
    private val lifecycleMutex = Mutex()

    private var activeEngine: LlmEngineHandle? = null
    private var activeConversation: LlmConversationHandle? = null
    private var activeConversationSig: ConversationSignature? = null
    private var activeStreamJob: Job? = null

    @Volatile
    private var isStreamActive: Boolean = false

    private val _state = MutableStateFlow(InferenceEngineState())
    val state: StateFlow<InferenceEngineState> = _state.asStateFlow()

    /**
     * Explicitly preloads or switches to [model], ensuring any existing streaming is stopped
     * and the previous engine is fully closed before `initialize()` runs on the new model.
     */
    suspend fun switchModel(
        model: ModelEntity,
        backend: PreferredBackend,
    ): Result<Unit> = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            runCatching {
                ensureModelLoadedLocked(model, backend)
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _state.update {
                    it.copy(
                        phase = EnginePhase.ERROR,
                        lastError = err.message ?: "Failed to load ${model.displayName}",
                    )
                }
            }
        }
    }

    /**
     * Lazy-loads [model] if not already warm, ensures the active [LlmConversationHandle] matches
     * [chatId] and [builtPrompt.systemInstruction] (rebuilding with Room history if the chat,
     * model, or attached `chat_refs` changed), and streams tokens for [userText].
     */
    suspend fun sendMessage(
        chatId: String,
        model: ModelEntity,
        backend: PreferredBackend,
        builtPrompt: BuiltConversationPrompt,
        userText: String,
        maxOutputTokens: Int? = null,
        onToken: suspend (accumulatedText: String) -> Unit = {},
    ): Result<String> = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            try {
                ensureModelLoadedLocked(model, backend)

                val desiredSig = ConversationSignature(
                    chatId = chatId,
                    modelId = model.id,
                    systemInstructionHash = builtPrompt.systemInstruction.hashCode(),
                )

                val conversation = if (
                    activeConversation != null && activeConversationSig == desiredSig
                ) {
                    activeConversation!!
                } else {
                    closeConversationLocked()
                    val engine = checkNotNull(activeEngine) { "Engine unexpectedly null after load" }
                    val created = engine.createConversation(
                        LlmConversationSpec(
                            systemInstruction = builtPrompt.systemInstruction,
                            initialHistory = builtPrompt.initialHistory,
                            maxOutputTokens = maxOutputTokens,
                        ),
                    )
                    activeConversation = created
                    activeConversationSig = desiredSig
                    _state.update { it.copy(activeChatId = chatId) }
                    created
                }

                _state.update {
                    it.copy(
                        phase = EnginePhase.GENERATING,
                        activeChatId = chatId,
                        streamingChatId = chatId,
                        streamingText = "",
                        lastError = null,
                    )
                }

                val accumulator = StringBuilder()
                isStreamActive = true
                val streamJob = scope.launch(engineDispatcher) {
                    conversation.sendMessageStream(userText).collect { chunk ->
                        accumulator.append(chunk)
                        val currentText = accumulator.toString()
                        _state.update { it.copy(streamingText = currentText) }
                        onToken(currentText)
                    }
                }
                activeStreamJob = streamJob

                try {
                    streamJob.join()
                } finally {
                    isStreamActive = false
                    activeStreamJob = null
                }

                if (streamJob.isCancelled && accumulator.isEmpty()) {
                    _state.update {
                        it.copy(
                            phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.UNLOADED,
                            streamingChatId = null,
                            streamingText = "",
                        )
                    }
                    return@withLock Result.success("")
                }

                val finalReply = accumulator.toString()
                _state.update {
                    it.copy(
                        phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.UNLOADED,
                        streamingChatId = null,
                        streamingText = "",
                    )
                }
                Result.success(finalReply)
            } catch (e: CancellationException) {
                cancelStreamingSignal()
                _state.update {
                    it.copy(
                        phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.UNLOADED,
                        streamingChatId = null,
                        streamingText = "",
                    )
                }
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.ERROR,
                        streamingChatId = null,
                        streamingText = "",
                        lastError = e.message ?: "Inference failed",
                    )
                }
                Result.failure(e)
            }
        }
    }

    /**
     * Generates a concise local summary using the currently warm engine (without loading a new
     * engine if unloaded). Uses an isolated ephemeral conversation so it never pollutes active
     * chat history, closing the ephemeral conversation immediately afterward.
     */
    suspend fun generateSummaryIfWarm(
        transcript: String,
    ): Result<String>? = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            val engine = activeEngine ?: return@withLock null
            var tempConv: LlmConversationHandle? = null
            try {
                // Close any active conversation first so only one conversation runs on the engine.
                closeConversationLocked()
                tempConv = engine.createConversation(
                    LlmConversationSpec(
                        systemInstruction = "Summarize the following conversation in 3 concise bullet points (under 100 words). Include only factual topics, decisions, and names.",
                        initialHistory = emptyList(),
                        maxOutputTokens = 256,
                    ),
                )
                val out = StringBuilder()
                tempConv.sendMessageStream(transcript).collect { chunk ->
                    out.append(chunk)
                }
                Result.success(out.toString().trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                runCatching { tempConv?.close() }
            }
        }
    }

    /**
     * Signals the active LiteRT-LM conversation to stop generating immediately.
     */
    fun cancelGeneration() {
        cancelStreamingSignal()
    }

    /**
     * Discards the active conversation when `chat_refs` are attached, modified, or detached
     * mid-chat so stale context drops out immediately on the next turn while keeping the engine warm.
     */
    suspend fun invalidateConversation(chatId: String? = null) = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            if (chatId == null || activeConversationSig?.chatId == chatId) {
                awaitStreamStopLocked()
                closeConversationLocked()
            }
        }
    }

    /**
     * Cleanly stops any active generation and releases both Conversation and Engine from RAM.
     * Safe to invoke from background lifecycle callbacks (`auto_unload_on_background`) or
     * when deleting the currently loaded model file.
     */
    suspend fun unloadEngine() = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            releaseAllLocked()
        }
    }

    fun unloadEngineAsync() {
        scope.launch {
            lifecycleMutex.withLock {
                releaseAllLocked()
            }
        }
    }

    fun shutdown() {
        scope.launch {
            lifecycleMutex.withLock {
                releaseAllLocked()
            }
            ownedDispatcher?.close()
        }.invokeOnCompletion {
            scope.cancel()
        }
    }

    private fun cancelStreamingSignal() {
        runCatching { activeConversation?.cancelProcess() }
        activeStreamJob?.cancel()
    }

    private suspend fun ensureModelLoadedLocked(
        model: ModelEntity,
        backend: PreferredBackend,
    ) {
        val current = activeEngine
        if (
            current != null &&
            current.spec.modelId == model.id &&
            current.spec.modelPath == model.filePath &&
            current.spec.backend == backend
        ) {
            return
        }

        // Strict single-engine guarantee: cancel streaming & close old engine BEFORE initialize().
        releaseAllLocked()

        _state.update {
            it.copy(
                phase = EnginePhase.LOADING,
                loadedModelId = null,
                loadedModelName = model.displayName,
                loadedModelPath = null,
                lastError = null,
            )
        }

        val spec = LlmEngineSpec(
            modelId = model.id,
            modelPath = model.filePath,
            cacheDir = cacheDirPath,
            maxNumTokens = model.maxContextTokens.coerceAtLeast(1024),
            backend = backend,
        )
        val nextEngine = engineFactory.create(spec)
        try {
            nextEngine.initialize()
            activeEngine = nextEngine
            _state.value = InferenceEngineState(
                phase = EnginePhase.READY,
                loadedModelId = model.id,
                loadedModelName = model.displayName,
                loadedModelPath = model.filePath,
                activeChatId = null,
                streamingChatId = null,
                streamingText = "",
                lastError = null,
            )
        } catch (e: Exception) {
            // Never call close() on an engine whose initialize() threw.
            activeEngine = null
            _state.value = InferenceEngineState(
                phase = EnginePhase.ERROR,
                lastError = e.message ?: "Failed to initialize ${model.displayName}",
            )
            throw e
        }
    }

    private suspend fun awaitStreamStopLocked() {
        if (!isStreamActive && activeStreamJob == null) return
        cancelStreamingSignal()
        var attempts = 0
        while (isStreamActive && attempts < 50) {
            runCatching { activeConversation?.cancelProcess() }
            delay(25)
            attempts++
        }
        activeStreamJob?.join()
        activeStreamJob = null
        isStreamActive = false
    }

    private fun closeConversationLocked() {
        val conv = activeConversation
        activeConversation = null
        activeConversationSig = null
        if (conv != null) {
            runCatching { conv.close() }
        }
    }

    private suspend fun releaseAllLocked() {
        if (activeEngine == null && activeConversation == null) {
            _state.value = InferenceEngineState(phase = EnginePhase.UNLOADED)
            return
        }
        _state.update { it.copy(phase = EnginePhase.UNLOADING) }
        awaitStreamStopLocked()
        closeConversationLocked()

        val engine = activeEngine
        activeEngine = null
        if (engine != null) {
            runCatching { engine.close() }
        }
        _state.value = InferenceEngineState(phase = EnginePhase.UNLOADED)
    }
}
