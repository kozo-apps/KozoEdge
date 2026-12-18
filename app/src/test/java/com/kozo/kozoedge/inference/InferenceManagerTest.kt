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
    )

    private val modelB = ModelEntity(
        id = "model_b",
        displayName = "Model B",
        filePath = "/models/b.litertlm",
        sizeBytes = 1_500_000_000L,
        sourceUrl = null,
        status = ModelStatus.READY,
        maxContextTokens = 4096,
    )

    private class RecordingEngineFactory(
        private val failInitForModelId: String? = null,
    ) : LlmEngineFactory {
        val events = CopyOnWriteArrayList<String>()
        val liveEngines = AtomicInteger(0)
        val peakLiveEngines = AtomicInteger(0)
        val createdConversations = CopyOnWriteArrayList<LlmConversationSpec>()

        override fun create(spec: LlmEngineSpec): LlmEngineHandle {
            return object : LlmEngineHandle {
                override val spec: LlmEngineSpec = spec
                private var initialized = false
                private var closed = false

                override fun initialize() {
                    events.add("INIT:${spec.modelId}")
                    if (failInitForModelId == spec.modelId) {
                        throw IllegalStateException("Simulated init failure for ${spec.modelId}")
                    }
                    initialized = true
                    val now = liveEngines.incrementAndGet()
                    peakLiveEngines.accumulateAndGet(now, ::maxOf)
                }

                override fun createConversation(config: LlmConversationSpec): LlmConversationHandle {
                    events.add("CONV_CREATE:${spec.modelId}")
                    createdConversations.add(config)
                    return object : LlmConversationHandle {
                        private var convClosed = false
                        override fun sendMessageStream(userText: String): Flow<String> = flow {
                            events.add("STREAM:${spec.modelId}:$userText")
                            emit("Reply ")
                            emit("from ${spec.modelId}")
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

        // Merely creating the manager or reading state consumes zero LLM RAM.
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
        assertEquals("Reply from model_a", result.getOrNull())
        assertEquals(listOf("INIT:model_a", "CONV_CREATE:model_a", "STREAM:model_a:Hi"), factory.events)
        assertEquals(1, factory.peakLiveEngines.get())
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
        val prompt = PromptBuilder().build(
            chatSystemPrompt = "System prompt",
            referencedChats = emptyList(),
            historyMessages = emptyList(),
        )

        manager.sendMessage("chat_1", modelA, PreferredBackend.CPU, prompt, "First")
        manager.sendMessage("chat_1", modelB, PreferredBackend.CPU, prompt, "Second")

        val closeConvIdx = factory.events.indexOf("CONV_CLOSE:model_a")
        val closeEngineIdx = factory.events.indexOf("ENGINE_CLOSE:model_a")
        val initBIdx = factory.events.indexOf("INIT:model_b")

        assertTrue("Conversation A must close before Engine A", closeConvIdx in 0 until closeEngineIdx)
        assertTrue("Engine A must close strictly before Engine B initializes", closeEngineIdx < initBIdx)
        assertEquals("At most 1 engine may ever exist in RAM", 1, factory.peakLiveEngines.get())
        assertEquals(modelB.id, manager.state.value.loadedModelId)
    }

    @Test
    fun changingAttachedRefsOrInvalidating_rebuildsConversationWithoutReloadingEngine() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val factory = RecordingEngineFactory()
        val manager = InferenceManager(
            cacheDirPath = "/tmp/cache",
            engineFactory = factory,
            customDispatcher = dispatcher,
        )
        val builder = PromptBuilder()

        val prompt1 = builder.build("Base prompt", emptyList(), emptyList())
        manager.sendMessage("chat_1", modelA, PreferredBackend.CPU, prompt1, "Turn 1")

        // Simulate attaching/detaching a referenced chat mid-conversation
        manager.invalidateConversation("chat_1")

        val prompt2 = builder.build("Base prompt + new ref", emptyList(), emptyList())
        manager.sendMessage("chat_1", modelA, PreferredBackend.CPU, prompt2, "Turn 2")

        assertEquals(1, factory.events.count { it == "INIT:model_a" })
        assertEquals(2, factory.events.count { it == "CONV_CREATE:model_a" })
        assertEquals(1, factory.events.count { it == "CONV_CLOSE:model_a" })
        assertTrue(factory.createdConversations.last().systemInstruction.contains("new ref"))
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
        // Calling unload a second time must be a safe no-op (no double-close).
        manager.unloadEngine()

        assertEquals(EnginePhase.UNLOADED, manager.state.value.phase)
        assertEquals(0, factory.liveEngines.get())
        assertEquals(1, factory.events.count { it == "ENGINE_CLOSE:model_a" })
    }
}
