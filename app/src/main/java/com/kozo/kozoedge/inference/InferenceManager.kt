package com.kozo.kozoedge.inference

import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.BuiltConversationPrompt
import com.kozo.kozoedge.domain.TokenEstimator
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

data class TurnPerformanceStats(
    val ttftMs: Long,
    val totalMs: Long,
    val estimatedTokens: Int,
    val tokensPerSecond: Double,
    val backendLabel: String,
)

data class InferenceEngineState(
    val phase: EnginePhase = EnginePhase.UNLOADED,
    val loadedModelId: String? = null,
    val loadedModelName: String? = null,
    val loadedModelPath: String? = null,
    val activeBackend: PreferredBackend? = null,
    val activeChatId: String? = null,
    val streamingChatId: String? = null,
    val streamingText: String = "",
    val streamingThought: String = "",
    val lastTurnStats: TurnPerformanceStats? = null,
    val lastError: String? = null,
) {
    val isLoaded: Boolean
        get() = loadedModelId != null && (phase == EnginePhase.READY || phase == EnginePhase.GENERATING)

    val isGenerating: Boolean
        get() = phase == EnginePhase.GENERATING
}

private data class EngineSignature(
    val modelId: String,
    val modelPath: String,
    val requestedBackend: PreferredBackend,
    val cpuThreadCount: Int,
    val maxNumTokens: Int,
)

