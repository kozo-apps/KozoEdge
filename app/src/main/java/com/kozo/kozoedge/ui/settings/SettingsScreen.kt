package com.kozo.kozoedge.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kozo.kozoedge.BuildConfig
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.KozoEdgeDatabase
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.settings.AppSettings
import com.kozo.kozoedge.data.settings.PreferredBackend
import com.kozo.kozoedge.domain.HardwareRamAdvisor
import com.kozo.kozoedge.domain.RamTier
import com.kozo.kozoedge.ui.KozoEdgeUiState
import com.kozo.kozoedge.ui.components.FloatingPillSurface
import com.kozo.kozoedge.ui.presets.PresetsManagerSection
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onBack: () -> Unit,
    onSetGlobalDefault: (String?) -> Unit,
    onSetAutoUnload: (Boolean) -> Unit,
    onSetOutputReserve: (Int) -> Unit,
    onSetPreferredBackend: (PreferredBackend) -> Unit,
    onSetEnableThinking: (Boolean) -> Unit,
    onSetCpuThreadCount: (Int) -> Unit,
    onSetMaxContextOverrideTokens: (Int) -> Unit,
    onSetTemperature: (Double) -> Unit,
    onSetTopK: (Int) -> Unit,
    onSetTopP: (Double) -> Unit,
    onResetSampler: () -> Unit,
    onSetRamOverrideGb: (Int?) -> Unit,
    onSavePreset: (id: String?, name: String, mode: ChatMode, prompt: String, defaultModelId: String?) -> Unit,
    onDeletePreset: (id: String) -> Unit,
    onExportBackup: () -> Unit,
    onClearBackupPreview: () -> Unit,
) {
    val readyModels = uiState.models.filter { it.status == ModelStatus.READY }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Floating Back pill + Settings title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FloatingPillSurface(
                shape = CircleShape,
                modifier = Modifier.height(44.dp),
            ) {
                TextButton(
                    onClick = onBack,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Back")
                }
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Global Default Model
            item {
                SettingsCard(title = "Global Default Model") {
                    Text(
                        text = "Used when neither a chat nor its preset specifies a READY model.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (readyModels.isEmpty()) {
                        Text(
                            text = "No READY .litertlm models installed yet.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

            // 2. Backend & Hardware Threads
            item {
                SettingsCard(title = "Inference Backend") {
                    Text(
                        text = "AUTO tries GPU first and falls back to CPU automatically. NPU requires bundled vendor accelerator libraries.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PreferredBackend.entries.forEach { backend ->
                            FilterChip(
                                selected = uiState.settings.preferredBackend == backend,
                                onClick = { onSetPreferredBackend(backend) },
                                label = { Text(backend.name) },
                            )
                        }
                    }
                    if (!uiState.npuLibraryPresent) {
                        Text(
                            text = "No device NPU runtime libraries detected in app native lib dir; NPU selection is unavailable on this build.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "CPU Threads (CPU / AUTO fallback)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Auto", 2 to "2", 4 to "4", 6 to "6", 8 to "8").forEach { (count, label) ->
                            FilterChip(
                                selected = uiState.settings.cpuThreadCount == count,
                                onClick = { onSetCpuThreadCount(count) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }

            // 3. Sampling Defaults (SamplerConfig)
            item {
                SettingsCard(title = "Sampling Defaults") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Passed explicitly to LiteRT-LM SamplerConfig.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onResetSampler) {
                            Text("Reset")
                        }
                    }

                    LabeledSlider(
                        label = String.format(Locale.US, "Temperature: %.2f", uiState.settings.temperature),
                        value = uiState.settings.temperature.toFloat(),
                        valueRange = AppSettings.MIN_TEMPERATURE.toFloat()..AppSettings.MAX_TEMPERATURE.toFloat(),
                        onValueChange = { raw ->
                            val stepped = (raw * 20f).roundToInt() / 20.0
                            onSetTemperature(stepped)
                        },
                    )
                    LabeledSlider(
                        label = "Top-K: ${uiState.settings.topK}",
                        value = uiState.settings.topK.toFloat(),
                        valueRange = AppSettings.MIN_TOP_K.toFloat()..AppSettings.MAX_TOP_K.toFloat(),
                        onValueChange = { onSetTopK(it.roundToInt()) },
                    )
                    LabeledSlider(
                        label = String.format(Locale.US, "Top-P: %.2f", uiState.settings.topP),
                        value = uiState.settings.topP.toFloat(),
                        valueRange = AppSettings.MIN_TOP_P.toFloat()..AppSettings.MAX_TOP_P.toFloat(),
                        onValueChange = { raw ->
                            val stepped = (raw * 20f).roundToInt() / 20.0
                            onSetTopP(stepped)
                        },
                    )
                }
            }

            // 4. Context Window & Output Reserve
            item {
                SettingsCard(title = "Context Window & Reserve") {
                    Text(
                        text = "Max Context Tokens: ${uiState.settings.maxContextOverrideTokens}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2048, 4096, 8192, 12288, 16384).forEach { tokens ->
                            FilterChip(
                                selected = uiState.settings.maxContextOverrideTokens == tokens,
                                onClick = { onSetMaxContextOverrideTokens(tokens) },
                                label = { Text("$tokens") },
                            )
                        }
                    }
                    if (uiState.settings.maxContextOverrideTokens > AppSettings.RAM_WARNING_CONTEXT_THRESHOLD) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Context above 10,000 tokens significantly increases KV-cache RAM use and may cause OOM kills on mobile devices.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    LabeledSlider(
                        label = "Output Reserve Tokens: ${uiState.settings.outputReserveTokens}",
                        value = uiState.settings.outputReserveTokens.toFloat(),
                        valueRange = AppSettings.MIN_OUTPUT_RESERVE_TOKENS.toFloat()..AppSettings.MAX_OUTPUT_RESERVE_TOKENS.toFloat(),
                        onValueChange = { raw ->
                            val stepped = ((raw / 64f).roundToInt() * 64).coerceIn(
                                AppSettings.MIN_OUTPUT_RESERVE_TOKENS,
                                AppSettings.MAX_OUTPUT_RESERVE_TOKENS,
                            )
                            onSetOutputReserve(stepped)
                        },
                    )
                }
            }

            // 5. Thinking Mode & Auto-Unload Lifecycle
            item {
                SettingsCard(title = "Behavior & Memory") {
                    ToggleRow(
                        title = "Default Thinking Mode",
                        subtitle = "Enable reasoning tokens on supported models (toggleable per turn via composer brain icon).",
                        checked = uiState.settings.enableThinking,
                        onCheckedChange = onSetEnableThinking,
                    )
                    ToggleRow(
                        title = "Auto-unload on background",
                        subtitle = "Close the active LiteRT-LM engine when leaving the app to free RAM and preserve battery.",
                        checked = uiState.settings.autoUnloadOnBackground,
                        onCheckedChange = onSetAutoUnload,
                    )
                }
            }

            // 6. Device RAM Setting
            item {
                SettingsCard(title = "Device RAM Tier") {
                    val detectedLabel = HardwareRamAdvisor.formatDetectedRamGb(uiState.detectedRamBytes)
                    Text(
                        text = "Auto-detected total RAM: $detectedLabel · Active tier: ${uiState.effectiveRamTier.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = uiState.settings.ramOverrideGb == null,
                            onClick = { onSetRamOverrideGb(null) },
                            label = { Text("Auto") },
                        )
                        RamTier.entries.forEach { tier ->
                            FilterChip(
                                selected = uiState.settings.ramOverrideGb == tier.gb,
                                onClick = { onSetRamOverrideGb(tier.gb) },
                                label = { Text(tier.label) },
                            )
                        }
                    }
                }
            }

            // 7. Presets Management (Chat + K.AI)
            item {
                SettingsCard(title = "Presets & K.AI Roleplays") {
                    PresetsManagerSection(
                        presets = uiState.presets,
                        models = uiState.models,
                        modelsById = uiState.modelsById,
                        onSavePreset = onSavePreset,
                        onDeletePreset = onDeletePreset,
                    )
                }
            }

            // 8. Local Storage & Room Schema / Backup Info
            item {
                SettingsCard(title = "Storage, Schema & Backup") {
                    val usedModels = HardwareRamAdvisor.formatBytes(uiState.installedModelBytes)
                    val freeSpace = HardwareRamAdvisor.formatBytes(uiState.storageInfo.availableBytes)
                    Text(
                        text = "App: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})\n" +
                            "Database: ${KozoEdgeDatabase.DATABASE_NAME} · Schema v${KozoEdgeDatabase.SCHEMA_VERSION}\n" +
                            "FTS5 Driver: BundledSQLiteDriver (messages_fts)\n" +
                            "Model storage: $usedModels used · $freeSpace free\n" +
                            "Saved: ${uiState.allChats.size} chats · ${uiState.presets.size} presets · ${uiState.models.size} models",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onExportBackup,
                        shape = CircleShape,
                    ) {
                        Text("Inspect / Export JSON Backup")
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    uiState.exportedBackupJson?.let { snapshot ->
        AlertDialog(
            onDismissRequest = onClearBackupPreview,
            shape = RoundedCornerShape(24.dp),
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
                TextButton(onClick = onClearBackupPreview) { Text("Close") }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
        )
        Slider(
            value = value,
            valueRange = valueRange,
            onValueChange = onValueChange,
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
