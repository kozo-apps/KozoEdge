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
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class StorageSpaceInfo(
    val availableBytes: Long,
    val totalBytes: Long,
)

data class CopiedAttachment(
    val filePath: String,
    val displayName: String,
    val isImage: Boolean,
    val textExcerpt: String? = null,
    val sizeBytes: Long = 0L,
)

class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long,
) : Exception(
    "Insufficient storage: need ${requiredBytes / (1024 * 1024)} MB, only ${availableBytes / (1024 * 1024)} MB available.",
)

/**
 * Manages app-private storage for `.litertlm` model weights under `filesDir/models/` and
 * chat attachments under `filesDir/attachments/`.
 */
class ModelStorageManager(
    private val context: Context,
    private val repository: KozoEdgeRepository,
) {
    companion object {
        const val MODELS_DIR_NAME = "models"
        const val ATTACHMENTS_DIR_NAME = "attachments"
        const val SAFETY_BUFFER_BYTES = 100L * 1024L * 1024L // 100 MB safety margin
        const val MAX_TEXT_ATTACHMENT_BYTES = 16 * 1024
    }

    val modelsDir: File
        get() = File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }

    val attachmentsDir: File
        get() = File(context.filesDir, ATTACHMENTS_DIR_NAME).apply { mkdirs() }

    fun targetFileForModel(modelId: String): File = File(modelsDir, "$modelId.litertlm")

    fun partialFileForModel(modelId: String): File = File(modelsDir, "$modelId.litertlm.part")

    fun getStorageSpace(): StorageSpaceInfo {
        val stat = StatFs(modelsDir.absolutePath)
        return StorageSpaceInfo(
            availableBytes = stat.availableBytes,
            totalBytes = stat.totalBytes,
        )
    }

    fun totalInstalledModelBytes(): Long {
        return modelsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".litertlm") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    fun isNetworkMetered(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return cm.isActiveNetworkMetered
    }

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

            val lowerName = fileName.lowercase(Locale.US)
            val supportsThinking = lowerName.contains("qwen3") ||
                lowerName.contains("r1") ||
                lowerName.contains("think") ||
                lowerName.contains("gemma-4") ||
                lowerName.contains("gemma4") ||
                lowerName.contains("lfm3")
            val supportsVision = lowerName.contains("vl") ||
                lowerName.contains("vision") ||
                lowerName.contains("gemma-4") ||
                lowerName.contains("gemma4") ||
                lowerName.contains("gemma3n")
            val minRamGb = when {
                copiedBytes >= 5_000_000_000L -> 12
                copiedBytes >= 2_400_000_000L -> 8
                copiedBytes >= 1_200_000_000L -> 6
                else -> 4
            }

            val entity = ModelEntity(
                id = modelId,
                displayName = resolvedName,
                filePath = finalFile.absolutePath,
                sizeBytes = copiedBytes,
                sourceUrl = null,
                status = ModelStatus.READY,
                maxContextTokens = maxContextTokens,
                supportsThinking = supportsThinking,
                supportsVision = supportsVision,
                minRamGb = minRamGb,
            )
            repository.upsertModel(entity)

            if (repository.getSettings().defaultModelId == null) {
                repository.setDefaultModelId(entity.id)
            }
            entity
        }
    }

    /**
     * Copies a user-selected image into app-private storage (`filesDir/attachments/`) or reads a
     * bounded UTF-8 text excerpt (up to 16 KB) for text/code files.
     */
    suspend fun copyAttachmentToPrivateStorage(uri: Uri): Result<CopiedAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            val (rawName, _) = queryUriMetadata(uri)
            val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
            val ext = rawName.substringAfterLast('.', "").lowercase(Locale.US)
            val isImage = mimeType.startsWith("image/") ||
                ext in setOf("png", "jpg", "jpeg", "webp", "bmp")

            if (isImage) {
                val safeExt = ext.ifBlank { "jpg" }
                val targetFile = File(attachmentsDir, "img_${UUID.randomUUID().toString().take(8)}.$safeExt")
                var total = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    targetFile.outputStream().buffered(32 * 1024).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            total += read
                        }
                        output.flush()
                    }
                } ?: throw IllegalStateException("Unable to read selected image.")
                CopiedAttachment(
                    filePath = targetFile.absolutePath,
                    displayName = rawName,
                    isImage = true,
                    textExcerpt = null,
                    sizeBytes = total,
                )
            } else {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(MAX_TEXT_ATTACHMENT_BYTES)
                    var offset = 0
                    while (offset < buffer.size) {
                        val read = input.read(buffer, offset, buffer.size - offset)
                        if (read <= 0) break
                        offset += read
                    }
                    buffer.copyOf(offset)
                } ?: throw IllegalStateException("Unable to read selected file.")

                val targetFile = File(attachmentsDir, "doc_${UUID.randomUUID().toString().take(8)}_${rawName.take(40)}")
                targetFile.writeBytes(bytes)
                CopiedAttachment(
                    filePath = targetFile.absolutePath,
                    displayName = rawName,
                    isImage = false,
                    textExcerpt = bytes.toString(Charsets.UTF_8),
                    sizeBytes = bytes.size.toLong(),
                )
            }
        }
    }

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
        var name = "attachment"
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
