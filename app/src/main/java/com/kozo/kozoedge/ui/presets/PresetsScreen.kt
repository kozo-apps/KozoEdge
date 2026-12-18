package com.kozo.kozoedge.ui.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.data.db.PresetType
import com.kozo.kozoedge.domain.TokenEstimator
import com.kozo.kozoedge.ui.KozoEdgeUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetsScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onOpenDrawer: () -> Unit,
    onSavePreset: (id: String?, name: String, type: PresetType, prompt: String, defaultModelId: String?) -> Unit,
    onDeletePreset: (id: String) -> Unit,
) {
    var editingPreset by remember { mutableStateOf<PresetEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "Open drawer")
                    }
                },
                title = { Text("Pre-Instruction Presets") },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add preset")
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    text = "Presets are snapshotted into each new chat at creation time. Editing or deleting a preset never alters existing chats.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            items(uiState.presets, key = { it.id }) { preset ->
                val pinnedModel = preset.defaultModelId?.let { uiState.modelsById[it] }
                val tokenCount = TokenEstimator.estimateTextTokens(preset.systemPrompt)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${preset.type.name} · ~$tokenCount tokens" +
                                        if (pinnedModel != null) " · Model: ${pinnedModel.displayName}" else " · Global default model",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = { editingPreset = preset }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit preset")
                            }
                            IconButton(onClick = { onDeletePreset(preset.id) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete preset")
                            }
                        }
                        Text(
                            text = preset.systemPrompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PresetEditorDialog(
            initial = null,
            models = uiState.models,
            onDismiss = { showCreateDialog = false },
            onSave = { name, type, prompt, modelId ->
                onSavePreset(null, name, type, prompt, modelId)
                showCreateDialog = false
            },
        )
    }

    editingPreset?.let { preset ->
        PresetEditorDialog(
            initial = preset,
            models = uiState.models,
            onDismiss = { editingPreset = null },
            onSave = { name, type, prompt, modelId ->
                onSavePreset(preset.id, name, type, prompt, modelId)
                editingPreset = null
            },
        )
    }
}

@Composable
private fun PresetEditorDialog(
    initial: PresetEntity?,
    models: List<ModelEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, type: PresetType, prompt: String, defaultModelId: String?) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var type by remember { mutableStateOf(initial?.type ?: PresetType.DEFAULT) }
    var systemPrompt by remember { mutableStateOf(initial?.systemPrompt.orEmpty()) }
    var defaultModelId by remember { mutableStateOf(initial?.defaultModelId) }
    val tokenCount = TokenEstimator.estimateTextTokens(systemPrompt)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Preset" else "Edit Preset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Preset Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PresetType.entries.forEach { candidate ->
                        FilterChip(
                            selected = type == candidate,
                            onClick = { type = candidate },
                            label = { Text(candidate.name) },
                        )
                    }
                }
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text("System Pre-Instruction (~$tokenCount tok)") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Optional Pinned Default Model",
                    style = MaterialTheme.typography.labelMedium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AssistChip(
                        onClick = { defaultModelId = null },
                        label = { Text(if (defaultModelId == null) "✓ Use Global Default" else "Use Global Default") },
                    )
                    models.forEach { model ->
                        AssistChip(
                            onClick = { defaultModelId = model.id },
                            label = {
                                Text(
                                    if (defaultModelId == model.id) "✓ ${model.displayName}" else model.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, type, systemPrompt, defaultModelId) },
                enabled = name.isNotBlank() && systemPrompt.isNotBlank(),
            ) {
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
