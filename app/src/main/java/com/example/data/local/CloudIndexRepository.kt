package com.example.data.local

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow

class CloudIndexRepository(
    private val fileDao: CloudFileDao,
    private val transferDao: TransferTaskDao,
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val splitListType = Types.newParameterizedType(List::class.java, SplitPartInfo::class.java)
    private val splitAdapter = moshi.adapter<List<SplitPartInfo>>(splitListType)

    val allFiles: Flow<List<CloudFileEntity>> = fileDao.observeAllFiles()
    val favorites: Flow<List<CloudFileEntity>> = fileDao.observeFavorites()
    val allTransfers: Flow<List<TransferTaskEntity>> = transferDao.observeAllTransfers()

    suspend fun getAllFilesOnce(): List<CloudFileEntity> = fileDao.getAllFilesOnce()

    suspend fun getFileById(id: String): CloudFileEntity? = fileDao.getById(id)

    suspend fun upsertFile(file: CloudFileEntity) = fileDao.upsert(file)

    suspend fun upsertFiles(files: List<CloudFileEntity>) = fileDao.upsertAll(files)

    suspend fun toggleFavorite(file: CloudFileEntity) = fileDao.setFavorite(file.id, !file.favorite)

    suspend fun updateLocalPath(id: String, path: String?) = fileDao.updateLocalPath(id, path)

    suspend fun updatePlaybackProgress(id: String, positionMs: Long, durationMs: Long) =
        fileDao.updatePlaybackProgress(id, positionMs, durationMs)

    suspend fun markMissing(id: String, missing: Boolean) = fileDao.markMissing(id, missing)

    suspend fun deleteFile(id: String) = fileDao.deleteById(id)

    suspend fun clearIndex() = fileDao.deleteAll()

    suspend fun getAllTransfersOnce(): List<TransferTaskEntity> = transferDao.getAllOnce()

    suspend fun upsertTransfer(task: TransferTaskEntity) = transferDao.upsert(task)

    suspend fun getTransferById(id: String): TransferTaskEntity? = transferDao.getById(id)

    suspend fun deleteTransferById(id: String) = transferDao.deleteById(id)

    suspend fun clearCompletedTransfers() = transferDao.clearCompletedHistory()

    fun encodeSplitParts(parts: List<SplitPartInfo>): String = splitAdapter.toJson(parts)

    fun decodeSplitParts(json: String?): List<SplitPartInfo> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching { splitAdapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())
    }
}
