package com.kozo.kozoedge.inference

import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.PromptBuilder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceManagerTest {

    private val modelA = ModelEntity(
        id = "model_a",
        displayName = "Model A",
        filePath = "/models/a.litertlm",
        sizeBytes = 500_000_000L,
        sourceUrl = null,
        status = ModelStatus.READY,
        maxContextTokens = 4096,
        supportsThinking = true,
    )

    private val modelB = ModelEntity(
        id = "model_b",
        displayName = "Model B",
        filePath = "/models/b.litertlm",
        sizeBytes = 1_500_000_000L,
        sourceUrl = null,
        status = ModelStatus.READY,
        maxContextTokens = 4096,
        supportsVision = true,
    )

    private class RecordingEngineFactory(
        private val failInitForModelId: String? = null,
        private val failInitForBackend: PreferredBackend? = null,
        private val onChunkTick: () -> Unit = {},
    ) : LlmEngineFactory {
        val events = CopyOnWriteArrayList<String>()
        val liveEngines = AtomicInteger(0)
        val peakLiveEngines = AtomicInteger(0)
        val createdEngineSpecs = CopyOnWriteArrayList<LlmEngineSpec>()
        val createdConversations = CopyOnWriteArrayList<LlmConversationSpec>()
        val recordedExtraContexts = CopyOnWriteArrayList<Map<String, Any>>()

        override fun create(spec: LlmEngineSpec): LlmEngineHandle {
            createdEngineSpecs.add(spec)
            return object : LlmEngineHandle {
                override val spec: LlmEngineSpec = spec
                private var initialized = false
                private var closed = false

                override fun initialize() {
                    events.add("INIT:${spec.modelId}:${spec.backend.name}")
                    if (failInitForModelId == spec.modelId || failInitForBackend == spec.backend) {
                        throw IllegalStateException("Simulated init failure for ${spec.modelId} on ${spec.backend}")
                    }
                    initialized = true
                    val now = liveEngines.incrementAndGet()
                    peakLiveEngines.accumulateAndGet(now, ::maxOf)
                }

                override fun createConversation(config: LlmConversationSpec): LlmConversationHandle {
                    events.add("CONV_CREATE:${spec.modelId}:think=${config.enableThinking}")
                    createdConversations.add(config)
                    return object : LlmConversationHandle {
                        private var convClosed = false
                        override fun sendMessageStream(
                            userText: String,
                            imagePaths: List<String>,
                            extraContext: Map<String, Any>,
                            thinkingTokenBudget: Int,
                        ): Flow<LlmStreamChunk> = flow {
                            events.add("STREAM:${spec.modelId}:$userText")
                            recordedExtraContexts.add(extraContext)
                            val thinkingOn = (extraContext["enable_thinking"] as? Boolean) ?: false
                            if (thinkingOn) {
                                onChunkTick()
                                emit(LlmStreamChunk(thought = "step-by-step reasoning"))
                            }
                            onChunkTick()
                            emit(LlmStreamChunk(text = "Reply "))
                            onChunkTick()
                            emit(LlmStreamChunk(text = "from ${spec.modelId}"))
                        }

                        override fun cancelProcess() {
                            events.add("CANCEL:${spec.modelId}")
                        }

                        override fun close() {
                            if (convClosed) throw IllegalStateException("Conversation closed twice!")
                            convClosed = true
                            events.add("CONV_CLOSE:${spec.modelId}")
                        }
                    }
                }

                override fun close() {
                    if (!initialized) throw IllegalStateException("Close called on uninitialized engine!")
                    if (closed) throw IllegalStateException("Engine closed twice!")
                    closed = true
                    liveEngines.decrementAndGet()
                    events.add("ENGINE_CLOSE:${spec.modelId}")
                }
            }
        }
    }

    @Test
    fun lazyLoading_doesNotInitializeUntilSendIsCalled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory()
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )

        assertEquals(EnginePhase.UNLOADED, manager.state.value.phase)
        assertTrue(factory.events.isEmpty())

        val prompt = PromptBuilder().build(
            chatSystemPrompt = "Helpful offline assistant.",
            referencedChats = emptyList(),
            historyMessages = emptyList(),
            pendingUserMessage = "Hi",
        )
        val result = manager.sendMessage(
            chatId = "chat_1",
            model = modelA,
            backend = PreferredBackend.CPU,
            builtPrompt = prompt,
            userText = "Hi",
        )

        assertTrue(result.isSuccess)
        assertEquals("Reply from model_a", result.getOrNull()?.text)
        assertEquals(
            listOf("INIT:model_a:CPU", "CONV_CREATE:model_a:think=false", "STREAM:model_a:Hi"),
            factory.events,
        )
        assertEquals(1, factory.peakLiveEngines.get())
        assertEquals(mapOf("enable_thinking" to false), factory.recordedExtraContexts.last())
        assertNotNull(manager.state.value.lastTurnStats)
    }

    @Test
    fun ttftAndTokensPerSec_plusThinkingExtraContextAndThoughtChannel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var nowMs = 0L
        val factory = RecordingEngineFactory(onChunkTick = { nowMs += 100L })
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
            nanoClock = { nowMs * 1_000_000L },
        )
        val prompt = PromptBuilder().build("System", emptyList(), emptyList())

        val result = manager.sendMessage(
            chatId = "chat_think",
            model = modelA,
            backend = PreferredBackend.CPU,
            builtPrompt = prompt,
            userText = "Solve it",
            enableThinking = true,
            samplerConfig = LlmSamplerConfig(temperature = 0.4, topK = 20, topP = 0.8),
        )

        val turn = result.getOrThrow()
        assertEquals(mapOf("enable_thinking" to true), factory.recordedExtraContexts.single())
        assertEquals("step-by-step reasoning", turn.thoughtContent)
        assertEquals("Reply from model_a", turn.text)
        assertEquals(100L, turn.ttftMs)
        assertEquals(200L, turn.totalMs - turn.ttftMs)
        assertTrue("Expected positive tok/s throughput", turn.tokensPerSec > 0.0)
        assertEquals(0.4, factory.createdConversations.single().samplerConfig.temperature, 0.001)
        assertEquals(20, factory.createdConversations.single().samplerConfig.topK)
        assertEquals(0.8, factory.createdConversations.single().samplerConfig.topP, 0.001)
    }

    @Test
    fun switchingModels_closesOldConversationAndEngineStrictlyBeforeNextInitialize() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory()
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )
        val prompt = PromptBuilder().build("System prompt", emptyList(), emptyList())

        manager.sendMessage("chat_1", modelA, PreferredBackend.CPU, prompt, "First")
        manager.sendMessage("chat_1", modelB, PreferredBackend.CPU, prompt, "Second")

        val closeConvIdx = factory.events.indexOf("CONV_CLOSE:model_a")
        val closeEngineIdx = factory.events.indexOf("ENGINE_CLOSE:model_a")
        val initBIdx = factory.events.indexOf("INIT:model_b:CPU")

        assertTrue("Conversation A must close before Engine A", closeConvIdx in 0 until closeEngineIdx)
        assertTrue("Engine A must close strictly before Engine B initializes", closeEngineIdx < initBIdx)
        assertEquals("At most 1 engine may ever exist in RAM", 1, factory.peakLiveEngines.get())
        assertEquals(modelB.id, manager.state.value.loadedModelId)
        assertTrue("Vision model spec should enable supportsVision", factory.createdEngineSpecs.last().supportsVision)
    }

    @Test
    fun changingSamplerOrThinking_rebuildsConversationWithoutReloadingEngine() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory()
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )
        val builder = PromptBuilder()

        val prompt = builder.build("Base prompt", emptyList(), emptyList())
        manager.sendMessage(
            chatId = "chat_1",
            model = modelA,
            backend = PreferredBackend.CPU,
            builtPrompt = prompt,
            userText = "Turn 1",
            enableThinking = false,
            samplerConfig = LlmSamplerConfig(temperature = 0.7),
        )
        manager.sendMessage(
            chatId = "chat_1",
            model = modelA,
            backend = PreferredBackend.CPU,
            builtPrompt = prompt,
            userText = "Turn 2",
            enableThinking = true,
            samplerConfig = LlmSamplerConfig(temperature = 0.2),
        )

        assertEquals(1, factory.events.count { it.startsWith("INIT:model_a") })
        assertEquals(2, factory.events.count { it.startsWith("CONV_CREATE:model_a") })
        assertEquals(1, factory.events.count { it == "CONV_CLOSE:model_a" })
        assertFalse(factory.createdConversations.first().enableThinking)
        assertTrue(factory.createdConversations.last().enableThinking)
        assertEquals(mapOf("enable_thinking" to false), factory.recordedExtraContexts[0])
        assertEquals(mapOf("enable_thinking" to true), factory.recordedExtraContexts[1])
    }

    @Test
    fun autoBackend_fallsBackFromGpuToCpuWhenGpuInitFails() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory(failInitForBackend = PreferredBackend.GPU)
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )
        val prompt = PromptBuilder().build("Prompt", emptyList(), emptyList())

        val result = manager.sendMessage("chat_1", modelA, PreferredBackend.AUTO, prompt, "Hi")
        assertTrue(result.isSuccess)
        assertEquals(PreferredBackend.CPU, manager.state.value.activeBackend)
        assertFalse(factory.events.contains("ENGINE_CLOSE:model_a"))
        assertEquals(
            listOf(
                "INIT:model_a:GPU",
                "INIT:model_a:CPU",
                "CONV_CREATE:model_a:think=false",
                "STREAM:model_a:Hi",
            ),
            factory.events,
        )
    }

    @Test
    fun npuBackend_forwardsNativeLibraryDirToEngineSpec() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory()
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            nativeLibraryDir = "/data/app/lib/arm64",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )
        val prompt = PromptBuilder().build("Prompt", emptyList(), emptyList())

        val res = manager.sendMessage("chat_npu", modelA, PreferredBackend.NPU, prompt, "Ping")
        assertTrue(res.isSuccess)
        assertEquals(PreferredBackend.NPU, factory.createdEngineSpecs.single().backend)
        assertEquals("/data/app/lib/arm64", factory.createdEngineSpecs.single().nativeLibraryDir)
        assertEquals("NPU", res.getOrThrow().backendLabel)
    }

    @Test
    fun failedInitialize_doesNotInvokeCloseAndLeavesStateClean() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory(failInitForModelId = modelA.id)
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )

        val switchResult = manager.switchModel(modelA, PreferredBackend.CPU)
        assertTrue(switchResult.isFailure)
        assertFalse(factory.events.contains("ENGINE_CLOSE:model_a"))
        assertEquals(EnginePhase.ERROR, manager.state.value.phase)
        assertNull(manager.state.value.loadedModelId)
    }

    @Test
    fun unloadEngine_releasesActiveConversationAndEngineCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory()
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )
        val prompt = PromptBuilder().build("Prompt", emptyList(), emptyList())

        manager.sendMessage("chat_1", modelA, PreferredBackend.CPU, prompt, "Hello")
        manager.unloadEngine()
        manager.unloadEngine()

        assertEquals(EnginePhase.UNLOADED, manager.state.value.phase)
        assertEquals(0, factory.liveEngines.get())
        assertEquals(1, factory.events.count { it == "ENGINE_CLOSE:model_a" })
    }
}