private data class ConversationSignature(
    val chatId: String,
    val modelId: String,
    val systemInstructionHash: Int,
    val enableThinking: Boolean,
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
 * - `PreferredBackend.AUTO` tries GPU first and automatically falls back to CPU if GPU
 *   initialization or first-turn execution fails, without double-closing failed engines.
 * - Lazy-loading: opening a chat never invokes this manager; loading occurs only on Send or
 *   explicit user Switch/Warm-up.
 */
class InferenceManager(
    private val cacheDirPath: String,
    private val engineFactory: LlmEngineFactory = LiteRtLmEngineFactory(),
    customDispatcher: CoroutineDispatcher? = null,
    private val nanoClock: () -> Long = { System.nanoTime() },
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
    private var activeEngineSig: EngineSignature? = null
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
        cpuThreadCount: Int = 4,
        maxContextTokens: Int = model.maxContextTokens,
    ): Result<Unit> = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            runCatching {
                ensureModelLoadedLocked(
                    model = model,
                    requestedBackend = backend,
                    cpuThreadCount = cpuThreadCount,
                    maxContextTokens = maxContextTokens,
                )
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
     * [chatId], [builtPrompt.systemInstruction], and [enableThinking], and streams tokens for [userText].
     *
     * When [backend] is [PreferredBackend.AUTO] and a GPU conversation fails on first execution
     * (for example, missing OpenCL library on older devices), transparently falls back to CPU once.
     */
    suspend fun sendMessage(
        chatId: String,
        model: ModelEntity,
        backend: PreferredBackend,
        builtPrompt: BuiltConversationPrompt,
        userText: String,
        maxOutputTokens: Int? = null,
        enableThinking: Boolean = false,
        cpuThreadCount: Int = 4,
        maxContextTokens: Int = model.maxContextTokens,
        onToken: suspend (accumulatedText: String) -> Unit = {},
    ): Result<String> = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            try {
                ensureModelLoadedLocked(
                    model = model,
                    requestedBackend = backend,
                    cpuThreadCount = cpuThreadCount,
                    maxContextTokens = maxContextTokens,
                )
                val reply = runTurnLocked(
                    chatId = chatId,
                    model = model,
                    builtPrompt = builtPrompt,
                    userText = userText,
                    maxOutputTokens = maxOutputTokens,
                    enableThinking = enableThinking,
                    cpuThreadCount = cpuThreadCount,
                    onToken = onToken,
                )
                Result.success(reply)
            } catch (e: CancellationException) {
                cancelStreamingSignal()
                _state.update {
                    it.copy(
                        phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.UNLOADED,
                        streamingChatId = null,
                        streamingText = "",
                        streamingThought = "",
                    )
                }
                throw e
            } catch (e: Exception) {
                // If AUTO picked GPU and execution failed (e.g. OpenCL runtime error on first reply),
                // cleanly release GPU and retry once on CPU.
                val wasAutoGpu = backend == PreferredBackend.AUTO &&
                    activeEngine?.spec?.backend == PreferredBackend.GPU
                if (wasAutoGpu) {
                    try {
                        ensureModelLoadedLocked(
                            model = model,
                            requestedBackend = PreferredBackend.CPU,
                            cpuThreadCount = cpuThreadCount,
                            maxContextTokens = maxContextTokens,
                            overrideSigBackend = PreferredBackend.AUTO,
                        )
                        val fallbackReply = runTurnLocked(
                            chatId = chatId,
                            model = model,
                            builtPrompt = builtPrompt,
                            userText = userText,
                            maxOutputTokens = maxOutputTokens,
                            enableThinking = enableThinking,
                            cpuThreadCount = cpuThreadCount,
                            onToken = onToken,
                        )
                        return@withLock Result.success(fallbackReply)
                    } catch (fallbackErr: CancellationException) {
                        throw fallbackErr
                    } catch (fallbackErr: Exception) {
                        _state.update {
                            it.copy(
                                phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.ERROR,
                                streamingChatId = null,
                                streamingText = "",
                                streamingThought = "",
                                lastError = fallbackErr.message ?: "Inference failed",
                            )
                        }
                        return@withLock Result.failure(fallbackErr)
                    }
                }

                _state.update {
                    it.copy(
                        phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.ERROR,
                        streamingChatId = null,
                        streamingText = "",
                        streamingThought = "",
                        lastError = e.message ?: "Inference failed",
                    )
                }
                Result.failure(e)
            }
        }
    }

    private suspend fun runTurnLocked(
        chatId: String,
        model: ModelEntity,
        builtPrompt: BuiltConversationPrompt,
        userText: String,
        maxOutputTokens: Int?,
        enableThinking: Boolean,
        cpuThreadCount: Int,
        onToken: suspend (accumulatedText: String) -> Unit,
    ): String {
        val desiredSig = ConversationSignature(
            chatId = chatId,
            modelId = model.id,
            systemInstructionHash = builtPrompt.systemInstruction.hashCode(),
            enableThinking = enableThinking,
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
                    enableThinking = enableThinking,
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
                streamingThought = "",
                lastError = null,
            )
        }

        val startNanos = nanoClock()
        var firstVisibleNanos = -1L
        val accumulator = StringBuilder()
        val thoughtAccumulator = StringBuilder()
        var streamFailure: Throwable? = null

        isStreamActive = true
        val streamJob = scope.launch(engineDispatcher) {
            try {
                conversation.sendMessageStream(
                    userText = userText,
                    enableThinking = enableThinking,
                ).collect { chunk ->
                    if (chunk.thought.isNotEmpty()) {
                        thoughtAccumulator.append(chunk.thought)
                    }
                    if (chunk.text.isNotEmpty()) {
                        if (firstVisibleNanos < 0L) {
                            firstVisibleNanos = nanoClock()
                        }
                        accumulator.append(chunk.text)
                    }
                    val currentText = accumulator.toString()
                    val currentThought = thoughtAccumulator.toString()
                    _state.update {
                        it.copy(
                            streamingText = currentText,
                            streamingThought = currentThought,
                        )
                    }
                    if (chunk.text.isNotEmpty()) {
                        onToken(currentText)
                    }
                }
            } catch (t: Throwable) {
                streamFailure = t
            }
        }
        activeStreamJob = streamJob

        try {
            streamJob.join()
        } finally {
            isStreamActive = false
            activeStreamJob = null
        }

        streamFailure?.let { throw it }

        val endNanos = nanoClock()
        val totalMs = ((endNanos - startNanos) / 1_000_000L).coerceAtLeast(1L)
        val ttftMs = if (firstVisibleNanos >= startNanos) {
            ((firstVisibleNanos - startNanos) / 1_000_000L).coerceAtLeast(1L)
        } else {
            totalMs
        }

        if (streamJob.isCancelled && accumulator.isEmpty()) {
            _state.update {
                it.copy(
                    phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.UNLOADED,
                    streamingChatId = null,
                    streamingText = "",
                    streamingThought = "",
                )
            }
            return ""
        }

        val finalReply = accumulator.toString()
        val estTokens = TokenEstimator.estimateTextTokens(finalReply + thoughtAccumulator.toString())
        val decodeMs = (totalMs - ttftMs).coerceAtLeast(1L)
        val tps = if (estTokens > 0) (estTokens * 1000.0) / decodeMs.toDouble() else 0.0
        val actualBackend = activeEngine?.spec?.backend ?: PreferredBackend.CPU
        val backendLabel = if (actualBackend == PreferredBackend.GPU) {
            "GPU"
        } else {
            if (cpuThreadCount > 0) "CPU ${cpuThreadCount}T" else "CPU"
        }

        _state.update {
            it.copy(
                phase = if (activeEngine != null) EnginePhase.READY else EnginePhase.UNLOADED,
                streamingChatId = null,
                streamingText = "",
                streamingThought = "",
                lastTurnStats = TurnPerformanceStats(
                    ttftMs = ttftMs,
                    totalMs = totalMs,
                    estimatedTokens = estTokens,
                    tokensPerSecond = tps,
                    backendLabel = backendLabel,
                ),
            )
        }
        return finalReply
    }

    /**
     * Generates a concise local summary using the currently warm engine (without loading a new
     * engine if unloaded). Always runs with `enableThinking = false` for fast summaries.
     */
    suspend fun generateSummaryIfWarm(
        transcript: String,
    ): Result<String>? = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            val engine = activeEngine ?: return@withLock null
            var tempConv: LlmConversationHandle? = null
            try {
                closeConversationLocked()
                tempConv = engine.createConversation(
                    LlmConversationSpec(
                        systemInstruction = "Summarize the following conversation in 3 concise bullet points (under 100 words). Include only factual topics, decisions, and names.",
                        initialHistory = emptyList(),
                        maxOutputTokens = 256,
                        enableThinking = false,
                    ),
                )
                val out = StringBuilder()
                tempConv.sendMessageStream(transcript, enableThinking = false).collect { chunk ->
                    if (chunk.text.isNotEmpty()) {
                        out.append(chunk.text)
                    }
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

    fun cancelGeneration() {
        cancelStreamingSignal()
    }

    suspend fun invalidateConversation(chatId: String? = null) = withContext(engineDispatcher) {
        lifecycleMutex.withLock {
            if (chatId == null || activeConversationSig?.chatId == chatId) {
                awaitStreamStopLocked()
                closeConversationLocked()
            }
        }
    }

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
        requestedBackend: PreferredBackend,
        cpuThreadCount: Int,
        maxContextTokens: Int,
        overrideSigBackend: PreferredBackend? = null,
    ) {
        val effectiveContext = maxContextTokens.coerceIn(1024, model.maxContextTokens.coerceAtLeast(1024))
        val desiredSig = EngineSignature(
            modelId = model.id,
            modelPath = model.filePath,
            requestedBackend = overrideSigBackend ?: requestedBackend,
            cpuThreadCount = cpuThreadCount,
            maxNumTokens = effectiveContext,
        )

        if (activeEngine != null && activeEngineSig == desiredSig) {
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
                activeBackend = null,
                lastError = null,
            )
        }

        val backendsToTry = when (requestedBackend) {
            PreferredBackend.AUTO -> listOf(PreferredBackend.GPU, PreferredBackend.CPU)
            PreferredBackend.GPU -> listOf(PreferredBackend.GPU)
            PreferredBackend.CPU -> listOf(PreferredBackend.CPU)
        }

        var lastException: Exception? = null
        for (concreteBackend in backendsToTry) {
            val spec = LlmEngineSpec(
                modelId = model.id,
                modelPath = model.filePath,
                cacheDir = cacheDirPath,
                maxNumTokens = effectiveContext,
                backend = concreteBackend,
                cpuThreadCount = cpuThreadCount,
            )
            val candidate = engineFactory.create(spec)
            try {
                candidate.initialize()
                activeEngine = candidate
                activeEngineSig = desiredSig
                _state.value = InferenceEngineState(
                    phase = EnginePhase.READY,
                    loadedModelId = model.id,
                    loadedModelName = model.displayName,
                    loadedModelPath = model.filePath,
                    activeBackend = concreteBackend,
                    activeChatId = null,
                    streamingChatId = null,
                    streamingText = "",
                    streamingThought = "",
                    lastError = null,
                )
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never call close() on an engine whose initialize() threw.
                lastException = e
            }
        }

        activeEngine = null
        activeEngineSig = null
        val err = lastException ?: IllegalStateException("Failed to initialize ${model.displayName}")
        _state.value = InferenceEngineState(
            phase = EnginePhase.ERROR,
            lastError = err.message ?: "Failed to initialize ${model.displayName}",
        )
        throw err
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
        activeEngineSig = null
        if (engine != null) {
            runCatching { engine.close() }
        }
        _state.value = InferenceEngineState(phase = EnginePhase.UNLOADED)
    }
}
