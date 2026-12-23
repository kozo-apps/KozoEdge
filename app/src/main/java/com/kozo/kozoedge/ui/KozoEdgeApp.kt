package com.kozo.kozoedge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.domain.TokenEstimator
import com.kozo.kozoedge.ui.chat.ChatScreen
import com.kozo.kozoedge.ui.components.SlidingPillSegmentedControl
import com.kozo.kozoedge.ui.models.ModelsScreen
import com.kozo.kozoedge.ui.presets.PresetEditorDialog
import com.kozo.kozoedge.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

enum class AppDestination {
    CHAT,
    MODELS,
    SETTINGS,
}

@Composable
fun KozoEdgeApp(
    viewModel: KozoEdgeViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var currentDestination by remember { mutableStateOf(AppDestination.CHAT) }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var showRoleplayPresetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.statusBannerMessage) {
        val msg = uiState.statusBannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusBanner()
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            KozoEdgeDrawerContent(
                uiState = uiState,
                currentDestination = currentDestination,
                onCloseDrawer = { scope.launch { drawerState.close() } },
                onSelectMode = viewModel::selectChatMode,
                onSearchChange = viewModel::updateChatSearchQuery,
                onNewChatClick = { showNewChatDialog = true },
                onSelectChat = { chatId ->
                    viewModel.selectChat(chatId)
                    currentDestination = AppDestination.CHAT
                    scope.launch { drawerState.close() }
                },
                onDeleteChat = viewModel::deleteChat,
                onOpenSettings = {
                    currentDestination = AppDestination.SETTINGS
                    scope.launch { drawerState.close() }
                },
            )
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { _ ->
            when (currentDestination) {
                AppDestination.CHAT -> ChatScreen(
                    uiState = uiState,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onNewChatClick = { showNewChatDialog = true },
                    onOpenModels = { currentDestination = AppDestination.MODELS },
                    onDraftChange = viewModel::updateComposerDraft,
                    onAttachFile = viewModel::attachLocalFile,
                    onClearAttachment = viewModel::clearPendingAttachment,
                    onSend = viewModel::sendCurrentDraft,
                    onStop = viewModel::stopGeneration,
                    onKeepWarmModel = viewModel::keepWarmModelForCurrentChat,
                    onSwitchToPreferredModel = viewModel::switchToPreferredModel,
                    onSelectChatModel = viewModel::selectModelForCurrentChat,
                    onUnloadModel = viewModel::unloadModel,
                    onAttachChatRef = viewModel::attachChatRef,
                    onUpdateChatRefMode = viewModel::updateChatRefMode,
                    onDetachChatRef = viewModel::detachChatRef,
                    onGenerateSummary = viewModel::generateLocalSummary,
                    onSaveSummary = viewModel::updateChatSummary,
                    onToggleThinking = viewModel::setEnableThinking,
                    onNotify = viewModel::notifyMessage,
                )

                AppDestination.MODELS -> ModelsScreen(
                    uiState = uiState,
                    onBack = { currentDestination = AppDestination.CHAT },
                    isNetworkMetered = viewModel::isNetworkMetered,
                    onImportLocalModel = viewModel::importLocalModel,
                    onStartCatalogDownload = viewModel::startCatalogDownload,
                    onStartUrlDownload = { name, url, maxCtx, allowMetered, existingId ->
                        viewModel.startUrlDownload(
                            displayName = name,
                            url = url,
                            maxContextTokens = maxCtx,
                            allowMetered = allowMetered,
                            existingModelId = existingId,
                        )
                    },
                    onCancelDownload = viewModel::cancelDownload,
                    onSetGlobalDefault = viewModel::setGlobalDefaultModel,
                    onDeleteModelFile = viewModel::deleteModelFile,
                    onUnloadModel = viewModel::unloadModel,
                    onSetRamOverrideGb = viewModel::setRamOverrideGb,
                )

                AppDestination.SETTINGS -> SettingsScreen(
                    uiState = uiState,
                    onBack = { currentDestination = AppDestination.CHAT },
                    onSetGlobalDefault = viewModel::setGlobalDefaultModel,
                    onSetAutoUnload = viewModel::setAutoUnloadOnBackground,
                    onSetOutputReserve = viewModel::setOutputReserveTokens,
                    onSetPreferredBackend = viewModel::setPreferredBackend,
                    onSetEnableThinking = viewModel::setEnableThinking,
                    onSetCpuThreadCount = viewModel::setCpuThreadCount,
                    onSetMaxContextOverrideTokens = viewModel::setMaxContextOverrideTokens,
                    onSetTemperature = viewModel::setTemperature,
                    onSetTopK = viewModel::setTopK,
                    onSetTopP = viewModel::setTopP,
                    onResetSampler = viewModel::resetSamplerDefaults,
                    onSetRamOverrideGb = viewModel::setRamOverrideGb,
                    onSavePreset = viewModel::savePreset,
                    onDeletePreset = viewModel::deletePreset,
                    onExportBackup = viewModel::exportBackupJson,
                    onClearBackupPreview = viewModel::clearExportedBackupPreview,
                )
            }
        }
    }

    if (showNewChatDialog) {
        val activeMode = uiState.activeChatMode
        val modePresets = uiState.presets.filter { it.mode == activeMode }
        NewChatPresetDialog(
            mode = activeMode,
            presets = modePresets,
            modelsById = uiState.modelsById,
            onDismiss = { showNewChatDialog = false },
            onCreateRoleplayPreset = {
                showNewChatDialog = false
                showRoleplayPresetDialog = true
            },
            onCreate = { title, preset, customPrompt ->
                viewModel.createNewChat(
                    title = title,
                    mode = activeMode,
                    preset = preset,
                    customSystemPrompt = customPrompt,
                )
                currentDestination = AppDestination.CHAT
                showNewChatDialog = false
                scope.launch { drawerState.close() }
            },
        )
    }

    if (showRoleplayPresetDialog) {
        PresetEditorDialog(
            initial = null,
            defaultMode = ChatMode.K_AI,
            models = uiState.models,
            onDismiss = { showRoleplayPresetDialog = false },
            onSave = { name, mode, prompt, modelId ->
                viewModel.savePreset(
                    id = null,
                    name = name,
                    mode = mode,
                    systemPrompt = prompt,
                    defaultModelId = modelId,
                )
                showRoleplayPresetDialog = false
                showNewChatDialog = true
            },
        )
    }
}

