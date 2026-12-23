package com.kozo.kozoedge.ui.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.kozo.kozoedge.data.db.ChatMode
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.PresetEntity
import com.kozo.kozoedge.domain.TokenEstimator

/**
 * Inline CRUD list for `Chat` default pre-instructions and `K.AI` roleplay presets,
 * embedded inside Settings and reusable across dialogs.
 */
@Composable
fun PresetsManagerSection(
    presets: List<PresetEntity>,
    models: List<ModelEntity>,
    modelsById: Map<String, ModelEntity>,
    onSavePreset: (id: String?, name: String, mode: ChatMode, prompt: String, defaultModelId: String?) -> Unit,
    onDeletePreset: (id: String) -> Unit,
) {
    var editingPreset by remember { mutableStateOf<PresetEntity?>(null) }
    var createMode by remember { mutableStateOf<ChatMode?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Manage Chat default pre-instructions and K.AI roleplay presets. Snapshots copied at chat creation are never altered by later edits.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { createMode = ChatMode.CHAT },
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Chat Preset")
            }
            OutlinedButton(
                onClick = { createMode = ChatMode.K_AI },
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("K.AI Roleplay")
            }
        }

        presets.forEachIndexed { idx, preset ->
            val pinnedModel = preset.defaultModelId?.let { modelsById[it] }
            val tokenCount = TokenEstimator.estimateTextTokens(preset.systemPrompt)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(if (preset.mode == ChatMode.K_AI) "K.AI" else "Chat")
                            append(" · ~$tokenCount tok")
                            if (pinnedModel != null) {
                                append(" · ${pinnedModel.displayName}")
                            } else {
                                append(" · Global default")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = { editingPreset = preset }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit preset", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onDeletePreset(preset.id) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete preset", modifier = Modifier.size(18.dp))
                }
            }
            if (idx < presets.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
        }
    }

    createMode?.let { mode ->
        PresetEditorDialog(
            initial = null,
            defaultMode = mode,
            models = models,
            onDismiss = { createMode = null },
            onSave = { name, chosenMode, prompt, modelId ->
                onSavePreset(null, name, chosenMode, prompt, modelId)
                createMode = null
            },
        )
    }

    editingPreset?.let { preset ->
        PresetEditorDialog(
            initial = preset,
            defaultMode = preset.mode,
            models = models,
            onDismiss = { editingPreset = null },
            onSave = { name, chosenMode, prompt, modelId ->
                onSavePreset(preset.id, name, chosenMode, prompt, modelId)
                editingPreset = null
            },
        )
    }
}

@Composable
fun PresetEditorDialog(
    initial: PresetEntity?,
    defaultMode: ChatMode = ChatMode.CHAT,
    models: List<ModelEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, mode: ChatMode, prompt: String, defaultModelId: String?) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var mode by remember { mutableStateOf(initial?.mode ?: defaultMode) }
    var systemPrompt by remember { mutableStateOf(initial?.systemPrompt.orEmpty()) }
    var defaultModelId by remember { mutableStateOf(initial?.defaultModelId) }
    val tokenCount = TokenEstimator.estimateTextTokens(systemPrompt)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text(if (initial == null) "New Preset" else "Edit Preset") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Preset Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == ChatMode.CHAT,
                        onClick = { mode = ChatMode.CHAT },
                        label = { Text("Chat") },
                    )
                    FilterChip(
                        selected = mode == ChatMode.K_AI,
                        onClick = { mode = ChatMode.K_AI },
                        label = { Text("K.AI") },
                    )
                }
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text("System Pre-Instruction (~$tokenCount tok)") },
                    minLines = 4,
                    maxLines = 8,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Optional Pinned Model",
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
                shape = CircleShape,
                onClick = { onSave(name, mode, systemPrompt, defaultModelId) },
                enabled = name.isNotBlank() && systemPrompt.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
