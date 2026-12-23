package com.kozo.kozoedge.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.ChatRefMode
import com.kozo.kozoedge.data.db.MessageEntity
import com.kozo.kozoedge.data.db.MessageRole
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.domain.HardwareRamAdvisor
import com.kozo.kozoedge.domain.WarmModelSwitchPrompt
import com.kozo.kozoedge.download.CopiedAttachment
import com.kozo.kozoedge.inference.EnginePhase
import com.kozo.kozoedge.ui.AttachedChatUi
import com.kozo.kozoedge.ui.KozoEdgeUiState
import com.kozo.kozoedge.ui.components.CapabilityBadge
import com.kozo.kozoedge.ui.components.FloatingPillSurface
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onOpenDrawer: () -> Unit,
    onNewChatClick: () -> Unit,
    onOpenModels: () -> Unit,
    onDraftChange: (String) -> Unit,
    onAttachFile: (Uri) -> Unit,
    onClearAttachment: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onKeepWarmModel: () -> Unit,
    onSwitchToPreferredModel: () -> Unit,
    onSelectChatModel: (ModelEntity) -> Unit,
    onUnloadModel: () -> Unit,
    onAttachChatRef: (targetChatId: String, mode: ChatRefMode) -> Unit,
    onUpdateChatRefMode: (targetChatId: String, mode: ChatRefMode) -> Unit,
    onDetachChatRef: (targetChatId: String) -> Unit,
    onGenerateSummary: (chatId: String) -> Unit,
    onSaveSummary: (chatId: String, summary: String) -> Unit,
    onToggleThinking: (Boolean) -> Unit,
    onNotify: (String) -> Unit,
) {
    val context = LocalContext.current
    var showModelPopover by remember { mutableStateOf(false) }
    var showPlusSheet by remember { mutableStateOf(false) }
    var showAttachChatDialog by remember { mutableStateOf(false) }
    var showSummaryDialog by remember { mutableStateOf(false) }
    var showSystemPromptDialog by remember { mutableStateOf(false) }

    val selectedChat = uiState.selectedChat
    val listState = rememberLazyListState()
    val latestDraft by rememberUpdatedState(uiState.composerDraft)

    var partialSpeechText by remember { mutableStateOf("") }
    val voiceController = remember(context) {
        VoiceInputController(
            context = context,
            onPartialText = { partial -> partialSpeechText = partial },
            onFinalText = { spoken ->
                partialSpeechText = ""
                val prefix = latestDraft.trimEnd()
                val combined = if (prefix.isEmpty()) spoken else "$prefix $spoken"
                onDraftChange(combined)
            },
            onError = { err ->
                partialSpeechText = ""
                onNotify(err)
            },
        )
    }
    DisposableEffect(voiceController) {
        onDispose { voiceController.destroy() }
    }
    val isListening by voiceController.isListening.collectAsState()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            voiceController.startListening()
        } else {
            onNotify("Microphone permission denied. Voice input needs RECORD_AUDIO.")
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) onAttachFile(uri)
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onAttachFile(uri)
    }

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
        else -> "Select model"
    }

    val atMentionQuery = remember(uiState.composerDraft) {
        val match = Regex("(?:^|\\s)@([^\\s@]*)$").find(uiState.composerDraft)
        match?.groupValues?.getOrNull(1)
    }
    val attachableChats = remember(uiState.allChats, selectedChat?.id, uiState.attachedRefs) {
        val attachedIds = uiState.attachedRefs.map { it.targetChat.id }.toSet()
        uiState.allChats.filter { it.id != selectedChat?.id && it.id !in attachedIds }
    }
    val readyModels = remember(uiState.models) {
        uiState.models.filter { it.status == ModelStatus.READY }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding(),
    ) {
        // Message canvas behind detached floating chrome
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 84.dp,
                bottom = 148.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Subtle missing-model fallback pill if applicable
            uiState.resolution.missingNotice?.let { notice ->
                item(key = "missing_notice") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = buildString {
                                    append("${notice.displayName} missing.")
                                    uiState.resolution.resolvedModel?.let {
                                        append(" Using ${it.displayName}.")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenModels) {
                                Text("Models")
                            }
                        }
                    }
                }
            }

            if (uiState.messages.isEmpty() && !isStreamingThisChat && !isLoadingEngine) {
                item(key = "empty_landing") {
                    EmptyChatCenterpiece(
                        mode = uiState.activeChatMode,
                        hasReadyModel = readyModels.isNotEmpty(),
                        onNewChatClick = onNewChatClick,
                        onOpenModels = onOpenModels,
                    )
                }
            } else {
                itemsIndexed(uiState.messages, key = { _, msg -> msg.id }) { index, msg ->
                    val prevAssistantModelId = uiState.messages
                        .subList(0, index)
                        .lastOrNull { it.role == MessageRole.ASSISTANT }
                        ?.modelId
                    val showModelChangedLabel = msg.role == MessageRole.ASSISTANT &&
                        msg.modelId != null &&
                        prevAssistantModelId != null &&
                        msg.modelId != prevAssistantModelId
                    val authorModelName = msg.modelId?.let { id ->
                        uiState.modelsById[id]?.displayName ?: id
                    }
                    MessageBubbleRow(
                        message = msg,
                        authorModelName = authorModelName,
                        showModelName = showModelChangedLabel,
                    )
                }
            }

            if (isLoadingEngine) {
                item(key = "loading_engine") {
                    StreamingAssistantRow(
                        text = "Loading ${uiState.engineState.loadedModelName ?: activeDisplayModelName} into RAM...",
                        thought = "",
                        metaLabel = "Initializing engine",
                    )
                }
            } else if (isStreamingThisChat) {
                item(key = "streaming_reply") {
                    val liveMeta = buildString {
                        val ttft = uiState.engineState.streamingTtftMs
                        val tps = uiState.engineState.streamingTokensPerSec
                        if (ttft != null) {
                            append(String.format(Locale.US, "%.1fs", ttft / 1000.0))
                        } else {
                            append("Prefilling...")
                        }
                        if (tps != null && tps > 0.0) {
                            append(String.format(Locale.US, " · %.1f tok/s", tps))
                        }
                    }
                    StreamingAssistantRow(
                        text = uiState.engineState.streamingText,
                        thought = uiState.engineState.streamingThought,
                        metaLabel = liveMeta,
                    )
                }
            }
        }

        // Top floating chrome (detached circular Menu button + centered/right Model selector pill)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FloatingPillSurface(
                shape = CircleShape,
                modifier = Modifier.size(48.dp),
            ) {
                IconButton(onClick = onOpenDrawer) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = "Open menu",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            FloatingPillSurface(
                shape = CircleShape,
                modifier = Modifier
                    .height(48.dp)
                    .widthIn(max = 250.dp)
                    .clickable { showModelPopover = !showModelPopover },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                color = when {
                                    uiState.engineState.isLoaded -> MaterialTheme.colorScheme.tertiary
                                    uiState.resolution.resolvedModel != null -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outline
                                },
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = activeDisplayModelName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Select model",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Spacer(Modifier.weight(0.3f))
        }

        // Floating Model Selector Popover anchored right below the model pill (top-left Menu stays visible!)
        if (showModelPopover) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showModelPopover = false },
            )
            ModelSelectorPopover(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 66.dp, end = 16.dp),
                models = readyModels,
                currentModelId = selectedChat?.modelId ?: uiState.resolution.resolvedModel?.id,
                loadedModelId = uiState.engineState.loadedModelId,
                onSelect = { model ->
                    onSelectChatModel(model)
                    showModelPopover = false
                },
                onUnload = {
                    onUnloadModel()
                    showModelPopover = false
                },
                onFindMore = {
                    showModelPopover = false
                    onOpenModels()
                },
            )
        }

        // Bottom floating chrome stack
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Subtle trimming warning pill only when context turns are trimmed
            if (uiState.tokenBudget.wasTrimmed || uiState.tokenBudget.isOverBudget) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.95f),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        text = "Trimmed ${uiState.tokenBudget.trimmedTurnCount} oldest turn(s) to fit context",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }

            // Warm-model switch banner directly above composer
            uiState.warmSwitchPrompt?.let { prompt ->
                WarmModelSwitchPill(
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
                    FloatingPillSurface(
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(
                                text = "Attach chat (@)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                filtered.forEach { target ->
                                    AssistChip(
                                        onClick = {
                                            onAttachChatRef(target.id, ChatRefMode.SUMMARY)
                                            val cleaned = uiState.composerDraft
                                                .replace(Regex("(?:^|\\s)@[^\\s@]*$"), "")
                                                .trimEnd()
                                            onDraftChange(cleaned)
                                        },
                                        label = {
                                            Text(
                                                target.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Attached chat reference chips and pending attachment chip
            if (uiState.attachedRefs.isNotEmpty() || uiState.pendingAttachment != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    uiState.pendingAttachment?.let { att ->
                        PendingAttachmentChip(
                            attachment = att,
                            onClear = onClearAttachment,
                        )
                    }
                    uiState.attachedRefs.forEach { item ->
                        AttachedRefPillChip(
                            item = item,
                            onChangeMode = onUpdateChatRefMode,
                            onDetach = onDetachChatRef,
                        )
                    }
                }
            }

            // Detached wide floating pill composer + external circular Send/Stop button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FloatingPillSurface(
                    shape = RoundedCornerShape(28.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { showPlusSheet = true },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Attach file or chat",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 36.dp, max = 120.dp)
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (uiState.composerDraft.isEmpty()) {
                                Text(
                                    text = when {
                                        isListening && partialSpeechText.isNotBlank() -> partialSpeechText
                                        isListening -> "Listening..."
                                        else -> "Ask offline..."
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isListening) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = uiState.composerDraft,
                                onValueChange = onDraftChange,
                                maxLines = 5,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        // Brain icon toggle for Thinking On/Off
                        IconButton(
                            onClick = { onToggleThinking(!uiState.settings.enableThinking) },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (uiState.settings.enableThinking) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    },
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Psychology,
                                contentDescription = if (uiState.settings.enableThinking) {
                                    "Thinking mode on"
                                } else {
                                    "Thinking mode off"
                                },
                                tint = if (uiState.settings.enableThinking) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        // Mic icon for SpeechRecognizer voice-to-text input
                        IconButton(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    voiceController.startListening()
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isListening) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        Color.Transparent
                                    },
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Voice input",
                                tint = if (isListening) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }

                // Detached circular Send / Stop button outside the pill
                val canSend = (uiState.composerDraft.isNotBlank() || uiState.pendingAttachment != null) &&
                    uiState.engineState.phase != EnginePhase.LOADING
                FloatingPillSurface(
                    shape = CircleShape,
                    containerColor = if (uiState.engineState.isGenerating) {
                        MaterialTheme.colorScheme.errorContainer
                    } else if (canSend) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    border = null,
                    modifier = Modifier.size(52.dp),
                ) {
                    IconButton(
                        onClick = {
                            if (uiState.engineState.isGenerating) {
                                onStop()
                            } else if (canSend) {
                                onSend()
                            }
                        },
                        enabled = uiState.engineState.isGenerating || canSend,
                    ) {
                        Icon(
                            imageVector = if (uiState.engineState.isGenerating) {
                                Icons.Rounded.Stop
                            } else {
                                Icons.AutoMirrored.Rounded.Send
                            },
                            contentDescription = if (uiState.engineState.isGenerating) "Stop" else "Send",
                            tint = if (uiState.engineState.isGenerating) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else if (canSend) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            },
                        )
                    }
                }
            }
        }
    }

    // Compact "+" attachment sheet
    if (showPlusSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlusSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Attach or inspect",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                SheetActionRow(
                    icon = Icons.Rounded.Image,
                    title = "Attach Image",
                    subtitle = "Supported on Vision models (Gemma 4, LFM3-VL)",
                    onClick = {
                        showPlusSheet = false
                        imagePicker.launch("image/*")
                    },
                )
                SheetActionRow(
                    icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
                    title = "Attach Text / Code File",
                    subtitle = "Reads up to 16 KB locally into prompt",
                    onClick = {
                        showPlusSheet = false
                        filePicker.launch(arrayOf("text/*", "application/json", "*/*"))
                    },
                )
                SheetActionRow(
                    icon = Icons.Rounded.AlternateEmail,
                    title = "Reference Another Chat (@)",
                    subtitle = if (attachableChats.isEmpty()) {
                        "No other chats yet"
                    } else {
                        "Opt-in read-only context (Summary / Recent / Search)"
                    },
                    enabled = attachableChats.isNotEmpty(),
                    onClick = {
                        showPlusSheet = false
                        showAttachChatDialog = true
                    },
                )
                if (selectedChat != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SheetActionRow(
                        icon = Icons.Rounded.Summarize,
                        title = "Chat Summary",
                        subtitle = "Edit or generate local summary for @ references",
                        onClick = {
                            showPlusSheet = false
                            showSummaryDialog = true
                        },
                    )
                    SheetActionRow(
                        icon = Icons.Rounded.Info,
                        title = "System Prompt Snapshot",
                        subtitle = "View immutable pre-instruction copied at chat creation",
                        onClick = {
                            showPlusSheet = false
                            showSystemPromptDialog = true
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (selectedChat != null) {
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
                shape = RoundedCornerShape(24.dp),
                title = { Text("Pre-Instruction Snapshot") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Snapshotted at creation. Preset edits never alter this chat.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = selectedChat.systemPrompt,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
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
private fun ModelSelectorPopover(
    modifier: Modifier = Modifier,
    models: List<ModelEntity>,
    currentModelId: String?,
    loadedModelId: String?,
    onSelect: (ModelEntity) -> Unit,
    onUnload: () -> Unit,
    onFindMore: () -> Unit,
) {
    FloatingPillSurface(
        modifier = modifier.width(276.dp),
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 10.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            if (models.isEmpty()) {
                Text(
                    text = "No .litertlm models installed yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            } else {
                models.forEachIndexed { idx, model ->
                    val isSelected = model.id == currentModelId
                    val isWarm = model.id == loadedModelId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(model) }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = HardwareRamAdvisor.formatBytes(model.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (isWarm) {
                                    CapabilityBadge(
                                        text = "Loaded",
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                                if (model.supportsVision) {
                                    CapabilityBadge(text = "Vision")
                                }
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (idx < models.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                    }
                }
            }

            if (loadedModelId != null) {
                TextButton(
                    onClick = onUnload,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(horizontal = 8.dp),
                ) {
                    Text("Unload RAM")
                }
            }

            Spacer(Modifier.height(4.dp))

            // Bottom pill button inside popover labeled "Find more"
            Surface(
                onClick = onFindMore,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .height(42.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Find more",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyChatCenterpiece(
    mode: ChatMode,
    hasReadyModel: Boolean,
    onNewChatClick: () -> Unit,
    onOpenModels: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 120.dp, start = 12.dp, end = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = if (mode == ChatMode.K_AI) "K.AI Roleplay" else "KozoEdge",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = if (hasReadyModel) {
                if (mode == ChatMode.K_AI) {
                    "Isolated offline roleplay threads. Models load lazily when you send."
                } else {
                    "Private offline AI running locally on your device."
                }
            } else {
                "Download or import a .litertlm model to begin chatting offline."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!hasReadyModel) {
                Button(onClick = onOpenModels, shape = CircleShape) {
                    Text("Find models")
                }
            } else {
                OutlinedButton(onClick = onNewChatClick, shape = CircleShape) {
                    Text(if (mode == ChatMode.K_AI) "New roleplay" else "New chat")
                }
            }
        }
    }
}

@Composable
private fun MessageBubbleRow(
    message: MessageEntity,
    authorModelName: String?,
    showModelName: Boolean,
) {
    val isUser = message.role == MessageRole.USER
    var thoughtExpanded by remember(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        // Compact metadata label directly ABOVE the AI bubble
        if (!isUser) {
            val metaParts = buildList {
                message.ttftMs?.let { add(String.format(Locale.US, "%.1fs", it / 1000.0)) }
                message.tokensPerSec?.takeIf { it > 0.0 }?.let {
                    add(String.format(Locale.US, "%.1f tok/s", it))
                }
                if (showModelName && !authorModelName.isNullOrBlank()) {
                    add(authorModelName)
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(
                topStart = 22.dp,
                topEnd = 22.dp,
                bottomStart = if (isUser) 22.dp else 8.dp,
                bottomEnd = if (isUser) 8.dp else 22.dp,
            ),
            color = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier.widthIn(max = 316.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isUser && !message.attachmentPath.isNullOrBlank()) {
                    MessageAttachmentPreview(path = message.attachmentPath)
                }

                if (!isUser && !message.thoughtContent.isNullOrBlank()) {
                    ThoughtAccordion(
                        thought = message.thoughtContent,
                        expanded = thoughtExpanded,
                        onToggle = { thoughtExpanded = !thoughtExpanded },
                    )
                }

                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
    }
}

@Composable
private fun StreamingAssistantRow(
    text: String,
    thought: String,
    metaLabel: String,
) {
    var thoughtExpanded by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = metaLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 8.dp, bottomEnd = 22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 316.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (thought.isNotEmpty()) {
                    ThoughtAccordion(
                        thought = thought,
                        expanded = thoughtExpanded,
                        onToggle = { thoughtExpanded = !thoughtExpanded },
                    )
                }
                if (text.isNotEmpty() || thought.isEmpty()) {
                    Text(
                        text = text.ifEmpty { "..." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThoughtAccordion(
    thought: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Thought",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse thought" else "Expand thought",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = thought,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MessageAttachmentPreview(path: String) {
    val file = remember(path) { File(path) }
    val isImage = remember(path) {
        val lower = path.lowercase(Locale.US)
        lower.endsWith(".png") || lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".bmp")
    }
    if (isImage) {
        val bitmap by produceState<android.graphics.Bitmap?>(null, path) {
            value = withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
            }
        }
        bitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Attached image",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
        }
    } else {
        CapabilityBadge(text = file.name.take(28))
    }
}

@Composable
private fun WarmModelSwitchPill(
    prompt: WarmModelSwitchPrompt,
    onSwitch: () -> Unit,
    onKeepWarm: () -> Unit,
) {
    FloatingPillSurface(
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Last used ${prompt.preferredModel.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onSwitch,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text("Switch", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = onKeepWarm,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    text = "Keep ${prompt.warmLoadedModel.displayName}",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PendingAttachmentChip(
    attachment: CopiedAttachment,
    onClear: () -> Unit,
) {
    InputChip(
        selected = true,
        onClick = {},
        label = {
            Text(
                text = attachment.displayName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingIcon = {
            IconButton(onClick = onClear, modifier = Modifier.size(18.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(14.dp))
            }
        },
    )
}

@Composable
private fun AttachedRefPillChip(
    item: AttachedChatUi,
    onChangeMode: (targetChatId: String, mode: ChatRefMode) -> Unit,
    onDetach: (targetChatId: String) -> Unit,
) {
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
                        imageVector = Icons.Rounded.Close,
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

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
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
        shape = RoundedCornerShape(24.dp),
        title = { Text("Attach Referenced Chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Injected strictly as read-only background context.",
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
                    itemsIndexed(availableChats, key = { _, c -> c.id }) { _, chat ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAttach(chat.id, selectedMode) },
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
            TextButton(onClick = onDismiss) { Text("Close") }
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
        shape = RoundedCornerShape(24.dp),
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
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = onGenerateLocal,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Summarize, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Summarize Locally")
                }
            }
        },
        confirmButton = {
            Button(shape = CircleShape, onClick = { onSave(summaryText) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
