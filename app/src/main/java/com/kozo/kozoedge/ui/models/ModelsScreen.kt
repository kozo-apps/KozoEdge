package com.kozo.kozoedge.ui.models

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.kozo.kozoedge.domain.CuratedModelCatalogItem
import com.kozo.kozoedge.domain.HardwareRamAdvisor
import com.kozo.kozoedge.domain.RamTier
import com.kozo.kozoedge.domain.RankedCatalogModel
import com.kozo.kozoedge.download.DownloadProgressSnapshot
import com.kozo.kozoedge.ui.KozoEdgeUiState
import com.kozo.kozoedge.ui.components.BadgeRow
import com.kozo.kozoedge.ui.components.CapabilityBadge
import com.kozo.kozoedge.ui.components.FloatingPillSurface
import com.kozo.kozoedge.ui.components.HardwareFitBadge
import com.kozo.kozoedge.ui.components.SlidingPillSegmentedControl

private sealed interface PendingDownloadAction {
    data class Catalog(val item: CuratedModelCatalogItem) : PendingDownloadAction
    data class CustomUrl(
        val displayName: String,
        val url: String,
        val maxContextTokens: Int,
        val existingModelId: String? = null,
    ) : PendingDownloadAction

    val title: String
        get() = when (this) {
            is Catalog -> item.displayName
            is CustomUrl -> displayName
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    modifier: Modifier = Modifier,
    uiState: KozoEdgeUiState,
    onBack: () -> Unit,
    isNetworkMetered: () -> Boolean,
    onImportLocalModel: (uri: Uri, customName: String?, maxContextTokens: Int) -> Unit,
    onStartCatalogDownload: (item: CuratedModelCatalogItem, allowMetered: Boolean) -> Unit,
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
    onSetRamOverrideGb: (Int?) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Browse (default), 1 = Installed
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var pendingMeteredAction by remember { mutableStateOf<PendingDownloadAction?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportLocalModel(uri, null, ModelEntity.DEFAULT_MAX_CONTEXT_TOKENS)
        }
    }

