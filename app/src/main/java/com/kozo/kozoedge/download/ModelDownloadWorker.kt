package com.kozo.kozoedge.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kozo.kozoedge.KozoEdgeApplication
import com.kozo.kozoedge.R
import com.kozo.kozoedge.data.db.ModelEntity
import com.kozo.kozoedge.data.db.ModelStatus
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class DownloadProgressSnapshot(
    val modelId: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val percent: Int,
    val state: WorkInfo.State,
)

/**
 * WorkManager worker performing HTTP `Range` resumable `.litertlm` downloads into app-private
 * storage with foreground progress notifications and storage-space verification.
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_MODEL_ID = "model_id"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_SOURCE_URL = "source_url"
        const val KEY_TARGET_PATH = "target_path"
        const val KEY_PART_PATH = "part_path"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_PERCENT = "percent"
        const val KEY_ERROR_MESSAGE = "error_message"

        const val CHANNEL_ID = "kozoedge_model_downloads"
        const val WORK_TAG_PREFIX = "model_download_"

        fun uniqueWorkName(modelId: String): String = "$WORK_TAG_PREFIX$modelId"

        fun enqueueDownload(
            context: Context,
            model: ModelEntity,
            partFilePath: String,
            allowMetered: Boolean,
        ) {
            val networkType = if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresStorageNotLow(true)
                .build()

            val input = workDataOf(
                KEY_MODEL_ID to model.id,
                KEY_DISPLAY_NAME to model.displayName,
                KEY_SOURCE_URL to (model.sourceUrl ?: ""),
                KEY_TARGET_PATH to model.filePath,
                KEY_PART_PATH to partFilePath,
            )

            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(constraints)
                .setInputData(input)
                .addTag(WORK_TAG_PREFIX)
                .addTag(uniqueWorkName(model.id))
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(model.id),
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancelDownload(context: Context, modelId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(modelId))
        }

        fun observeDownloads(context: Context): Flow<Map<String, DownloadProgressSnapshot>> {
            return WorkManager.getInstance(context)
                .getWorkInfosByTagFlow(WORK_TAG_PREFIX)
                .map { infos ->
                    buildMap {
                        for (info in infos) {
                            val modelIdTag = info.tags
                                .firstOrNull { it.startsWith(WORK_TAG_PREFIX) && it != WORK_TAG_PREFIX }
                                ?.removePrefix(WORK_TAG_PREFIX)
                                ?: continue
                            val progress = info.progress
                            put(
                                modelIdTag,
                                DownloadProgressSnapshot(
                                    modelId = modelIdTag,
                                    bytesDownloaded = progress.getLong(KEY_BYTES_DOWNLOADED, 0L),
                                    totalBytes = progress.getLong(KEY_TOTAL_BYTES, -1L),
                                    percent = progress.getInt(KEY_PERCENT, 0),
                                    state = info.state,
                                ),
                            )
                        }
                    }
                }
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val modelId = inputData.getString(KEY_MODEL_ID).orEmpty()
        val displayName = inputData.getString(KEY_DISPLAY_NAME).orEmpty().ifBlank { "Model" }
        val sourceUrl = inputData.getString(KEY_SOURCE_URL).orEmpty()
        val targetPath = inputData.getString(KEY_TARGET_PATH).orEmpty()
        val partPath = inputData.getString(KEY_PART_PATH).orEmpty()

        if (modelId.isBlank() || sourceUrl.isBlank() || targetPath.isBlank() || partPath.isBlank()) {
            return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to "Invalid download parameters"))
        }

        val app = applicationContext as? KozoEdgeApplication
        val repository = app?.container?.repository

        val targetFile = File(targetPath)
        val partFile = File(partPath)
        targetFile.parentFile?.mkdirs()

        ensureNotificationChannel()
        val notificationId = modelId.hashCode()

        var connection: HttpURLConnection? = null
        try {
            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            connection = openConnectionFollowingRedirects(
                initialUrl = sourceUrl,
                existingBytes = existingBytes,
            )

            val responseCode = connection.responseCode
            val resumeAccepted = responseCode == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L

            if (responseCode != HttpURLConnection.HTTP_OK && !resumeAccepted) {
                if (responseCode == 416 && existingBytes > 0L) {
                    // Range not satisfiable: clear corrupt partial file and retry from byte 0.
                    partFile.delete()
                    return@withContext Result.retry()
                }
                throw IOException("Server returned HTTP $responseCode")
            }

            val contentLength = connection.contentLengthLong
            val totalBytes = when {
                resumeAccepted && contentLength > 0L -> existingBytes + contentLength
                !resumeAccepted && contentLength > 0L -> contentLength
                else -> -1L
            }

            // Verify available disk space before writing.
            if (totalBytes > 0L) {
                val remainingNeeded = (totalBytes - if (resumeAccepted) existingBytes else 0L) +
                    ModelStorageManager.SAFETY_BUFFER_BYTES
                val available = StatFs(targetFile.parentFile!!.absolutePath).availableBytes
                if (available < remainingNeeded) {
                    throw InsufficientStorageException(remainingNeeded, available)
                }
            }

            var downloadedBytes = if (resumeAccepted) existingBytes else 0L
            var lastNotifyMs = 0L

            setForeground(createForegroundInfo(notificationId, displayName, downloadedBytes, totalBytes))

            connection.inputStream.use { input ->
                FileOutputStream(partFile, resumeAccepted).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (isStopped) {
                            // Keep `.part` file intact so future download resumes via HTTP Range!
                            return@withContext Result.failure(workDataOf(KEY_ERROR_MESSAGE to "Paused/Cancelled"))
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val now = System.currentTimeMillis()
                        if (now - lastNotifyMs >= 450L) {
                            lastNotifyMs = now
                            val percent = computePercent(downloadedBytes, totalBytes)
                            setProgress(
                                workDataOf(
                                    KEY_BYTES_DOWNLOADED to downloadedBytes,
                                    KEY_TOTAL_BYTES to totalBytes,
                                    KEY_PERCENT to percent,
                                ),
                            )
                            setForeground(
                                createForegroundInfo(notificationId, displayName, downloadedBytes, totalBytes),
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                throw IOException("Could not move downloaded model into place.")
            }

            repository?.updateModelDownloadResult(
                id = modelId,
                filePath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                status = ModelStatus.READY,
            )
            if (repository != null && repository.getSettings().defaultModelId == null) {
                repository.setDefaultModelId(modelId)
            }

            setProgress(
                workDataOf(
                    KEY_BYTES_DOWNLOADED to targetFile.length(),
                    KEY_TOTAL_BYTES to targetFile.length(),
                    KEY_PERCENT to 100,
                ),
            )
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: InsufficientStorageException) {
            repository?.updateModelStatus(modelId, ModelStatus.MISSING)
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to (e.message ?: "Insufficient storage")))
        } catch (e: Exception) {
            repository?.updateModelStatus(modelId, ModelStatus.MISSING)
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to (e.message ?: "Download failed")))
        } finally {
            connection?.disconnect()
        }
    }

    private fun openConnectionFollowingRedirects(
        initialUrl: String,
        existingBytes: Long,
        maxRedirects: Int = 6,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(maxRedirects + 1) { hop ->
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "KozoEdge-Android/1.0")
                if (existingBytes > 0L) {
                    setRequestProperty("Range", "bytes=$existingBytes-")
                }
            }
            val code = conn.responseCode
            val isRedirect = code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            if (!isRedirect) {
                return conn
            }
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank()) {
                throw IOException("HTTP $code redirect missing Location header")
            }
            if (hop == maxRedirects) {
                throw IOException("Too many HTTP redirects while downloading model")
            }
            currentUrl = URL(URL(currentUrl), location).toString()
        }
        throw IOException("Redirect loop exhausted")
    }

    private fun computePercent(downloaded: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = applicationContext.getString(R.string.download_channel_description)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        displayName: String,
        downloadedBytes: Long,
        totalBytes: Long,
    ): ForegroundInfo {
        val percent = computePercent(downloadedBytes, totalBytes)
        val indeterminate = totalBytes <= 0L
        val cancelPendingIntent = WorkManager.getInstance(applicationContext)
            .createCancelPendingIntent(id)

        val downloadedMb = downloadedBytes / (1024 * 1024)
        val subtitle = if (totalBytes > 0L) {
            val totalMb = totalBytes / (1024 * 1024)
            "$downloadedMb MB / $totalMb MB ($percent%)"
        } else {
            "$downloadedMb MB downloaded"
        }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $displayName")
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, indeterminate)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Pause", cancelPendingIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }
}
