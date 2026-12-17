package com.kozo.kozoedge.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import com.kozo.kozoedge.data.repository.KozoEdgeRepository
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class StorageSpaceInfo(
    val availableBytes: Long,
    val totalBytes: Long,
)

class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long,
) : Exception(
    "Insufficient storage: need ${requiredBytes / (1024 * 1024)} MB, only ${availableBytes / (1024 * 1024)} MB available.",
)

/**
 * Manages app-private storage for `.litertlm` model weights under `filesDir/models/`.
 * Never bundles model weights in the APK; validates disk space before copy/download and
 * reconciles deleted files without touching chat history.
 */
class ModelStorageManager(
    private val context: Context,
    private val repository: KozoEdgeRepository,
) {
    companion object {
        const val MODELS_DIR_NAME = "models"
        const val SAFETY_BUFFER_BYTES = 100L * 1024L * 1024L // 100 MB safety margin
    }

    val modelsDir: File
        get() = File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }

    fun targetFileForModel(modelId: String): File = File(modelsDir, "$modelId.litertlm")

    fun partialFileForModel(modelId: String): File = File(modelsDir, "$modelId.litertlm.part")

    fun getStorageSpace(): StorageSpaceInfo {
        val stat = StatFs(modelsDir.absolutePath)
        return StorageSpaceInfo(
            availableBytes = stat.availableBytes,
            totalBytes = stat.totalBytes,
        )
    }

    fun isNetworkMetered(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return cm.isActiveNetworkMetered
    }

    /**
     * Verifies all READY models still exist on disk. Any missing file is marked [ModelStatus.MISSING]
     * while preserving its display name and source URL so chats remain readable and users can re-download.
     */
    suspend fun reconcileModelFiles() = withContext(Dispatchers.IO) {
        val allModels = repository.getModels()
        for (model in allModels) {
            if (model.status == ModelStatus.READY) {
                val file = File(model.filePath)
                if (!file.exists() || !file.isFile || file.length() <= 0L) {
                    repository.updateModelStatus(model.id, ModelStatus.MISSING)
                }
            }
        }
    }

    /**
     * Imports a user-selected `.litertlm` file via Storage Access Framework [uri] into app-private
     * storage after checking available disk space.
     */
    suspend fun importLocalModel(
        uri: Uri,
        customDisplayName: String? = null,
        maxContextTokens: Int = ModelEntity.DEFAULT_MAX_CONTEXT_TOKENS,
    ): Result<ModelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val (fileName, reportedSize) = queryUriMetadata(uri)
            val resolvedName = customDisplayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: fileName.removeSuffix(".litertlm").ifBlank { "Imported Model" }

            if (reportedSize > 0L) {
                val available = getStorageSpace().availableBytes
                val required = reportedSize + SAFETY_BUFFER_BYTES
                if (available < required) {
                    throw InsufficientStorageException(required, available)
                }
            }

            val modelId = "local_${UUID.randomUUID().toString().take(8)}"
            val tempFile = partialFileForModel(modelId)
            val finalFile = targetFileForModel(modelId)

            var copiedBytes = 0L
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tempFile.outputStream().buffered(64 * 1024).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            copiedBytes += read
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("Unable to read selected file.")

                if (copiedBytes <= 0L) {
                    throw IllegalStateException("Selected model file is empty.")
                }

                if (finalFile.exists()) finalFile.delete()
                check(tempFile.renameTo(finalFile)) { "Failed to finalize imported model file." }
            } catch (e: Exception) {
                tempFile.delete()
                throw e
            }

            val entity = ModelEntity(
                id = modelId,
                displayName = resolvedName,
                filePath = finalFile.absolutePath,
                sizeBytes = copiedBytes,
                sourceUrl = null,
                status = ModelStatus.READY,
                maxContextTokens = maxContextTokens,
            )
            repository.upsertModel(entity)

            // If no global default is set yet, make the first ready model the global default.
            if (repository.getSettings().defaultModelId == null) {
                repository.setDefaultModelId(entity.id)
            }
            entity
        }
    }

    /**
     * Deletes the local `.litertlm` binary (and any `.part` file) without deleting chat history.
     * Marks the model record [ModelStatus.MISSING] if it has a `sourceUrl` (for re-download)
     * or if chats still reference it, preserving the old display name in UI banners.
     */
    suspend fun deleteModelFile(modelId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val model = repository.getModelById(modelId) ?: return@runCatching
            File(model.filePath).delete()
            partialFileForModel(modelId).delete()
            repository.updateModelStatus(modelId, ModelStatus.MISSING)
            if (repository.getSettings().defaultModelId == modelId) {
                val fallbackReady = repository.getModels().firstOrNull {
                    it.id != modelId && it.status == ModelStatus.READY && File(it.filePath).exists()
                }
                repository.setDefaultModelId(fallbackReady?.id)
            }
        }
    }

    private fun queryUriMetadata(uri: Uri): Pair<String, Long> {
        var name = "model.litertlm"
        var size = -1L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    name = cursor.getString(nameIdx) ?: name
                }
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }
}