@Composable
private fun KozoEdgeDrawerContent(
    uiState: KozoEdgeUiState,
    currentDestination: AppDestination,
    onCloseDrawer: () -> Unit,
    onSelectMode: (ChatMode) -> Unit,
    onSearchChange: (String) -> Unit,
    onNewChatClick: () -> Unit,
    onSelectChat: (String) -> Unit,
    onDeleteChat: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    ModalDrawerSheet(
        modifier = Modifier.width(312.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // Top header row with drawer menu/close icon (≡)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = onCloseDrawer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = "Close drawer",
                        )
                    }
                    Text(
                        text = "KozoEdge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = if (uiState.engineState.isLoaded) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                            shape = CircleShape,
                        ),
                )
            }

            Spacer(Modifier.height(12.dp))

            // 2-tab sliding pill segmented control: K.AI | Chat (Chat is default index 1)
            SlidingPillSegmentedControl(
                leftLabel = "K.AI",
                rightLabel = "Chat",
                selectedIndex = if (uiState.activeChatMode == ChatMode.K_AI) 0 else 1,
                onSelect = { idx ->
                    onSelectMode(if (idx == 0) ChatMode.K_AI else ChatMode.CHAT)
                },
            )

            Spacer(Modifier.height(14.dp))

            // Pill-shaped New Chat button
            Surface(
                onClick = onNewChatClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (uiState.activeChatMode == ChatMode.K_AI) {
                            "New K.AI Roleplay"
                        } else {
                            "New Chat"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Pill search field strictly filtering current mode
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (uiState.chatSearchQuery.isEmpty()) {
                            Text(
                                text = if (uiState.activeChatMode == ChatMode.K_AI) {
                                    "Search K.AI chats..."
                                } else {
                                    "Search chats..."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        BasicTextField(
                            value = uiState.chatSearchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (uiState.chatSearchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.size(24.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = if (uiState.activeChatMode == ChatMode.K_AI) {
                    "Roleplay History"
                } else {
                    "Recent"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (uiState.chats.isEmpty()) {
                    item {
                        Text(
                            text = if (uiState.activeChatMode == ChatMode.K_AI) {
                                "No K.AI roleplay threads yet. Tap \"New K.AI Roleplay\" to create one."
                            } else {
                                "No chats yet. Start one offline anytime."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                        )
                    }
                } else {
                    items(uiState.chats, key = { it.id }) { chat ->
                        ChatHistoryPillRow(
                            chat = chat,
                            model = chat.modelId?.let { uiState.modelsById[it] },
                            selected = currentDestination == AppDestination.CHAT &&
                                uiState.selectedChatId == chat.id,
                            onClick = { onSelectChat(chat.id) },
                            onDelete = { onDeleteChat(chat.id) },
                        )
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            // Bottom-pinned footer: USER label on left, Settings gear icon beside it
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Text(
                        text = "USER",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = if (currentDestination == AppDestination.SETTINGS) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatHistoryPillRow(
    chat: ChatEntity,
    model: ModelEntity?,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.ChatBubbleOutline,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chat.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = model?.displayName ?: "Global default"
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete chat",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun NewChatPresetDialog(
    mode: ChatMode,
    presets: List<PresetEntity>,
    modelsById: Map<String, ModelEntity>,
    onDismiss: () -> Unit,
    onCreateRoleplayPreset: () -> Unit,
    onCreate: (title: String, preset: PresetEntity?, customPrompt: String?) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var useCustom by remember { mutableStateOf(false) }
    var selectedPresetId by remember(presets) { mutableStateOf(presets.firstOrNull()?.id) }
    var customPrompt by remember { mutableStateOf("") }

    val selectedPreset = presets.firstOrNull { it.id == selectedPresetId }
    val previewPrompt = if (useCustom) customPrompt else selectedPreset?.systemPrompt.orEmpty()
    val previewTokens = TokenEstimator.estimateTextTokens(previewPrompt)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(if (mode == ChatMode.K_AI) "New K.AI Roleplay" else "New Chat")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (optional)") },
                    placeholder = { Text(if (mode == ChatMode.K_AI) "New K.AI Chat" else "New Chat") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !useCustom,
                        onClick = { useCustom = false },
                        label = { Text("Preset") },
                    )
                    FilterChip(
                        selected = useCustom,
                        onClick = { useCustom = true },
                        label = { Text("Custom") },
                    )
                }

                if (!useCustom) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { preset ->
                            val pinnedName = preset.defaultModelId?.let { modelsById[it]?.displayName }
                            AssistChip(
                                onClick = { selectedPresetId = preset.id },
                                label = {
                                    Text(
                                        text = buildString {
                                            if (preset.id == selectedPresetId) append("✓ ")
                                            append(preset.name)
                                            if (pinnedName != null) append(" · $pinnedName")
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (mode == ChatMode.K_AI) {
                            TextButton(onClick = onCreateRoleplayPreset) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Create Roleplay Preset")
                            }
                        }
                    }
                    if (selectedPreset != null) {
                        Text(
                            text = selectedPreset.systemPrompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = customPrompt,
                        onValueChange = { customPrompt = it },
                        label = { Text("Custom Pre-Instruction") },
                        placeholder = {
                            Text(
                                if (mode == ChatMode.K_AI) {
                                    "Define character, tone, and world rules..."
                                } else {
                                    "Describe role, tone, or constraints..."
                                },
                            )
                        },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(
                    text = "Snapshotted at creation · ~$previewTokens tokens",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                shape = CircleShape,
                onClick = {
                    onCreate(
                        title.ifBlank { if (mode == ChatMode.K_AI) "New K.AI Chat" else "New Chat" },
                        if (useCustom) null else selectedPreset,
                        if (useCustom) customPrompt else null,
                    )
                },
            ) {
                Text("Start")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
