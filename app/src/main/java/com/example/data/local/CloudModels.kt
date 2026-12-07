package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.squareup.moshi.JsonClass

enum class FileCategory {
    PHOTOS,
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    ARCHIVES,
    OTHER;

    companion object {
        fun classify(fileName: String, mimeType: String): FileCategory {
            val lowerName = fileName.lowercase()
            val lowerMime = mimeType.lowercase()
            val ext = lowerName.substringAfterLast('.', "")

            return when {
                lowerMime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp", "svg") -> PHOTOS
                lowerMime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v") -> VIDEOS
                lowerMime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "flac", "ogg", "wav", "opus") -> AUDIO
                ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "mcpart") ||
                    lowerMime.contains("zip") || lowerMime.contains("compressed") -> ARCHIVES
                lowerMime.startsWith("application/pdf") || lowerMime.startsWith("text/") ||
                    ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "json", "xml", "epub") -> DOCUMENTS
                else -> OTHER
            }
        }
    }
}

enum class UploadDestination {
    MY_CLOUD_CHANNEL,
    SAVED_MESSAGES,
}

enum class TransferDirection {
    UPLOAD,
    DOWNLOAD,
}

enum class TransferStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
    FLOOD_WAIT,
}

@JsonClass(generateAdapter = true)
data class SplitPartInfo(
    val partIndex: Int,
    val messageId: Long,
    val tdFileId: Int,
    val remoteFileId: String,
    val sizeBytes: Long,
    val sha256: String,
    val partFileName: String,
)

data class TransferLiveMetrics(
    val speedBytesPerSec: Double = 0.0,
    val etaSeconds: Long = -1L,
)

@Entity(tableName = "cloud_files")
data class CloudFileEntity(
    @PrimaryKey val id: String,
    val messageId: Long,
    val chatId: Long,
    val destination: String,
    val name: String,
    val size: Long,
    val mimeType: String,
    val category: String,
    val dateEpochMillis: Long,
    val favorite: Boolean = false,
    val tdFileId: Int = 0,
    val remoteFileId: String = "",
    val localPath: String? = null,
    val thumbnailPath: String? = null,
    val sha256: String = "",
    val isSplitArchive: Boolean = false,
    val splitPartsJson: String? = null,
    val lastPlaybackPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isMissingOnTelegram: Boolean = false,
) {
    val fileCategory: FileCategory
        get() = runCatching { FileCategory.valueOf(category) }.getOrDefault(FileCategory.OTHER)

    val uploadDestination: UploadDestination
        get() = runCatching { UploadDestination.valueOf(destination) }
            .getOrDefault(UploadDestination.MY_CLOUD_CHANNEL)
}

@Entity(tableName = "transfer_tasks")
data class TransferTaskEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val direction: String,
    val status: String,
    val currentPart: Int = 1,
    val totalParts: Int = 1,
    val statusDetail: String = "",
    val errorMessage: String? = null,
    val sourceUri: String? = null,
    val destination: String = UploadDestination.MY_CLOUD_CHANNEL.name,
    val targetFileId: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val tdFileId: Int = 0,
    val remoteFileId: String = "",
    val partialPath: String? = null,
    val completedPartsJson: String? = null,
) {
    val progressFraction: Float
        get() = if (totalBytes <= 0L) 0f else (transferredBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val transferStatus: TransferStatus
        get() = runCatching { TransferStatus.valueOf(status) }.getOrDefault(TransferStatus.QUEUED)

    val transferDirection: TransferDirection
        get() = runCatching { TransferDirection.valueOf(direction) }.getOrDefault(TransferDirection.UPLOAD)
}