    fun triggerDownload(action: PendingDownloadAction) {
        if (isNetworkMetered()) {
            pendingMeteredAction = action
        } else {
            when (action) {
                is PendingDownloadAction.Catalog -> onStartCatalogDownload(action.item, false)
                is PendingDownloadAction.CustomUrl -> onStartUrlDownload(
                    action.displayName,
                    action.url,
                    action.maxContextTokens,
                    false,
                    action.existingModelId,
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top floating bar: pill Back button on left; pill Import button on right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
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
                text = "Models",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            FloatingPillSurface(
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                border = null,
                modifier = Modifier.height(44.dp),
            ) {
                TextButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileOpen,
                        contentDescription = "Import local .litertlm",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Import",
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        // 2-tab sliding pill segmented control: Browse (default) | Installed
        SlidingPillSegmentedControl(
            leftLabel = "Browse",
            rightLabel = "Installed",
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectedTab == 0) {
                // Device RAM card at the top of Browse
                item(key = "device_ram_card") {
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Device RAM · ${uiState.effectiveRamTier.label}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    val detectedLabel = HardwareRamAdvisor.formatDetectedRamGb(uiState.detectedRamBytes)
                                    val freeLabel = HardwareRamAdvisor.formatBytes(uiState.storageInfo.availableBytes)
                                    val modeLabel = if (uiState.settings.ramOverrideGb == null) "Auto" else "Manual"
                                    Text(
                                        text = "Detected $detectedLabel ($modeLabel) · $freeLabel free storage",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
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
                }

                // Rounded card container with horizontal dividers listing catalog models
                item(key = "catalog_card") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            uiState.rankedCatalog.forEachIndexed { idx, ranked ->
                                val dbModel = uiState.modelsById[ranked.item.id]
                                val progress = uiState.downloadProgress[ranked.item.id]
                                CatalogModelRow(
                                    ranked = ranked,
                                    existingModel = dbModel,
                                    progress = progress,
                                    onDownload = {
                                        triggerDownload(PendingDownloadAction.Catalog(ranked.item))
                                    },
                                    onCancel = { onCancelDownload(ranked.item.id) },
                                )
                                if (idx < uiState.rankedCatalog.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Subtle custom URL pill action
                item(key = "custom_url_action") {
                    OutlinedButton(
                        onClick = { showCustomUrlDialog = true },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Download from custom .litertlm URL")
                    }
                }
            } else {
                // Installed tab: engine RAM + storage summary card
                item(key = "installed_summary") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = if (uiState.engineState.isLoaded) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (uiState.engineState.isLoaded) {
                                        "Loaded: ${uiState.engineState.loadedModelName}"
                                    } else {
                                        "Engine Unloaded (0 MB LLM RAM)"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Models on disk: ${HardwareRamAdvisor.formatBytes(uiState.installedModelBytes)} · " +
                                        "${HardwareRamAdvisor.formatBytes(uiState.storageInfo.availableBytes)} free",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (uiState.engineState.isLoaded) {
                                OutlinedButton(onClick = onUnloadModel, shape = CircleShape) {
                                    Text("Unload")
                                }
                            }
                        }
                    }
                }

                if (uiState.models.isEmpty()) {
                    item(key = "empty_installed") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "No models installed yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Switch to Browse to download a verified .litertlm model, or tap Import to copy one from local storage.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    item(key = "installed_list_card") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                uiState.models.forEachIndexed { idx, model ->
                                    InstalledModelRow(
                                        model = model,
                                        isLoaded = uiState.engineState.loadedModelId == model.id &&
                                            uiState.engineState.isLoaded,
                                        isGlobalDefault = uiState.settings.defaultModelId == model.id,
                                        progress = uiState.downloadProgress[model.id],
                                        onSetGlobalDefault = {
                                            onSetGlobalDefault(if (uiState.settings.defaultModelId == model.id) null else model.id)
                                        },
                                        onResume = {
                                            model.sourceUrl?.let { url ->
                                                triggerDownload(
                                                    PendingDownloadAction.CustomUrl(
                                                        displayName = model.displayName,
                                                        url = url,
                                                        maxContextTokens = model.maxContextTokens,
                                                        existingModelId = model.id,
                                                    ),
                                                )
                                            }
                                        },
                                        onCancel = { onCancelDownload(model.id) },
                                        onUninstall = { onDeleteModelFile(model.id) },
                                    )
                                    if (idx < uiState.models.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomUrlDialog) {
        CustomUrlDownloadDialog(
            onDismiss = { showCustomUrlDialog = false },
            onStart = { action ->
                showCustomUrlDialog = false
                triggerDownload(action)
            },
        )
    }

    pendingMeteredAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingMeteredAction = null },
            shape = RoundedCornerShape(24.dp),
            title = { Text("Metered Network Warning") },
            text = {
                Text(
                    "You are on a metered connection. Downloading \"${action.title}\" may use significant mobile data. Continue?",
                )
            },
            confirmButton = {
                Button(
                    shape = CircleShape,
                    onClick = {
                        when (action) {
                            is PendingDownloadAction.Catalog -> onStartCatalogDownload(action.item, true)
                            is PendingDownloadAction.CustomUrl -> onStartUrlDownload(
                                action.displayName,
                                action.url,
                                action.maxContextTokens,
                                true,
                                action.existingModelId,
                            )
                        }
                        pendingMeteredAction = null
                    },
                ) {
                    Text("Download Now")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        when (action) {
                            is PendingDownloadAction.Catalog -> onStartCatalogDownload(action.item, false)
                            is PendingDownloadAction.CustomUrl -> onStartUrlDownload(
                                action.displayName,
                                action.url,
                                action.maxContextTokens,
                                false,
                                action.existingModelId,
                            )
                        }
                        pendingMeteredAction = null
                    },
                ) {
                    Text("Wait for Wi-Fi")
                }
            },
        )
    }
}

@Composable
private fun CatalogModelRow(
    ranked: RankedCatalogModel,
    existingModel: ModelEntity?,
    progress: DownloadProgressSnapshot?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
) {
    val item = ranked.item
    val isDownloading = existingModel?.status == ModelStatus.DOWNLOADING
    val isReady = existingModel?.status == ModelStatus.READY

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${item.approxSizeLabel} · ${item.minRamGb} GB+ RAM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BadgeRow {
                    HardwareFitBadge(fit = ranked.fit)
                    if (item.supportsVision) {
                        CapabilityBadge(text = "Vision")
                    }
                    if (item.supportsThinking) {
                        CapabilityBadge(text = "Think")
                    }
                }
            }

            // Right-side circular Download / Progress Cancel / Installed indicator
            when {
                isDownloading -> {
                    val pct = progress?.percent ?: 0
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                        CircularProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0.05f, 1f) },
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(42.dp),
                        )
                        IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel download",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                isReady -> {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Installed",
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                else -> {
                    Surface(
                        onClick = onDownload,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = "Download ${item.displayName}",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        if (isDownloading) {
            val pct = progress?.percent ?: 0
            val dlLabel = HardwareRamAdvisor.formatBytes(progress?.bytesDownloaded ?: 0L)
            val totalLabel = if ((progress?.totalBytes ?: -1L) > 0L) {
                HardwareRamAdvisor.formatBytes(progress!!.totalBytes)
            } else {
                item.approxSizeLabel
            }
            LinearProgressIndicator(
                progress = { pct / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Downloading · $dlLabel / $totalLabel ($pct%)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InstalledModelRow(
    model: ModelEntity,
    isLoaded: Boolean,
    isGlobalDefault: Boolean,
    progress: DownloadProgressSnapshot?,
    onSetGlobalDefault: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onUninstall: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(model.status.name)
                        if (model.sizeBytes > 0L) {
                            append(" · ${HardwareRamAdvisor.formatBytes(model.sizeBytes)}")
                        }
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
                if (model.supportsVision || model.supportsThinking) {
                    BadgeRow {
                        if (model.supportsVision) CapabilityBadge(text = "Vision")
                        if (model.supportsThinking) CapabilityBadge(text = "Think")
                    }
                }
            }

            if (model.status == ModelStatus.READY) {
                IconButton(onClick = onSetGlobalDefault, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (isGlobalDefault) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "Set global default",
                        tint = if (isGlobalDefault) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            if (model.status == ModelStatus.MISSING && !model.sourceUrl.isNullOrBlank()) {
                IconButton(onClick = onResume, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Resume download",
                    )
                }
            }

            // Right-side circular Uninstall (trash) button
            Surface(
                onClick = onUninstall,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Uninstall ${model.displayName}",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (model.status == ModelStatus.DOWNLOADING) {
            val pct = progress?.percent ?: 0
            LinearProgressIndicator(
                progress = { pct / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${HardwareRamAdvisor.formatBytes(progress?.bytesDownloaded ?: 0L)} ($pct%)",
                    style = MaterialTheme.typography.labelSmall,
                )
                TextButton(onClick = onCancel) {
                    Text("Pause")
                }
            }
        }
    }
}

@Composable
private fun CustomUrlDownloadDialog(
    onDismiss: () -> Unit,
    onStart: (PendingDownloadAction.CustomUrl) -> Unit,
) {
    var displayName by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var maxContextText by remember { mutableStateOf("4096") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Custom .litertlm URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Direct .litertlm URL") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = maxContextText,
                    onValueChange = { maxContextText = it.filter(Char::isDigit) },
                    label = { Text("Max Context Tokens") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                shape = CircleShape,
                enabled = url.isNotBlank(),
                onClick = {
                    val maxCtx = maxContextText.toIntOrNull()?.coerceIn(1024, 32768)
                        ?: ModelEntity.DEFAULT_MAX_CONTEXT_TOKENS
                    onStart(
                        PendingDownloadAction.CustomUrl(
                            displayName = displayName.ifBlank { "LiteRT-LM Model" },
                            url = url.trim(),
                            maxContextTokens = maxCtx,
                        ),
                    )
                },
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
