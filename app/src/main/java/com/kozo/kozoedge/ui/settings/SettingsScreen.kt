package com.kozo.kozoedge.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kozo.kozoedge.BuildConfig
import com.kozo.kozoedge.data.db.KozoEdgeDatabase
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.ui.KozoEdgeUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onOpenDrawer: () -> Unit,
    onSetGlobalDefault: (String?) -> Unit,
    onSetAutoUnload: (Boolean) -> Unit,
    onSetOutputReserve: (Int) -> Unit,
    onSetPreferredBackend: (PreferredBackend) -> Unit,
    onSetEnableThinking: (Boolean) -> Unit,
    onSetCpuThreadCount: (Int) -> Unit,
    onSetMaxContextOverrideTokens: (Int) -> Unit,
    onExportBackup: () -> Unit,
    onClearBackupPreview: () -> Unit,
) {
    val readyModels = uiState.models.filter { it.status == ModelStatus.READY }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "Open drawer")
                    }
                },
                title = { Text("Settings") },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Global Default Model
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Global Default Model (Level 3 Fallback)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Used when neither the chat nor its preset specifies an available READY model.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (readyModels.isEmpty()) {
                            Text(
                                text = "No READY models installed yet.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                readyModels.forEach { model ->
                                    val selected = uiState.settings.defaultModelId == model.id
                                    AssistChip(
                                        onClick = { onSetGlobalDefault(model.id) },
                                        label = {
                                            Text(
                                                text = if (selected) "✓ ${model.displayName}" else model.displayName,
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

            // Performance & Speed Controls
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "Speed & Hardware Acceleration",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Thinking Mode (Reasoning)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "Off = up to 10x faster replies on Qwen3 and thinking models by skipping hidden reasoning tokens.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.settings.enableThinking,
                                onCheckedChange = onSetEnableThinking,
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Inference Backend",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "AUTO tries GPU first (3–6x faster on Adreno/Mali/Tensor) and falls back to CPU automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PreferredBackend.entries.forEach { backend ->
                                    FilterChip(
                                        selected = uiState.settings.preferredBackend == backend,
                                        onClick = { onSetPreferredBackend(backend) },
                                        label = { Text(backend.name) },
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "CPU Threads (used on CPU / AUTO fallback)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "Engine Auto", 2 to "2", 4 to "4 (Recommended)", 6 to "6", 8 to "8").forEach { (count, label) ->
                                    FilterChip(
                                        selected = uiState.settings.cpuThreadCount == count,
                                        onClick = { onSetCpuThreadCount(count) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Max Context Window Cap (KV Cache)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Smaller KV caches load faster and use less RAM on mid-range phones.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1024 to "1024", 2048 to "2048 (Fast)", 4096 to "4096").forEach { (tokens, label) ->
                                    FilterChip(
                                        selected = uiState.settings.maxContextOverrideTokens == tokens,
                                        onClick = { onSetMaxContextOverrideTokens(tokens) },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Lifecycle & Output Reserve
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-unload on background",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Cleanly close the LiteRT-LM engine when leaving the app to free RAM and save battery.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.settings.autoUnloadOnBackground,
                                onCheckedChange = onSetAutoUnload,
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Output Reserve Tokens: ${uiState.settings.outputReserveTokens}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Tokens reserved for the model's reply before older current-chat turns are trimmed.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Slider(
                                value = uiState.settings.outputReserveTokens.toFloat(),
                                onValueChange = { raw ->
                                    val stepped = ((raw / 64f).roundToInt() * 64).coerceIn(
                                        AppSettings.MIN_OUTPUT_RESERVE_TOKENS,
                                        AppSettings.MAX_OUTPUT_RESERVE_TOKENS,
                                    )
                                    onSetOutputReserve(stepped)
                                },
                                valueRange = AppSettings.MIN_OUTPUT_RESERVE_TOKENS.toFloat()..
                                    AppSettings.MAX_OUTPUT_RESERVE_TOKENS.toFloat(),
                            )
                        }
                    }
                }
            }

            // Room Schema & Local Backup
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Room Schema & Local Backup",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                                "Database: ${KozoEdgeDatabase.DATABASE_NAME} · Schema v${KozoEdgeDatabase.SCHEMA_VERSION}\n" +
                                "FTS5 Engine: BundledSQLiteDriver (messages_fts)\n" +
                                "Chats: ${uiState.chats.size} · Presets: ${uiState.presets.size} · Models: ${uiState.models.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onExportBackup) {
                            Text("Inspect / Export JSON Backup")
                        }
                    }
                }
            }
        }
    }

    uiState.exportedBackupJson?.let { snapshot ->
        AlertDialog(
            onDismissRequest = onClearBackupPreview,
            title = { Text("Local JSON Backup Snapshot") },
            text = {
                Column(
                    modifier = Modifier
                        .height(300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = snapshot,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onClearBackupPreview) {
                    Text("Close")
                }
            },
        )
    }
}
