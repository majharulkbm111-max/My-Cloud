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
import com.example.data.local.TransferStatus
import com.example.data.local.TransferTaskEntity
import com.example.data.local.UploadDestination
import com.example.data.prefs.AppPreferencesRepository
import com.example.data.telegram.TelegramClientManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
    private val pausedOrCancelledIds = ConcurrentHashMap.newKeySet<String>()

    fun enqueueUploads(uris: List<Uri>, destination: UploadDestination) {
        scope.launch {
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
            // Check if already cached and verified locally
            cloudFile.localPath?.let { existing ->
                val f = File(existing)
                if (f.exists() && f.length() > 0L) {
                    onCompleted?.invoke(f)
                    return@launch
                }
            }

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
            )
            indexRepo.upsertTransfer(task)
            launchDownloadJob(task, cloudFile, parts, onCompleted)
        }
    }

    fun pauseTransfer(taskId: String) {
        pausedOrCancelledIds.add(taskId)
        activeJobs[taskId]?.cancel()
        scope.launch {
            indexRepo.getTransferById(taskId)?.let {
                indexRepo.upsertTransfer(
                    it.copy(
                        status = TransferStatus.PAUSED.name,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun cancelTransfer(taskId: String) {
        pausedOrCancelledIds.add(taskId)
        activeJobs[taskId]?.cancel()
        scope.launch {
            indexRepo.getTransferById(taskId)?.let {
                indexRepo.upsertTransfer(
                    it.copy(
                        status = TransferStatus.CANCELLED.name,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun resumeOrRetryTransfer(task: TransferTaskEntity) {
        pausedOrCancelledIds.remove(task.id)
        scope.launch {
            val reset = task.copy(
                status = TransferStatus.QUEUED.name,
                errorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            indexRepo.upsertTransfer(reset)
            when (task.transferDirection) {
                TransferDirection.UPLOAD -> launchUploadJob(reset)
                TransferDirection.DOWNLOAD -> {
                    val file = task.targetFileId?.let { indexRepo.getFileById(it) }
                    if (file != null) {
                        val parts = if (file.isSplitArchive) {
                            indexRepo.decodeSplitParts(file.splitPartsJson)
                        } else emptyList()
                        launchDownloadJob(reset, file, parts, null)
                    }
                }
            }
        }
    }

    private fun launchUploadJob(task: TransferTaskEntity, explicitMime: String? = null) {
        pausedOrCancelledIds.remove(task.id)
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

            try {
                // Copy URI to local staging file while computing SHA-256
                val sha256 = copyUriToFileAndHash(uri, stagedFile)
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
                    // Large File Splitter path
                    val totalParts = ((actualSize + chunkSize - 1) / chunkSize).toInt()
                    currentTask = currentTask.copy(
                        totalBytes = actualSize,
                        totalParts = totalParts,
                        statusDetail = "Splitting into $totalParts parts...",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    indexRepo.upsertTransfer(currentTask)

                    val uploadedParts = mutableListOf<SplitPartInfo>()
                    var cumulativeBytes = 0L

                    FileInputStream(stagedFile).use { fis ->
                        val buffer = ByteArray(1024 * 1024)
                        for (partIdx in 1..totalParts) {
                            if (pausedOrCancelledIds.contains(task.id)) {
                                throw InterruptedException("Paused")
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
                                    val totalNow = cumulativeBytes + partUploaded
                                    scope.launch {
                                        indexRepo.upsertTransfer(
                                            currentTask.copy(
                                                transferredBytes = totalNow.coerceAtMost(actualSize),
                                                currentPart = partIdx,
                                                totalParts = totalParts,
                                                statusDetail = "Part $partIdx / $totalParts",
                                                updatedAtMillis = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                },
                                isPausedOrCancelled = { pausedOrCancelledIds.contains(task.id) }
                            )
                            partFile.delete()

                            val sentMsg = msgRes.getOrThrow()
                            val doc = (sentMsg.content as? TdApi.MessageDocument)?.document
                            uploadedParts.add(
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
                        }
                    }

                    // Upload manifest JSON message
                    val manifestJson = buildSplitManifestJson(
                        name = task.fileName,
                        size = actualSize,
                        mime = mime,
                        sha256 = sha256,
                        parts = uploadedParts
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
                        isPausedOrCancelled = { pausedOrCancelledIds.contains(task.id) }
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
                        splitPartsJson = indexRepo.encodeSplitParts(uploadedParts),
                    )
                    indexRepo.upsertFile(cloudEntity)
                } else {
                    // Standard single-file upload
                    val sentMsg = telegramClient.uploadLocalFileAsMessage(
                        chatId = chatId,
                        localFilePath = stagedFile.absolutePath,
                        displayFileName = task.fileName,
                        mimeType = mime,
                        caption = "MyCloud | SHA256:$sha256",
                        sha256 = sha256,
                        onProgress = { uploaded, total ->
                            scope.launch {
                                indexRepo.upsertTransfer(
                                    currentTask.copy(
                                        totalBytes = total,
                                        transferredBytes = uploaded,
                                        statusDetail = "Uploading...",
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                        },
                        isPausedOrCancelled = { pausedOrCancelledIds.contains(task.id) }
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

                indexRepo.upsertTransfer(
                    currentTask.copy(
                        totalBytes = actualSize,
                        transferredBytes = actualSize,
                        status = TransferStatus.COMPLETED.name,
                        statusDetail = "Completed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } catch (e: InterruptedException) {
                if (indexRepo.getTransferById(task.id)?.transferStatus != TransferStatus.CANCELLED) {
                    indexRepo.upsertTransfer(
                        currentTask.copy(
                            status = TransferStatus.PAUSED.name,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            } catch (e: Exception) {
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        status = TransferStatus.FAILED.name,
                        errorMessage = e.message ?: "Upload failed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } finally {
                if (stagedFile.exists()) stagedFile.delete()
                activeJobs.remove(task.id)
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
        pausedOrCancelledIds.remove(task.id)
        val job = scope.launch {
            var currentTask = task.copy(status = TransferStatus.RUNNING.name)
            indexRepo.upsertTransfer(currentTask)

            val downloadsDir = File(context.filesDir, "cloud_downloads").apply { mkdirs() }
            val finalFile = File(downloadsDir, "${cloudFile.messageId}_${cloudFile.name}")

            try {
                if (cloudFile.isSplitArchive && parts.isNotEmpty()) {
                    var cumulativeBytes = 0L
                    val partLocalFiles = mutableListOf<File>()

                    for ((idx, part) in parts.sortedBy { it.partIndex }.withIndex()) {
                        if (pausedOrCancelledIds.contains(task.id)) throw InterruptedException("Paused")

                        val downloadedPartPath = telegramClient.downloadFileToLocal(
                            tdFileId = part.tdFileId,
                            onProgress = { partDl, _ ->
                                val nowBytes = cumulativeBytes + partDl
                                scope.launch {
                                    indexRepo.upsertTransfer(
                                        currentTask.copy(
                                            transferredBytes = nowBytes.coerceAtMost(cloudFile.size),
                                            currentPart = idx + 1,
                                            totalParts = parts.size,
                                            statusDetail = "Part ${idx + 1} / ${parts.size}",
                                            updatedAtMillis = System.currentTimeMillis()
                                        )
                                    )
                                }
                            },
                            isPausedOrCancelled = { pausedOrCancelledIds.contains(task.id) }
                        ).getOrThrow()

                        val partFile = File(downloadedPartPath)
                        if (part.sha256.isNotBlank()) {
                            val actualPartSha = sha256OfFile(partFile)
                            if (!actualPartSha.equals(part.sha256, ignoreCase = true)) {
                                throw IllegalStateException("Checksum mismatch on part ${part.partIndex}")
                            }
                        }
                        partLocalFiles.add(partFile)
                        cumulativeBytes += part.sizeBytes
                    }

                    // Rejoin all verified parts into finalFile
                    indexRepo.upsertTransfer(
                        currentTask.copy(
                            statusDetail = "Rejoining ${parts.size} parts...",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                    BufferedOutputStream(FileOutputStream(finalFile)).use { bos ->
                        val buffer = ByteArray(1024 * 1024)
                        for (pf in partLocalFiles) {
                            BufferedInputStream(FileInputStream(pf)).use { bis ->
                                while (true) {
                                    val r = bis.read(buffer)
                                    if (r == -1) break
                                    bos.write(buffer, 0, r)
                                }
                            }
                        }
                    }

                    // Verify full file SHA-256
                    if (cloudFile.sha256.isNotBlank()) {
                        indexRepo.upsertTransfer(
                            currentTask.copy(
                                statusDetail = "Verifying SHA-256...",
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                        val joinedHash = sha256OfFile(finalFile)
                        if (!joinedHash.equals(cloudFile.sha256, ignoreCase = true)) {
                            finalFile.delete()
                            throw IllegalStateException("Final SHA-256 verification failed!")
                        }
                    }
                } else {
                    val downloadedPath = telegramClient.downloadFileToLocal(
                        tdFileId = cloudFile.tdFileId,
                        onProgress = { dl, total ->
                            scope.launch {
                                indexRepo.upsertTransfer(
                                    currentTask.copy(
                                        totalBytes = total,
                                        transferredBytes = dl,
                                        statusDetail = "Downloading...",
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                        },
                        isPausedOrCancelled = { pausedOrCancelledIds.contains(task.id) }
                    ).getOrThrow()

                    File(downloadedPath).copyTo(finalFile, overwrite = true)
                }

                indexRepo.updateLocalPath(cloudFile.id, finalFile.absolutePath)
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        totalBytes = finalFile.length().coerceAtLeast(cloudFile.size),
                        transferredBytes = finalFile.length().coerceAtLeast(cloudFile.size),
                        status = TransferStatus.COMPLETED.name,
                        statusDetail = if (cloudFile.isSplitArchive) "Rejoined & SHA-256 verified" else "Downloaded",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
                onCompleted?.invoke(finalFile)
            } catch (e: InterruptedException) {
                if (indexRepo.getTransferById(task.id)?.transferStatus != TransferStatus.CANCELLED) {
                    indexRepo.upsertTransfer(
                        currentTask.copy(
                            status = TransferStatus.PAUSED.name,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            } catch (e: Exception) {
                indexRepo.upsertTransfer(
                    currentTask.copy(
                        status = TransferStatus.FAILED.name,
                        errorMessage = e.message ?: "Download failed",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            } finally {
                activeJobs.remove(task.id)
            }
        }
        activeJobs[task.id] = job
    }

    private fun copyUriToFileAndHash(uri: Uri, destFile: File): String {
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
