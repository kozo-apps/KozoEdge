package com.kozo.kozoedge.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.MessageEntity
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.domain.TokenBudget
import com.kozo.kozoedge.domain.WarmModelSwitchPrompt
import com.kozo.kozoedge.inference.EnginePhase
import com.kozo.kozoedge.ui.AttachedChatUi
import com.kozo.kozoedge.ui.KozoEdgeUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onOpenDrawer: () -> Unit,
    onNewChatClick: () -> Unit,
    onOpenModels: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onKeepWarmModel: () -> Unit,
    onSwitchToPreferredModel: () -> Unit,
    onSelectChatModel: (ModelEntity) -> Unit,
    onAttachChatRef: (targetChatId: String, mode: ChatRefMode) -> Unit,
    onUpdateChatRefMode: (targetChatId: String, mode: ChatRefMode) -> Unit,
    onDetachChatRef: (targetChatId: String) -> Unit,
    onGenerateSummary: (chatId: String) -> Unit,
    onSaveSummary: (chatId: String, summary: String) -> Unit,
    onToggleThinking: (Boolean) -> Unit,
    onWarmupModel: () -> Unit,
) {
    var showModelSwitcher by remember { mutableStateOf(false) }
    var showAttachChatDialog by remember { mutableStateOf(false) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var showSystemPromptDialog by remember { mutableStateOf(false) }

    val selectedChat = uiState.selectedChat
    val listState = rememberLazyListState()

    val isStreamingThisChat = uiState.engineState.isGenerating &&
        uiState.engineState.streamingChatId == selectedChat?.id
    val isLoadingEngine = uiState.engineState.phase == EnginePhase.LOADING

    LaunchedEffect(
        uiState.messages.size,
        uiState.engineState.streamingText.length,
        uiState.engineState.streamingThought.length,
        isLoadingEngine,
    ) {
        val totalItems = uiState.messages.size + if (isStreamingThisChat || isLoadingEngine) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    val activeDisplayModelName = when {
        uiState.keepWarmModelForSelectedChat && uiState.engineState.loadedModelName != null ->
            uiState.engineState.loadedModelName

        uiState.resolution.resolvedModel != null -> uiState.resolution.resolvedModel.displayName
        else -> "No model"
    }

    // Detect `@` trigger at the end of the composer input to surface quick attach-chat suggestions.
    val atMentionQuery = remember(uiState.composerDraft) {
        val match = Regex("(?:^|\\s)@([^\\s@]*)$").find(uiState.composerDraft)
        match?.groupValues?.getOrNull(1)
    }
    val attachableChats = remember(uiState.chats, selectedChat?.id, uiState.attachedRefs) {
        val attachedIds = uiState.attachedRefs.map { it.targetChat.id }.toSet()
        uiState.chats.filter { it.id != selectedChat?.id && it.id !in attachedIds }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onOpenDrawer) {
                    Icon(Icons.Default.Menu, contentDescription = "Open chat drawer")
                }
            },
            title = {
                Column {
                    Text(
                        text = selectedChat?.title ?: "KozoEdge",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val backendTag = uiState.engineState.activeBackend?.name?.let { " ($it)" }.orEmpty()
                        val engineBadge = when (uiState.engineState.phase) {
                            EnginePhase.LOADING -> "Loading model..."
                            EnginePhase.GENERATING -> "Generating$backendTag..."
                            EnginePhase.READY -> "Warm$backendTag"
                            EnginePhase.UNLOADING -> "Unloading..."
                            EnginePhase.ERROR -> "Engine error"
                            EnginePhase.UNLOADED -> "Lazy (0 MB RAM)"
                        }
                        Text(
                            text = "$activeDisplayModelName · $engineBadge",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            actions = {
                if (selectedChat != null) {
                    IconButton(onClick = { showModelSwitcher = true }) {
                        Icon(Icons.Default.Memory, contentDescription = "Switch model")
                    }
                    IconButton(onClick = { showSummaryDialog = true }) {
                        Icon(Icons.Default.Summarize, contentDescription = "Chat summary")
                    }
                    IconButton(onClick = { showSystemPromptDialog = true }) {
                        Icon(Icons.Default.Info, contentDescription = "System pre-instruction")
                    }
                }
            },
        )

        if (selectedChat == null) {
            EmptyChatLanding(
                hasReadyModel = uiState.models.any { it.status == ModelStatus.READY },
                onNewChatClick = onNewChatClick,
                onOpenModels = onOpenModels,
            )
            return@Column
        }

        // Compact speed / mode strip: Fast vs Think toggle, optional Warm-up, and last-turn telemetry
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !uiState.settings.enableThinking,
                    onClick = { onToggleThinking(!uiState.settings.enableThinking) },
                    label = {
                        Text(
                            text = if (uiState.settings.enableThinking) "Think: ON" else "Fast Mode",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )

                if (!uiState.engineState.isLoaded &&
                    uiState.engineState.phase != EnginePhase.LOADING &&
                    uiState.resolution.resolvedModel != null
                ) {
                    AssistChip(
                        onClick = onWarmupModel,
                        label = {
                            Text(
                                text = "Warm up",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }

                Spacer(Modifier.weight(1f))

                uiState.engineState.lastTurnStats?.let { stats ->
                    Text(
                        text = String.format(
                            "%.1fs · %.0f tok/s · %s",
                            stats.ttftMs / 1000.0,
                            stats.tokensPerSecond,
                            stats.backendLabel,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Missing-model fallback notice (keeps chat fully readable with old model name shown)
        uiState.resolution.missingNotice?.let { notice ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = buildString {
                            append("Model \"${notice.displayName}\" is missing.")
                            val fallback = uiState.resolution.resolvedModel
                            if (fallback != null) {
                                append(" Falling back to ${fallback.displayName}.")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenModels) {
                        Text(if (notice.sourceUrl != null) "Re-download" else "Models")
                    }
                }
            }
        }

        // Message list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (uiState.messages.isEmpty() && !isStreamingThisChat && !isLoadingEngine) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Isolated Offline Chat",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Chats stay private and isolated by default. Fast Mode disables slow hidden thinking tokens for snappy replies. Tap \"Warm up\" to preload now, or send directly to lazy-load.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            items(uiState.messages, key = { it.id }) { msg ->
                val authorModelName = msg.modelId?.let { id ->
                    uiState.modelsById[id]?.displayName ?: id
                }
                MessageBubble(
                    message = msg,
                    authorModelName = authorModelName,
                )
            }

            if (isLoadingEngine) {
                item(key = "loading_engine") {
                    StreamingBubble(
                        text = "Loading model weights into RAM (first load builds hardware cache; subsequent replies stay warm)...",
                        thought = "",
                        modelName = uiState.engineState.loadedModelName ?: activeDisplayModelName,
                        statusLabel = "loading",
                    )
                }
            } else if (isStreamingThisChat) {
                item(key = "streaming_reply") {
                    val statusLabel = when {
                        uiState.engineState.streamingText.isNotEmpty() -> "generating"
                        uiState.engineState.streamingThought.isNotEmpty() -> "thinking"
                        else -> "prefilling"
                    }
                    StreamingBubble(
                        text = uiState.engineState.streamingText,
                        thought = uiState.engineState.streamingThought,
                        modelName = uiState.engineState.loadedModelName ?: activeDisplayModelName,
                        statusLabel = statusLabel,
                    )
                }
            }
        }

        // Live Token Budget Indicator
        TokenBudgetBar(budget = uiState.tokenBudget)

        // Warm-Model Switch Banner directly above composer
        uiState.warmSwitchPrompt?.let { prompt ->
            WarmModelSwitchBanner(
                prompt = prompt,
                onSwitch = onSwitchToPreferredModel,
                onKeepWarm = onKeepWarmModel,
            )
        }

        // Inline `@` trigger suggestions
        if (atMentionQuery != null && attachableChats.isNotEmpty()) {
            val filtered = attachableChats.filter {
                atMentionQuery.isBlank() || it.title.contains(atMentionQuery, ignoreCase = true)
            }.take(4)
            if (filtered.isNotEmpty()) {
                Surface(
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            text = "Attach chat reference (@)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            filtered.forEach { target ->
                                AssistChip(
                                    onClick = {
                                        onAttachChatRef(target.id, ChatRefMode.SUMMARY)
                                        val cleaned = uiState.composerDraft
                                            .replace(Regex("(?:^|\\s)@[^\\s@]*$"), "")
                                            .trimEnd()
                                        onDraftChange(cleaned)
                                    },
                                    label = { Text(target.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Attached Chat Reference Chips Bar (switching mode or detaching rebuilds Conversation immediately)
        if (uiState.attachedRefs.isNotEmpty()) {
            AttachedRefsChipBar(
                attachedRefs = uiState.attachedRefs,
                onChangeMode = onUpdateChatRefMode,
                onDetach = onDetachChatRef,
            )
        }

        // Composer row
        Surface(tonalElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = { showAttachChatDialog = true },
                    enabled = attachableChats.isNotEmpty(),
                ) {
                    Icon(
                        imageVector = Icons.Default.AlternateEmail,
                        contentDescription = "Attach referenced chat",
                    )
                }

                OutlinedTextField(
                    value = uiState.composerDraft,
                    onValueChange = onDraftChange,
                    placeholder = { Text("Message locally (type @ to attach chat)...") },
                    maxLines = 5,
                    modifier = Modifier.weight(1f),
                )

                if (uiState.engineState.isGenerating) {
                    FilledIconButton(onClick = onStop) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop generating")
                    }
                } else {
                    FilledIconButton(
                        onClick = onSend,
                        enabled = uiState.composerDraft.isNotBlank() &&
                            uiState.engineState.phase != EnginePhase.LOADING,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send message")
                    }
                }
            }
        }
    }

    if (selectedChat != null) {
        if (showModelSwitcher) {
            QuickModelSwitcherDialog(
                models = uiState.models.filter { it.status == ModelStatus.READY },
                currentModelId = selectedChat.modelId ?: uiState.resolution.resolvedModel?.id,
                loadedModelId = uiState.engineState.loadedModelId,
                onDismiss = { showModelSwitcher = false },
                onSelect = { model ->
                    onSelectChatModel(model)
                    showModelSwitcher = false
                },
                onManageModels = {
                    showModelSwitcher = false
                    onOpenModels()
                },
            )
        }

        if (showAttachChatDialog) {
            AttachChatPickerDialog(
                availableChats = attachableChats,
                onDismiss = { showAttachChatDialog = false },
                onAttach = { targetId, mode ->
                    onAttachChatRef(targetId, mode)
                    showAttachChatDialog = false
                },
            )
        }

        if (showSummaryDialog) {
            ChatSummaryDialog(
                chat = selectedChat,
                onDismiss = { showSummaryDialog = false },
                onGenerateLocal = { onGenerateSummary(selectedChat.id) },
                onSave = { newSummary ->
                    onSaveSummary(selectedChat.id, newSummary)
                    showSummaryDialog = false
                },
            )
        }

        if (showSystemPromptDialog) {
            AlertDialog(
                onDismissRequest = { showSystemPromptDialog = false },
                title = { Text("Chat Pre-Instruction Snapshot") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Snapshotted at chat creation. Editing presets later will not modify this chat.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = selectedChat.systemPrompt,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSystemPromptDialog = false }) {
                        Text("Close")
                    }
                },
            )
        }
    }
}

@Composable
private fun EmptyChatLanding(
    hasReadyModel: Boolean,
    onNewChatClick: () -> Unit,
    onOpenModels: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Private Offline AI Chat",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (hasReadyModel) {
                    "Create a new chat with a preset or custom pre-instruction. Models load lazily on Send."
                } else {
                    "Import or download a .litertlm model first, or start a chat right away and attach a model later."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onNewChatClick) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("New Chat")
                }
                if (!hasReadyModel) {
                    OutlinedButton(onClick = onOpenModels) {
                        Icon(Icons.Default.Memory, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Model")
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: MessageEntity,
    authorModelName: String?,
) {
    val isUser = message.role == MessageRole.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isUser && authorModelName != null) {
                    Text(
                        text = authorModelName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun StreamingBubble(
    text: String,
    thought: String,
    modelName: String,
    statusLabel: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "$modelName · $statusLabel...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                if (thought.isNotEmpty()) {
                    Text(
                        text = "Thinking: ${thought.takeLast(240)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = text.ifEmpty { if (thought.isNotEmpty()) "" else "..." },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun WarmModelSwitchBanner(
    prompt: WarmModelSwitchPrompt,
    onSwitch: () -> Unit,
    onKeepWarm: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "This chat last used ${prompt.preferredModel.displayName}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onSwitch) {
                Text("Switch")
            }
            TextButton(onClick = onKeepWarm) {
                Text(
                    text = "Keep ${prompt.warmLoadedModel.displayName}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TokenBudgetBar(budget: TokenBudget) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Context: ${budget.totalAllocatedTokens} / ${budget.maxContextTokens} tok " +
                        "(sys ${budget.systemPromptTokens} · ref ${budget.referencedContextTokens} · " +
                        "hist ${budget.historyTokens} · res ${budget.outputReserveTokens})",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (budget.wasTrimmed || budget.isOverBudget) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            LinearProgressIndicator(
                progress = { budget.usageFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = if (budget.wasTrimmed || budget.isOverBudget) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            if (budget.wasTrimmed) {
                Text(
                    text = "Trimming ${budget.trimmedTurnCount} oldest turn(s) to stay within context window.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttachedRefsChipBar(
    attachedRefs: List<AttachedChatUi>,
    onChangeMode: (targetChatId: String, mode: ChatRefMode) -> Unit,
    onDetach: (targetChatId: String) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            attachedRefs.forEach { item ->
                var menuExpanded by remember(item.targetChat.id) { mutableStateOf(false) }
                Box {
                    InputChip(
                        selected = true,
                        onClick = { menuExpanded = true },
                        label = {
                            Text(
                                text = "@${item.targetChat.title} · ${item.ref.mode.name}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { onDetach(item.targetChat.id) },
                                modifier = Modifier.size(18.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Detach reference",
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        },
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        ChatRefMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (mode) {
                                            ChatRefMode.SUMMARY -> "SUMMARY (default, low token)"
                                            ChatRefMode.RECENT -> "RECENT (last turns)"
                                            ChatRefMode.SEARCH -> "SEARCH (FTS5 scoped)"
                                        },
                                    )
                                },
                                onClick = {
                                    onChangeMode(item.targetChat.id, mode)
                                    menuExpanded = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickModelSwitcherDialog(
    models: List<ModelEntity>,
    currentModelId: String?,
    loadedModelId: String?,
    onDismiss: () -> Unit,
    onSelect: (ModelEntity) -> Unit,
    onManageModels: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Switch Chat Model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Switching models mid-chat cleanly closes the previous engine and replays Room history + active references.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (models.isEmpty()) {
                    Text(
                        text = "No READY .litertlm models found on device.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    models.forEach { model ->
                        val isSelected = model.id == currentModelId
                        val isLoaded = model.id == loadedModelId
                        Card(
                            onClick = { onSelect(model) },
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = buildString {
                                        append(model.displayName)
                                        if (isLoaded) append(" · Loaded in RAM")
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${model.sizeBytes / (1024 * 1024)} MB · ${model.maxContextTokens} max tokens",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onManageModels) {
                Text("Manage Models")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun AttachChatPickerDialog(
    availableChats: List<ChatEntity>,
    onDismiss: () -> Unit,
    onAttach: (targetChatId: String, mode: ChatRefMode) -> Unit,
) {
    var selectedMode by remember { mutableStateOf(ChatRefMode.SUMMARY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attach Referenced Chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Referenced content is injected strictly as read-only background data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChatRefMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = { selectedMode = mode },
                            label = { Text(mode.name) },
                        )
                    }
                }
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier.height(220.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(availableChats, key = { it.id }) { chat ->
                        Card(
                            onClick = { onAttach(chat.id, selectedMode) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = chat.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (!chat.summary.isNullOrBlank()) {
                                    Text(
                                        text = chat.summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun ChatSummaryDialog(
    chat: ChatEntity,
    onDismiss: () -> Unit,
    onGenerateLocal: () -> Unit,
    onSave: (String) -> Unit,
) {
    var summaryText by remember(chat.id, chat.summary) { mutableStateOf(chat.summary.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat Summary") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Used when another chat attaches this conversation in SUMMARY mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = summaryText,
                    onValueChange = { summaryText = it },
                    label = { Text("Editable summary") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = onGenerateLocal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Summarize, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Summarize Locally")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(summaryText) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
