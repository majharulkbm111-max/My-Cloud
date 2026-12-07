package com.example.domain

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudIndexRepository
import com.example.data.local.FileCategory
import com.example.data.local.SplitPartInfo
import com.example.data.local.TransferDirection
import com.example.data.local.TransferLiveMetrics
import com.example.data.local.TransferStatus
import com.example.data.local.TransferTaskEntity
import com.example.data.local.UploadDestination
import com.example.data.prefs.AppPreferencesRepository
import com.example.data.telegram.TelegramClientManager
import com.example.data.telegram.TransferAbortException
import com.example.service.CloudTransferService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CloudTransferEngine(
    private val context: Context,
    private val telegramClient: TelegramClientManager,
    private val indexRepo: CloudIndexRepository,
    private val preferences: AppPreferencesRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val abortHandles = ConcurrentHashMap<String, () -> Unit>()

    private val _liveMetrics = MutableStateFlow<Map<String, TransferLiveMetrics>>(emptyMap())
    val liveMetrics: StateFlow<Map<String, TransferLiveMetrics>> = _liveMetrics.asStateFlow()

    private class SpeedTracker(initialBytes: Long) {
        private var windowStartMs = System.currentTimeMillis()
        private var windowStartBytes = initialBytes
        private var smoothedBps = 0.0
        private var lastDbFlushMs = 0L

        fun sample(currentBytes: Long, totalBytes: Long): Pair<TransferLiveMetrics, Boolean> {
            val now = System.currentTimeMillis()
            val dtMs = now - windowStartMs
            if (dtMs >= 500L) {
                val deltaBytes = (currentBytes - windowStartBytes).coerceAtLeast(0L)
                val instantBps = deltaBytes * 1000.0 / dtMs.toDouble()
                smoothedBps = if (smoothedBps <= 0.0) instantBps else (smoothedBps * 0.65 + instantBps * 0.35)
                windowStartMs = now
                windowStartBytes = currentBytes
            }
            val remaining = (totalBytes - currentBytes).coerceAtLeast(0L)
            val eta = if (smoothedBps > 1024.0) (remaining / smoothedBps).toLong() else -1L
            val shouldFlushDb = (now - lastDbFlushMs) >= 500L
            if (shouldFlushDb) lastDbFlushMs = now
            return TransferLiveMetrics(smoothedBps, eta) to shouldFlushDb
        }
    }

    /**
     * On app restart, recover any transfers that were interrupted while running/queued by marking
     * them PAUSED while preserving their exact saved byte offset & completed parts in Room.
     */
    fun recoverInterruptedTransfers() {
        scope.launch {
            val tasks = indexRepo.getAllTransfersOnce()
            for (t in tasks) {
                if (t.transferStatus in setOf(TransferStatus.RUNNING, TransferStatus.QUEUED, TransferStatus.FLOOD_WAIT)) {
                    indexRepo.upsertTransfer(
                        t.copy(
                            status = TransferStatus.PAUSED.name,
                            statusDetail = "Paused (resumable)",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    fun enqueueUploads(uris: List<Uri>, destination: UploadDestination) {
        scope.launch {
            CloudTransferService.startForegroundSync(context)
            for (uri in uris) {
                val meta = resolveUriMetadata(context.contentResolver, uri)
                val taskId = UUID.randomUUID().toString()
                val task = TransferTaskEntity(
                    id = taskId,
                    fileName = meta.name,
                    totalBytes = meta.size.coerceAtLeast(1L),
                    transferredBytes = 0L,
                    direction = TransferDirection.UPLOAD.name,
                    status = TransferStatus.QUEUED.name,
                    sourceUri = uri.toString(),
                    destination = destination.name,
                )
                indexRepo.upsertTransfer(task)
                launchUploadJob(task)
            }
        }
    }

    fun enqueueLocalFileUpload(file: File, mimeType: String, destination: UploadDestination) {
        scope.launch {
            CloudTransferService.startForegroundSync(context)
            val taskId = UUID.randomUUID().toString()
            val task = TransferTaskEntity(
                id = taskId,
                fileName = file.name,
                totalBytes = file.length().coerceAtLeast(1L),
                transferredBytes = 0L,
                direction = TransferDirection.UPLOAD.name,
                status = TransferStatus.QUEUED.name,
                sourceUri = Uri.fromFile(file).toString(),
                destination = destination.name,
            )
            indexRepo.upsertTransfer(task)
            launchUploadJob(task, explicitMime = mimeType)
        }
    }

    fun enqueueDownload(cloudFile: CloudFileEntity, onCompleted: ((File) -> Unit)? = null) {
        scope.launch {
            cloudFile.localPath?.let { existing ->
                val f = File(existing)
                if (f.exists() && f.length() > 0L) {
                    onCompleted?.invoke(f)
                    return@launch
                }
            }

            CloudTransferService.startForegroundSync(context)
            val taskId = UUID.randomUUID().toString()
            val parts = if (cloudFile.isSplitArchive) {
                indexRepo.decodeSplitParts(cloudFile.splitPartsJson)
            } else {
                emptyList()
            }

            val task = TransferTaskEntity(
                id = taskId,
                fileName = cloudFile.name,
                totalBytes = cloudFile.size.coerceAtLeast(1L),
                transferredBytes = 0L,
                direction = TransferDirection.DOWNLOAD.name,
                status = TransferStatus.QUEUED.name,
                totalParts = parts.size.coerceAtLeast(1),
                destination = cloudFile.destination,
                targetFileId = cloudFile.id,
                tdFileId = cloudFile.tdFileId,
                remoteFileId = cloudFile.remoteFileId,
            )
            indexRepo.upsertTransfer(task)
            launchDownloadJob(task, cloudFile, parts, onCompleted)
        }
    }

    fun pauseTransfer(taskId: String) {
        pausedIds.add(taskId)
        cancelledIds.remove(taskId)
        // Immediately abort active MTProto chunk loop
        abortHandles.remove(taskId)?.invoke()
        activeJobs.remove(taskId)?.cancel()
        clearMetrics(taskId)

        scope.launch {
            indexRepo.getTransferById(taskId)?.let { current ->
                if (current.transferStatus !in setOf(TransferStatus.COMPLETED, TransferStatus.CANCELLED)) {
                    indexRepo.upsertTransfer(
                        current.copy(
                            status = TransferStatus.PAUSED.name,
                            statusDetail = "Paused at ${current.progressPercent}%",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    suspend fun pauseAllActive() {
        val tasks = indexRepo.getAllTransfersOnce()
        for (t in tasks) {
            if (t.transferStatus in setOf(TransferStatus.RUNNING, TransferStatus.QUEUED, TransferStatus.FLOOD_WAIT)) {
                pauseTransfer(t.id)
            }
        }
    }

    fun cancelTransfer(taskId: String) {
        cancelledIds.add(taskId)
        pausedIds.remove(taskId)
        // Immediately abort active MTProto chunk loop
        abortHandles.remove(taskId)?.invoke()
        activeJobs.remove(taskId)?.cancel()
        clearMetrics(taskId)

        scope.launch {
            val current = indexRepo.getTransferById(taskId)
            if (current != null) {
                // Delete partial downloaded/staged data
                current.partialPath?.let { path ->
                    runCatching { File(path).delete() }
                }
                if (current.transferDirection == TransferDirection.DOWNLOAD) {
                    if (current.tdFileId != 0) {
                        telegramClient.deleteTdFileCache(current.tdFileId)
                    }
                    val targetFile = current.targetFileId?.let { indexRepo.getFileById(it) }
                    if (targetFile != null) {
                        val downloadsDir = File(context.filesDir, "cloud_downloads")
                        val candidate = File(downloadsDir, "${targetFile.messageId}_${targetFile.name}")
                        if (candidate.exists()) candidate.delete()
                        if (targetFile.isSplitArchive) {
                            indexRepo.decodeSplitParts(targetFile.splitPartsJson).forEach { part ->
                                if (part.tdFileId != 0) telegramClient.deleteTdFileCache(part.tdFileId)
                            }
                        }
                    }
                } else {
                    val stagingDir = File(context.cacheDir, "upload_staging")
                    stagingDir.listFiles()?.forEach { f ->
                        if (f.name.startsWith("${current.id}_")) f.delete()
                    }
                }

                indexRepo.upsertTransfer(
                    current.copy(
                        transferredBytes = 0L,
                        status = TransferStatus.CANCELLED.name,
                        statusDetail = "Cancelled & partial data deleted",
                        partialPath = null,
                        completedPartsJson = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun resumeOrRetryTransfer(task: TransferTaskEntity) {
        pausedIds.remove(task.id)
        cancelledIds.remove(task.id)
        scope.launch {
            val latest = indexRepo.getTransferById(task.id) ?: task
            CloudTransferService.startForegroundSync(context)
            val resumed = latest.copy(
                status = TransferStatus.QUEUED.name,
                errorMessage = null,
                statusDetail = "Resuming from ${latest.progressPercent}%...",
                updatedAtMillis = System.currentTimeMillis()
            )
            indexRepo.upsertTransfer(resumed)
            when (resumed.transferDirection) {
                TransferDirection.UPLOAD -> launchUploadJob(resumed)
                TransferDirection.DOWNLOAD -> {
                    val file = resumed.targetFileId?.let { indexRepo.getFileById(it) }
                    if (file != null) {
                        val parts = if (file.isSplitArchive) {
                            indexRepo.decodeSplitParts(file.splitPartsJson)
                        } else emptyList()
                        launchDownloadJob(resumed, file, parts, null)
                    } else {
                        indexRepo.upsertTransfer(
                            resumed.copy(
                                status = TransferStatus.FAILED.name,
                                errorMessage = "Indexed file metadata no longer available"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun launchUploadJob(task: TransferTaskEntity, explicitMime: String? = null) {
        pausedIds.remove(task.id)
        cancelledIds.remove(task.id)
        val job = scope.launch {
            var currentTask = task.copy(status = TransferStatus.RUNNING.name)
            indexRepo.upsertTransfer(currentTask)

            val uri = task.sourceUri?.let { Uri.parse(it) }
            if (uri == null) {
                indexRepo.upsertTransfer(
                    currentTask.copy(status = TransferStatus.FAILED.name, errorMessage = "Source URI missing")
                )
                return@launch
            }

            val stagingDir = File(context.cacheDir, "upload_staging").apply { mkdirs() }
            val stagedFile = File(stagingDir, "${task.id}_${task.fileName}")
            val tracker = SpeedTracker(currentTask.transferredBytes)

            try {
                val sha256 = copyUriToFileAndHash(uri, stagedFile) { pausedIds.contains(task.id) || cancelledIds.contains(task.id) }
                val actualSize = stagedFile.length()
                val mime = explicitMime ?: context.contentResolver.getType(uri) ?: "application/octet-stream"
                val settings = preferences.settingsFlow.first()
                val dest = runCatching { UploadDestination.valueOf(task.destination) }
                    .getOrDefault(settings.defaultDestination)
                val chatId = telegramClient.getChatIdForDestination(dest)

                if (chatId == 0L) {
                    throw IllegalStateException("Telegram storage chat not ready. Please sync or reconnect.")
                }

                val threshold = settings.splitThresholdBytes
                val chunkSize = settings.splitChunkSizeBytes.coerceAtLeast(10_000_000L)

                if (actualSize > threshold) {
                    val totalParts = ((actualSize + chunkSize - 1) / chunkSize).toInt()
                    val alreadyCompleted = indexRepo.decodeSplitParts(currentTask.completedPartsJson)
                        .toMutableList()
                    val completedIndices = alreadyCompleted.map { it.partIndex }.toSet()
                    var cumulativeBytes = alreadyCompleted.sumOf { it.sizeBytes }

                    currentTask = currentTask.copy(
                        totalBytes = actualSize,
                        transferredBytes = cumulativeBytes,
                        totalParts = totalParts,
                        currentPart = (alreadyCompleted.size + 1).coerceAtMost(totalParts),
                        statusDetail = "Part ${(alreadyCompleted.size + 1).coerceAtMost(totalParts)} / $totalParts",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    indexRepo.upsertTransfer(currentTask)

                    FileInputStream(stagedFile).use { fis ->
                        val buffer = ByteArray(1024 * 1024)
                        for (partIdx in 1..totalParts) {
                            if (pausedIds.contains(task.id) || cancelledIds.contains(task.id)) {
                                throw TransferAbortException(pausedIds.contains(task.id), cancelledIds.contains(task.id), cumulativeBytes)
                            }
                            if (partIdx in completedIndices) {
                                // Skip bytes of parts already uploaded prior to pause
                                var toSkip = chunkSize
                                while (toSkip > 0) {
                                    val skipped = fis.skip(toSkip)
                                    if (skipped <= 0) break
                                    toSkip -= skipped
                                }
                                continue
                            }

                            val partName = "${task.fileName}.mcpart${partIdx.toString().padStart(3, '0')}"
                            val partFile = File(stagingDir, "${task.id}_$partName")
                            val digest = MessageDigest.getInstance("SHA-256")
                            var written = 0L

                            FileOutputStream(partFile).use { fos ->
                                while (written < chunkSize) {
                                    val toRead = minOf(buffer.size.toLong(), chunkSize - written).toInt()
                                    val read = fis.read(buffer, 0, toRead)
                                    if (read == -1) break
                                    fos.write(buffer, 0, read)
                                    digest.update(buffer, 0, read)
                                    written += read
                                }
                            }
                            val partSha = digest.digest().joinToString("") { "%02x".format(it) }

                            val msgRes = telegramClient.uploadLocalFileAsMessage(
                                chatId = chatId,
                                localFilePath = partFile.absolutePath,
                                displayFileName = partName,
                                mimeType = "application/octet-stream",
                                caption = "MYCLOUD_PART:$partIdx/$totalParts|SHA256:$partSha",
                                sha256 = partSha,
                                onProgress = { partUploaded, _ ->
                                    val totalNow = (cumulativeBytes + partUploaded).coerceAtMost(actualSize)
                                    val (metrics, flushDb) = tracker.sample(totalNow, actualSize)
                                    updateMetrics(task.id, metrics)
                                    if (flushDb) {
                                        currentTask = currentTask.copy(
                                            transferredBytes = totalNow,
                                            currentPart = partIdx,
                                            totalParts = totalParts,
                                            statusDetail = "Part $partIdx / $totalParts",
                                            updatedAtMillis = System.currentTimeMillis()
                                        )
                                        scope.launch { indexRepo.upsertTransfer(currentTask) }
                                    }
                                },
                                onAbortSignal = { handle -> abortHandles[task.id] = handle },
                                onStatusDetail = { detail ->
                                    currentTask = currentTask.copy(statusDetail = detail, updatedAtMillis = System.currentTimeMillis())
                                    scope.launch { indexRepo.upsertTransfer(currentTask) }
                                },
                                isPaused = { pausedIds.contains(task.id) },
                                isCancelled = { cancelledIds.contains(task.id) }
                            )
                            partFile.delete()

                            val sentMsg = msgRes.getOrThrow()
                            val doc = (sentMsg.content as? TdApi.MessageDocument)?.document
                            alreadyCompleted.add(
                                SplitPartInfo(
                                    partIndex = partIdx,
                                    messageId = sentMsg.id,
                                    tdFileId = doc?.document?.id ?: 0,
                                    remoteFileId = doc?.document?.remote?.id.orEmpty(),
                                    sizeBytes = written,
                                    sha256 = partSha,
                                    partFileName = partName,
                                )
                            )
                            cumulativeBytes += written
                            currentTask = currentTask.copy(
                                transferredBytes = cumulativeBytes,
                                completedPartsJson = indexRepo.encodeSplitParts(alreadyCompleted),
                                updatedAtMillis = System.currentTimeMillis()
                            )
                            indexRepo.upsertTransfer(currentTask)
                        }
                    }

                    val manifestJson = buildSplitManifestJson(
                        name = task.fileName,
                        size = actualSize,
                        mime = mime,
                        sha256 = sha256,
                        parts = alreadyCompleted
                    )
                    val manifestFile = File(stagingDir, "${task.fileName}.mcmanifest.json")
                    manifestFile.writeText(manifestJson)

                    val manifestMsg = telegramClient.uploadLocalFileAsMessage(
                        chatId = chatId,
                        localFilePath = manifestFile.absolutePath,
                        displayFileName = manifestFile.name,
                        mimeType = "application/json",
                        caption = "MYCLOUD_SPLIT_V1:$manifestJson",
                        sha256 = sha256,
                        onProgress = { _, _ -> },
                        onAbortSignal = { handle -> abortHandles[task.id] = handle },
                        isPaused = { pausedIds.contains(task.id) },
                        isCancelled = { cancelledIds.contains(task.id) }
                    ).getOrThrow()
                    manifestFile.delete()

                    val manifestDoc = (manifestMsg.content as? TdApi.MessageDocument)?.document
                    val cloudEntity = CloudFileEntity(
                        id = "${chatId}_${manifestMsg.id}",
                        messageId = manifestMsg.id,
                        chatId = chatId,
                        destination = dest.name,
                        name = task.fileName,
                        size = actualSize,
                        mimeType = mime,
                        category = FileCategory.classify(task.fileName, mime).name,
                        dateEpochMillis = System.currentTimeMillis(),
                        tdFileId = manifestDoc?.document?.id ?: 0,
                        remoteFileId = manifestDoc?.document?.remote?.id.orEmpty(),
                        sha256 = sha256,
                        isSplitArchive = true,
                        splitPartsJson = indexRepo.encodeSplitParts(alreadyCompleted),
                    )
                    indexRepo.upsertFile(cloudEntity)
                } else {
                    val sentMsg = telegramClient.uploadLocalFileAsMessage(
                        chatId = chatId,
                        localFilePath = stagedFile.absolutePath,
                        displayFileName = task.fileName,
                        mimeType = mime,
                        caption = "",
                        sha256 = sha256,
                        onProgress = { uploaded, total ->
                            val (metrics, flushDb) = tracker.sample(uploaded, total)
                            updateMetrics(task.id, metrics)
                            if (flushDb) {
                                currentTask = currentTask.copy(
                                    totalBytes = total,
                                    transferredBytes = uploaded,
                                    statusDetail = "Uploading...",
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                                scope.launch { indexRepo.upsertTransfer(currentTask) }
                            }
                        },
                        onAbortSignal = { handle -> abortHandles[task.id] = handle },
                        onStatusDetail = { detail ->
                            currentTask = currentTask.copy(statusDetail = detail, updatedAtMillis = System.currentTimeMillis())
                            scope.launch { indexRepo.upsertTransfer(currentTask) }
                        },
                        isPaused = { pausedIds.contains(task.id) },
                        isCancelled = { cancelledIds.contains(task.id) }
                    ).getOrThrow()

                    val doc = (sentMsg.content as? TdApi.MessageDocument)?.document
                    val persistedCache = moveToDownloadsCache(stagedFile, task.fileName)

                    val cloudEntity = CloudFileEntity(
                        id = "${chatId}_${sentMsg.id}",
                        messageId = sentMsg.id,
                        chatId = chatId,
                        destination = dest.name,
                        name = task.fileName,
                        size = actualSize,
                        mimeType = mime,
                        category = FileCategory.classify(task.fileName, mime).name,
                        dateEpochMillis = System.currentTimeMillis(),
                        tdFileId = doc?.document?.id ?: 0,
                        remoteFileId = doc?.document?.remote?.id.orEmpty(),
                        localPath = persistedCache.absolutePath,
                        sha256 = sha256,
                    )
                    indexRepo.upsertFile(cloudEntity)
                }

                clearMetrics(task.id)
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        totalBytes = actualSize,
                        transferredBytes = actualSize,
                        status = TransferStatus.COMPLETED.name,
                        statusDetail = "Completed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } catch (_: TransferAbortException) {
                clearMetrics(task.id)
                // Pause/Cancel handler already persisted final state
            } catch (_: CancellationException) {
                clearMetrics(task.id)
            } catch (e: Exception) {
                clearMetrics(task.id)
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        status = TransferStatus.FAILED.name,
                        errorMessage = e.message ?: "Upload failed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } finally {
                abortHandles.remove(task.id)
                activeJobs.remove(task.id)
                if (stagedFile.exists()) stagedFile.delete()
            }
        }
        activeJobs[task.id] = job
    }

    private fun launchDownloadJob(
        task: TransferTaskEntity,
        cloudFile: CloudFileEntity,
        parts: List<SplitPartInfo>,
        onCompleted: ((File) -> Unit)?,
    ) {
        pausedIds.remove(task.id)
        cancelledIds.remove(task.id)
        val job = scope.launch {
            var currentTask = task.copy(status = TransferStatus.RUNNING.name)
            indexRepo.upsertTransfer(currentTask)

            val downloadsDir = File(context.filesDir, "cloud_downloads").apply { mkdirs() }
            val finalFile = File(downloadsDir, "${cloudFile.messageId}_${cloudFile.name}")
            val tracker = SpeedTracker(currentTask.transferredBytes)

            try {
                if (cloudFile.isSplitArchive && parts.isNotEmpty()) {
                    val sortedParts = parts.sortedBy { it.partIndex }
                    val completedPartFiles = mutableListOf<File>()
                    var cumulativeBytes = 0L

                    for ((idx, part) in sortedParts.withIndex()) {
                        if (pausedIds.contains(task.id) || cancelledIds.contains(task.id)) {
                            throw TransferAbortException(pausedIds.contains(task.id), cancelledIds.contains(task.id), cumulativeBytes)
                        }

                        val downloadedPartPath = telegramClient.downloadFileToLocal(
                            tdFileId = part.tdFileId,
                            remoteFileId = part.remoteFileId,
                            savedOffsetBytes = 0L,
                            onFileResolved = { resolvedId, remoteId, partialPath ->
                                currentTask = currentTask.copy(
                                    tdFileId = resolvedId,
                                    remoteFileId = remoteId,
                                    partialPath = partialPath ?: currentTask.partialPath
                                )
                                scope.launch { indexRepo.upsertTransfer(currentTask) }
                            },
                            onProgress = { partDl, _ ->
                                val nowBytes = (cumulativeBytes + partDl).coerceAtMost(cloudFile.size)
                                val (metrics, flushDb) = tracker.sample(nowBytes, cloudFile.size)
                                updateMetrics(task.id, metrics)
                                if (flushDb) {
                                    currentTask = currentTask.copy(
                                        transferredBytes = nowBytes,
                                        currentPart = idx + 1,
                                        totalParts = sortedParts.size,
                                        statusDetail = "Part ${idx + 1} / ${sortedParts.size}",
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                    scope.launch { indexRepo.upsertTransfer(currentTask) }
                                }
                            },
                            onAbortSignal = { handle -> abortHandles[task.id] = handle },
                            onStatusDetail = { detail ->
                                currentTask = currentTask.copy(statusDetail = detail, updatedAtMillis = System.currentTimeMillis())
                                scope.launch { indexRepo.upsertTransfer(currentTask) }
                            },
                            isPaused = { pausedIds.contains(task.id) },
                            isCancelled = { cancelledIds.contains(task.id) }
                        ).getOrThrow()

                        val partFile = File(downloadedPartPath)
                        if (part.sha256.isNotBlank()) {
                            val actualPartSha = sha256OfFile(partFile)
                            if (!actualPartSha.equals(part.sha256, ignoreCase = true)) {
                                throw IllegalStateException("Checksum mismatch on part ${part.partIndex}")
                            }
                        }
                        completedPartFiles.add(partFile)
                        cumulativeBytes += part.sizeBytes
                    }

                    currentTask = currentTask.copy(
                        statusDetail = "Rejoining ${sortedParts.size} parts...",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    indexRepo.upsertTransfer(currentTask)

                    BufferedOutputStream(FileOutputStream(finalFile)).use { bos ->
                        val buffer = ByteArray(1024 * 1024)
                        for (pf in completedPartFiles) {
                            BufferedInputStream(FileInputStream(pf)).use { bis ->
                                while (true) {
                                    val r = bis.read(buffer)
                                    if (r == -1) break
                                    bos.write(buffer, 0, r)
                                }
                            }
                        }
                    }

                    if (cloudFile.sha256.isNotBlank()) {
                        currentTask = currentTask.copy(
                            statusDetail = "Verifying SHA-256...",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        indexRepo.upsertTransfer(currentTask)
                        val joinedHash = sha256OfFile(finalFile)
                        if (!joinedHash.equals(cloudFile.sha256, ignoreCase = true)) {
                            finalFile.delete()
                            throw IllegalStateException("Final SHA-256 verification failed!")
                        }
                    }
                } else {
                    val savedOffset = currentTask.transferredBytes
                    val downloadedPath = telegramClient.downloadFileToLocal(
                        tdFileId = currentTask.tdFileId.takeIf { it != 0 } ?: cloudFile.tdFileId,
                        remoteFileId = currentTask.remoteFileId.ifBlank { cloudFile.remoteFileId },
                        savedOffsetBytes = savedOffset,
                        onFileResolved = { resolvedId, remoteId, partialPath ->
                            currentTask = currentTask.copy(
                                tdFileId = resolvedId,
                                remoteFileId = remoteId,
                                partialPath = partialPath ?: currentTask.partialPath
                            )
                            scope.launch { indexRepo.upsertTransfer(currentTask) }
                        },
                        onProgress = { dl, total ->
                            val effectiveDl = maxOf(dl, currentTask.transferredBytes).coerceAtMost(total)
                            val (metrics, flushDb) = tracker.sample(effectiveDl, total)
                            updateMetrics(task.id, metrics)
                            if (flushDb) {
                                currentTask = currentTask.copy(
                                    totalBytes = total,
                                    transferredBytes = effectiveDl,
                                    statusDetail = "Downloading...",
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                                scope.launch { indexRepo.upsertTransfer(currentTask) }
                            }
                        },
                        onAbortSignal = { handle -> abortHandles[task.id] = handle },
                        onStatusDetail = { detail ->
                            currentTask = currentTask.copy(statusDetail = detail, updatedAtMillis = System.currentTimeMillis())
                            scope.launch { indexRepo.upsertTransfer(currentTask) }
                        },
                        isPaused = { pausedIds.contains(task.id) },
                        isCancelled = { cancelledIds.contains(task.id) }
                    ).getOrThrow()

                    File(downloadedPath).copyTo(finalFile, overwrite = true)
                }

                clearMetrics(task.id)
                indexRepo.updateLocalPath(cloudFile.id, finalFile.absolutePath)
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        totalBytes = finalFile.length().coerceAtLeast(cloudFile.size),
                        transferredBytes = finalFile.length().coerceAtLeast(cloudFile.size),
                        status = TransferStatus.COMPLETED.name,
                        statusDetail = if (cloudFile.isSplitArchive) "Rejoined & SHA-256 verified" else "Downloaded",
                        partialPath = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                onCompleted?.invoke(finalFile)
            } catch (abort: TransferAbortException) {
                clearMetrics(task.id)
                if (abort.isPaused && !abort.isCancelled) {
                    val savedOffset = maxOf(currentTask.transferredBytes, abort.transferredBytes)
                    indexRepo.upsertTransfer(
                        currentTask.copy(
                            transferredBytes = savedOffset,
                            partialPath = abort.partialPath ?: currentTask.partialPath,
                            status = TransferStatus.PAUSED.name,
                            statusDetail = "Paused at ${((savedOffset.toFloat() / currentTask.totalBytes.coerceAtLeast(1L)) * 100).toInt()}%",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            } catch (_: CancellationException) {
                clearMetrics(task.id)
            } catch (e: Exception) {
                clearMetrics(task.id)
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        status = TransferStatus.FAILED.name,
                        errorMessage = e.message ?: "Download failed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } finally {
                abortHandles.remove(task.id)
                activeJobs.remove(task.id)
            }
        }
        activeJobs[task.id] = job
    }

    private fun updateMetrics(taskId: String, metrics: TransferLiveMetrics) {
        _liveMetrics.value = _liveMetrics.value + (taskId to metrics)
    }

    private fun clearMetrics(taskId: String) {
        _liveMetrics.value = _liveMetrics.value - taskId
    }

    private fun copyUriToFileAndHash(
        uri: Uri,
        destFile: File,
        isAborted: () -> Boolean,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = if (uri.scheme == "file") {
            FileInputStream(File(uri.path!!))
        } else {
            context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Unable to read selected file")
        }
        input.use { ins ->
            FileOutputStream(destFile).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    if (isAborted()) throw TransferAbortException(isPaused = true, isCancelled = false)
                    val read = ins.read(buf)
                    if (read == -1) break
                    out.write(buf, 0, read)
                    digest.update(buf, 0, read)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val r = fis.read(buf)
                if (r == -1) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun moveToDownloadsCache(staged: File, name: String): File {
        val dir = File(context.filesDir, "cloud_downloads").apply { mkdirs() }
        val target = File(dir, "${System.currentTimeMillis()}_$name")
        staged.copyTo(target, overwrite = true)
        return target
    }

    private fun buildSplitManifestJson(
        name: String,
        size: Long,
        mime: String,
        sha256: String,
        parts: List<SplitPartInfo>,
    ): String {
        val arr = JSONArray()
        for (p in parts) {
            arr.put(
                JSONObject().apply {
                    put("idx", p.partIndex)
                    put("msgId", p.messageId)
                    put("tdId", p.tdFileId)
                    put("remoteId", p.remoteFileId)
                    put("size", p.sizeBytes)
                    put("sha256", p.sha256)
                    put("partName", p.partFileName)
                }
            )
        }
        return JSONObject().apply {
            put("v", 1)
            put("name", name)
            put("size", size)
            put("mime", mime)
            put("sha256", sha256)
            put("parts", arr)
        }.toString()
    }

    private data class UriMeta(val name: String, val size: Long)

    private fun resolveUriMetadata(resolver: ContentResolver, uri: Uri): UriMeta {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: "")
            return UriMeta(f.name.ifBlank { "file" }, f.length())
        }
        var name = "file_${System.currentTimeMillis()}"
        var size = 0L
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return UriMeta(name, size)
    }
}
