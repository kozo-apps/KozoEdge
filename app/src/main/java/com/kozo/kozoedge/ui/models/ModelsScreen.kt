package com.kozo.kozoedge.ui.models

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.ui.KozoEdgeUiState
import com.kozo.kozoedge.ui.KozoEdgeViewModel

private data class PendingDownloadRequest(
    val displayName: String,
    val url: String,
    val maxContextTokens: Int,
    val existingModelId: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onOpenDrawer: () -> Unit,
    isNetworkMetered: () -> Boolean,
    onImportLocalModel: (uri: Uri, customName: String?, maxContextTokens: Int) -> Unit,
    onStartUrlDownload: (
        displayName: String,
        url: String,
        maxContextTokens: Int,
        allowMetered: Boolean,
        existingModelId: String?,
    ) -> Unit,
    onCancelDownload: (modelId: String) -> Unit,
    onSetGlobalDefault: (modelId: String?) -> Unit,
    onDeleteModelFile: (modelId: String) -> Unit,
    onUnloadModel: () -> Unit,
) {
    var showDownloadDialog by remember { mutableStateOf(false) }
    var pendingMeteredConfirmation by remember { mutableStateOf<PendingDownloadRequest?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportLocalModel(uri, null, ModelEntity.DEFAULT_MAX_CONTEXT_TOKENS)
        }
    }

    fun requestDownload(req: PendingDownloadRequest) {
        if (isNetworkMetered()) {
            pendingMeteredConfirmation = req
        } else {
            onStartUrlDownload(
                req.displayName,
                req.url,
                req.maxContextTokens,
                false,
                req.existingModelId,
            )
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Default.Menu, contentDescription = "Open drawer")
                    }
                },
                title = { Text("Models (.litertlm)") },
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
            // Active RAM / Engine status card
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (uiState.engineState.isLoaded) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (uiState.engineState.isLoaded) {
                                    "Loaded in RAM: ${uiState.engineState.loadedModelName}"
                                } else {
                                    "Engine Unloaded (0 MB LLM RAM)"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val freeGb = uiState.storageInfo.availableBytes / (1024.0 * 1024.0 * 1024.0)
                            Text(
                                text = String.format(
                                    "Single-engine RAM guard active · %.2f GB free storage",
                                    freeGb,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (uiState.engineState.isLoaded) {
                            OutlinedButton(onClick = onUnloadModel) {
                                Text("Unload")
                            }
                        }
                    }
                }
            }

            // Import & Download actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Import File")
                    }
                    OutlinedButton(
                        onClick = { showDownloadDialog = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Download URL")
                    }
                }
            }

            if (uiState.models.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "No local .litertlm models installed",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Model weights are never bundled in the APK. Import a local .litertlm file from storage or download one with HTTP Range resume support.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(uiState.models, key = { it.id }) { model ->
                    val isGlobalDefault = uiState.settings.defaultModelId == model.id
                    val isLoaded = uiState.engineState.loadedModelId == model.id &&
                        uiState.engineState.isLoaded
                    val dlProgress = uiState.downloadProgress[model.id]

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val sizeMb = model.sizeBytes / (1024 * 1024)
                                    Text(
                                        text = buildString {
                                            append(model.status.name)
                                            if (sizeMb > 0) append(" · $sizeMb MB")
                                            append(" · ${model.maxContextTokens} ctx")
                                            if (isLoaded) append(" · LOADED")
                                            if (isGlobalDefault) append(" · DEFAULT")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (model.status) {
                                            ModelStatus.READY -> MaterialTheme.colorScheme.primary
                                            ModelStatus.DOWNLOADING -> MaterialTheme.colorScheme.secondary
                                            ModelStatus.MISSING -> MaterialTheme.colorScheme.error
                                        },
                                    )
                                }

                                if (model.status == ModelStatus.READY) {
                                    IconButton(
                                        onClick = {
                                            onSetGlobalDefault(if (isGlobalDefault) null else model.id)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (isGlobalDefault) {
                                                Icons.Default.Star
                                            } else {
                                                Icons.Default.StarOutline
                                            },
                                            contentDescription = "Set global default",
                                        )
                                    }
                                }

                                IconButton(onClick = { onDeleteModelFile(model.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete model file",
                                    )
                                }
                            }

                            if (model.status == ModelStatus.DOWNLOADING) {
                                val pct = dlProgress?.percent ?: 0
                                LinearProgressIndicator(
                                    progress = { pct / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val dlMb = (dlProgress?.bytesDownloaded ?: 0L) / (1024 * 1024)
                                    val totalMb = (dlProgress?.totalBytes ?: -1L) / (1024 * 1024)
                                    Text(
                                        text = if (totalMb > 0) {
                                            "$dlMb MB / $totalMb MB ($pct%)"
                                        } else {
                                            "$dlMb MB downloaded"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    TextButton(onClick = { onCancelDownload(model.id) }) {
                                        Text("Pause / Cancel")
                                    }
                                }
                            }

                            if (model.status == ModelStatus.MISSING && !model.sourceUrl.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        requestDownload(
                                            PendingDownloadRequest(
                                                displayName = model.displayName,
                                                url = model.sourceUrl,
                                                maxContextTokens = model.maxContextTokens,
                                                existingModelId = model.id,
                                            ),
                                        )
                                    },
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Resume / Re-download")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDownloadDialog) {
        DownloadModelDialog(
            onDismiss = { showDownloadDialog = false },
            onStart = { req ->
                showDownloadDialog = false
                requestDownload(req)
            },
        )
    }

    pendingMeteredConfirmation?.let { req ->
        AlertDialog(
            onDismissRequest = { pendingMeteredConfirmation = null },
            title = { Text("Metered Connection Warning") },
            text = {
                Text(
                    "You are currently on a metered network (mobile data or metered Wi-Fi). " +
                        "Downloading \"${req.displayName}\" may consume hundreds of MB to several GB of data. Continue?",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onStartUrlDownload(
                            req.displayName,
                            req.url,
                            req.maxContextTokens,
                            true,
                            req.existingModelId,
                        )
                        pendingMeteredConfirmation = null
                    },
                ) {
                    Text("Download Anyway")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        // Queue on unmetered Wi-Fi only so user doesn't lose the request
                        onStartUrlDownload(
                            req.displayName,
                            req.url,
                            req.maxContextTokens,
                            false,
                            req.existingModelId,
                        )
                        pendingMeteredConfirmation = null
                    },
                ) {
                    Text("Wait for Wi-Fi")
                }
            },
        )
    }
}

@Composable
private fun DownloadModelDialog(
    onDismiss: () -> Unit,
    onStart: (PendingDownloadRequest) -> Unit,
) {
    var displayName by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var maxContextText by remember { mutableStateOf("4096") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download .litertlm Model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Quick-fill from litert-community or paste any direct .litertlm URL (supports HTTP Range resume):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KozoEdgeViewModel.CURATED_CATALOG.forEach { item ->
                    AssistChip(
                        onClick = {
                            displayName = item.displayName
                            url = item.sourceUrl
                            maxContextText = item.maxContextTokens.toString()
                        },
                        label = {
                            Text(
                                "${item.displayName} (${item.approxSizeLabel})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Direct .litertlm URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = maxContextText,
                    onValueChange = { maxContextText = it.filter(Char::isDigit) },
                    label = { Text("Max Context Tokens") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val maxCtx = maxContextText.toIntOrNull()?.coerceIn(1024, 32768)
                        ?: ModelEntity.DEFAULT_MAX_CONTEXT_TOKENS
                    onStart(
                        PendingDownloadRequest(
                            displayName = displayName.ifBlank { "LiteRT-LM Model" },
                            url = url.trim(),
                            maxContextTokens = maxCtx,
                        ),
                    )
                },
                enabled = url.isNotBlank(),
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
