package com.kozo.kozoedge.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material3.NavigationDrawerItem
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kozo.kozoedge.data.db.ChatEntity
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.domain.TokenEstimator
import com.kozo.kozoedge.ui.chat.ChatScreen
import com.kozo.kozoedge.ui.models.ModelsScreen
import com.kozo.kozoedge.ui.presets.PresetsScreen
import com.kozo.kozoedge.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

enum class AppDestination {
    CHAT,
    MODELS,
    PRESETS,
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
                onSearchChange = viewModel::updateChatSearchQuery,
                onNewChatClick = {
                    showNewChatDialog = true
                },
                onSelectChat = { chatId ->
                    viewModel.selectChat(chatId)
                    currentDestination = AppDestination.CHAT
                    scope.launch { drawerState.close() }
                },
                onDeleteChat = viewModel::deleteChat,
                onNavigate = { destination ->
                    currentDestination = destination
                    scope.launch { drawerState.close() }
                },
            )
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { innerPadding ->
            when (currentDestination) {
                AppDestination.CHAT -> ChatScreen(
                    modifier = Modifier.padding(innerPadding),
                    uiState = uiState,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onNewChatClick = { showNewChatDialog = true },
                    onOpenModels = { currentDestination = AppDestination.MODELS },
                    onDraftChange = viewModel::updateComposerDraft,
                    onSend = viewModel::sendCurrentDraft,
                    onStop = viewModel::stopGeneration,
                    onKeepWarmModel = viewModel::keepWarmModelForCurrentChat,
                    onSwitchToPreferredModel = viewModel::switchToPreferredModel,
                    onSelectChatModel = viewModel::selectModelForCurrentChat,
                    onAttachChatRef = viewModel::attachChatRef,
                    onUpdateChatRefMode = viewModel::updateChatRefMode,
                    onDetachChatRef = viewModel::detachChatRef,
                    onGenerateSummary = viewModel::generateLocalSummary,
                    onSaveSummary = viewModel::updateChatSummary,
                    onToggleThinking = viewModel::setEnableThinking,
                    onWarmupModel = viewModel::warmupResolvedModel,
                )

                AppDestination.MODELS -> ModelsScreen(
                    modifier = Modifier.padding(innerPadding),
                    uiState = uiState,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    isNetworkMetered = viewModel::isNetworkMetered,
                    onImportLocalModel = viewModel::importLocalModel,
                    onStartUrlDownload = viewModel::startUrlDownload,
                    onCancelDownload = viewModel::cancelDownload,
                    onSetGlobalDefault = viewModel::setGlobalDefaultModel,
                    onDeleteModelFile = viewModel::deleteModelFile,
                    onUnloadModel = viewModel::unloadModel,
                )

                AppDestination.PRESETS -> PresetsScreen(
                    modifier = Modifier.padding(innerPadding),
                    uiState = uiState,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onSavePreset = viewModel::savePreset,
                    onDeletePreset = viewModel::deletePreset,
                )

                AppDestination.SETTINGS -> SettingsScreen(
                    modifier = Modifier.padding(innerPadding),
                    uiState = uiState,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onSetGlobalDefault = viewModel::setGlobalDefaultModel,
                    onSetAutoUnload = viewModel::setAutoUnloadOnBackground,
                    onSetOutputReserve = viewModel::setOutputReserveTokens,
                    onSetPreferredBackend = viewModel::setPreferredBackend,
                    onSetEnableThinking = viewModel::setEnableThinking,
                    onSetCpuThreadCount = viewModel::setCpuThreadCount,
                    onSetMaxContextOverrideTokens = viewModel::setMaxContextOverrideTokens,
                    onExportBackup = viewModel::exportBackupJson,
                    onClearBackupPreview = viewModel::clearExportedBackupPreview,
                )
            }
        }
    }

    if (showNewChatDialog) {
        NewChatPresetDialog(
            presets = uiState.presets,
            modelsById = uiState.modelsById,
            onDismiss = { showNewChatDialog = false },
            onCreate = { title, preset, customPrompt ->
                viewModel.createNewChat(
                    title = title,
                    preset = preset,
                    customSystemPrompt = customPrompt,
                )
                currentDestination = AppDestination.CHAT
                showNewChatDialog = false
                scope.launch { drawerState.close() }
            },
        )
    }
}

@Composable
private fun KozoEdgeDrawerContent(
    uiState: KozoEdgeUiState,
    currentDestination: AppDestination,
    onSearchChange: (String) -> Unit,
    onNewChatClick: () -> Unit,
    onSelectChat: (String) -> Unit,
    onDeleteChat: (String) -> Unit,
    onNavigate: (AppDestination) -> Unit,
) {
    ModalDrawerSheet(
        modifier = Modifier.width(316.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "KozoEdge",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (uiState.engineState.isLoaded) {
                            "RAM: ${uiState.engineState.loadedModelName}"
                        } else {
                            "Offline · Engine unloaded (0 MB LLM RAM)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = onNewChatClick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("New Chat")
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = uiState.chatSearchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search chats...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = "Chat History (${uiState.chats.size})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (uiState.chats.isEmpty()) {
                    item {
                        Text(
                            text = "No chats yet. Tap \"New Chat\" to pick a preset and start offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    items(uiState.chats, key = { it.id }) { chat ->
                        ChatHistoryRow(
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

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            NavigationDrawerItem(
                label = { Text("Models (.litertlm)") },
                selected = currentDestination == AppDestination.MODELS,
                onClick = { onNavigate(AppDestination.MODELS) },
                icon = { Icon(Icons.Default.Memory, contentDescription = null) },
            )
            NavigationDrawerItem(
                label = { Text("Presets") },
                selected = currentDestination == AppDestination.PRESETS,
                onClick = { onNavigate(AppDestination.PRESETS) },
                icon = { Icon(Icons.Default.Tune, contentDescription = null) },
            )
            NavigationDrawerItem(
                label = { Text("Settings") },
                selected = currentDestination == AppDestination.SETTINGS,
                onClick = { onNavigate(AppDestination.SETTINGS) },
                icon = { Icon(Icons.Default.Settings, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun ChatHistoryRow(
    chat: ChatEntity,
    model: ModelEntity?,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.ChatBubbleOutline,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
                val badgeLabel = when {
                    model != null -> model.displayName
                    !chat.modelId.isNullOrBlank() -> "Missing: ${chat.modelId}"
                    else -> "Global default"
                }
                Text(
                    text = badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete chat",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun NewChatPresetDialog(
    presets: List<PresetEntity>,
    modelsById: Map<String, ModelEntity>,
    onDismiss: () -> Unit,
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
        title = { Text("New Offline Chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Chat Title (optional)") },
                    placeholder = { Text("New Chat") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Pre-Instruction Snapshot (isolated per chat)",
                    style = MaterialTheme.typography.labelMedium,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !useCustom,
                        onClick = { useCustom = false },
                        label = { Text("Saved Preset") },
                    )
                    FilterChip(
                        selected = useCustom,
                        onClick = { useCustom = true },
                        label = { Text("Custom Prompt") },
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
                                            append("${preset.name} (${preset.type.name})")
                                            if (pinnedName != null) append(" · $pinnedName")
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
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
                        placeholder = { Text("Describe role, tone, or constraints...") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(
                    text = "Estimated pre-instruction: ~$previewTokens tokens",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(
                        title.ifBlank { "New Chat" },
                        if (useCustom) null else selectedPreset,
                        if (useCustom) customPrompt else null,
                    )
                },
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
