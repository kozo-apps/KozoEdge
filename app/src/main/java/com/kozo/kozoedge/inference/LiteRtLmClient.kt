package com.kozo.kozoedge.inference

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.PromptTurn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

/**
 * Configuration passed to [LlmEngineFactory] when creating and initializing a model engine.
 */
data class LlmEngineSpec(
    val modelId: String,
    val modelPath: String,
    val cacheDir: String,
    val maxNumTokens: Int,
    val backend: PreferredBackend,
)

/**
 * Configuration passed to [LlmEngineHandle.createConversation] when starting or rebuilding
 * a conversation with system instructions and Room-backed history turns.
 */
data class LlmConversationSpec(
    val systemInstruction: String,
    val initialHistory: List<PromptTurn>,
    val maxOutputTokens: Int? = null,
)

interface LlmConversationHandle : AutoCloseable {
    fun sendMessageStream(userText: String): Flow<String>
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
            PreferredBackend.CPU -> Backend.CPU()
            PreferredBackend.GPU -> Backend.GPU()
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
        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(config.systemInstruction),
            initialMessages = initialMessages,
            samplerConfig = SamplerConfig(
                topK = 40,
                topP = 0.95,
                temperature = 0.7,
            ),
            maxOutputToken = config.maxOutputTokens,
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

    override fun sendMessageStream(userText: String): Flow<String> {
        return conversation.sendMessageStream(userText).mapNotNull { message ->
            // LiteRT-LM's final end-of-turn chunk has empty content and non-null finishReason.
            val text = message.toString()
            text.takeIf { it.isNotEmpty() }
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
