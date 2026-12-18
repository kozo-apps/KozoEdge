package com.kozo.kozoedge.inference

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.PromptTurn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

/**
 * Configuration passed to [LlmEngineFactory] when creating and initializing a model engine.
 * [backend] is always a concrete backend (`GPU` or `CPU`); `AUTO` resolution happens in [InferenceManager].
 */
data class LlmEngineSpec(
    val modelId: String,
    val modelPath: String,
    val cacheDir: String,
    val maxNumTokens: Int,
    val backend: PreferredBackend,
    val cpuThreadCount: Int = 4,
)

/**
 * Configuration passed to [LlmEngineHandle.createConversation] when starting or rebuilding
 * a conversation with system instructions and Room-backed history turns.
 */
data class LlmConversationSpec(
    val systemInstruction: String,
    val initialHistory: List<PromptTurn>,
    val maxOutputTokens: Int? = null,
    val enableThinking: Boolean = false,
    val thinkingTokenBudget: Int = 256,
)

/**
 * A streamed response chunk separating visible answer tokens ([text]) from optional
 * reasoning tokens emitted on the model's `"thought"` channel ([thought]).
 */
data class LlmStreamChunk(
    val text: String = "",
    val thought: String = "",
)

interface LlmConversationHandle : AutoCloseable {
    fun sendMessageStream(
        userText: String,
        enableThinking: Boolean = false,
        thinkingTokenBudget: Int = 256,
    ): Flow<LlmStreamChunk>

    fun cancelProcess()
}

interface LlmEngineHandle : AutoCloseable {
    val spec: LlmEngineSpec
    fun initialize()
    fun createConversation(config: LlmConversationSpec): LlmConversationHandle
}

fun interface LlmEngineFactory {
    fun create(spec: LlmEngineSpec): LlmEngineHandle
}

/**
 * Production adapter wrapping Google AI Edge LiteRT-LM Kotlin SDK (`com.google.ai.edge.litertlm`).
 */
class LiteRtLmEngineFactory : LlmEngineFactory {
    override fun create(spec: LlmEngineSpec): LlmEngineHandle = LiteRtLmEngineHandle(spec)
}

private class LiteRtLmEngineHandle(
    override val spec: LlmEngineSpec,
) : LlmEngineHandle {
    private var engine: Engine? = null
    private var closed = false

    override fun initialize() {
        val litertBackend = when (spec.backend) {
            PreferredBackend.GPU -> Backend.GPU()
            PreferredBackend.CPU, PreferredBackend.AUTO -> Backend.CPU(
                threadCount = spec.cpuThreadCount.takeIf { it > 0 },
            )
        }
        val config = EngineConfig(
            modelPath = spec.modelPath,
            backend = litertBackend,
            maxNumTokens = spec.maxNumTokens,
            cacheDir = spec.cacheDir,
        )
        val instance = Engine(config)
        // Store engine reference ONLY after initialize() succeeds; LiteRT-LM throws
        // IllegalStateException if close() is called on an engine whose initialize() failed.
        instance.initialize()
        engine = instance
    }

    override fun createConversation(config: LlmConversationSpec): LlmConversationHandle {
        val activeEngine = checkNotNull(engine) { "LiteRT-LM engine is not initialized." }
        val initialMessages = config.initialHistory.map { turn ->
            when (turn.role) {
                MessageRole.USER -> Message.user(turn.content)
                MessageRole.ASSISTANT -> Message.model(turn.content)
            }
        }
        val thinkingCfg = ThinkingConfig(
            enableThinking = config.enableThinking,
            thinkingTokenBudget = if (config.enableThinking) config.thinkingTokenBudget else 0,
        )
        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(config.systemInstruction),
            initialMessages = initialMessages,
            samplerConfig = SamplerConfig(
                topK = 40,
                topP = 0.95,
                temperature = 0.7,
            ),
            extraContext = mapOf("enable_thinking" to config.enableThinking),
            maxOutputToken = config.maxOutputTokens,
            thinkingConfig = thinkingCfg,
        )
        val conversation = activeEngine.createConversation(conversationConfig)
        return LiteRtLmConversationHandle(conversation)
    }

    override fun close() {
        if (closed) return
        closed = true
        val current = engine
        engine = null
        if (current != null && current.isInitialized()) {
            current.close()
        }
    }
}

private class LiteRtLmConversationHandle(
    private val conversation: Conversation,
) : LlmConversationHandle {
    private var closed = false

    override fun sendMessageStream(
        userText: String,
        enableThinking: Boolean,
        thinkingTokenBudget: Int,
    ): Flow<LlmStreamChunk> {
        val thinkingCfg = ThinkingConfig(
            enableThinking = enableThinking,
            thinkingTokenBudget = if (enableThinking) thinkingTokenBudget else 0,
        )
        return conversation.sendMessageStream(
            text = userText,
            extraContext = mapOf("enable_thinking" to enableThinking),
            thinkingConfig = thinkingCfg,
        ).mapNotNull { message ->
            // LiteRT-LM's final end-of-turn chunk has empty content/channels and non-null finishReason.
            val visibleText = message.toString()
            val thoughtText = message.channels["thought"].orEmpty()
            if (visibleText.isEmpty() && thoughtText.isEmpty()) {
                null
            } else {
                LlmStreamChunk(text = visibleText, thought = thoughtText)
            }
        }
    }

    override fun cancelProcess() {
        if (!closed && conversation.isAlive) {
            runCatching { conversation.cancelProcess() }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        if (conversation.isAlive) {
            conversation.close()
        }
    }
}
