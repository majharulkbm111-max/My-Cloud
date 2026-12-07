package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MyCloudApplication
import com.example.data.local.CloudFileEntity
import com.example.data.local.FileCategory
import com.example.data.local.SplitPartInfo
import com.example.data.local.TransferLiveMetrics
import com.example.data.local.TransferTaskEntity
import com.example.data.local.UploadDestination
import com.example.data.telegram.TelegramAuthState
import com.example.data.telegram.TelegramConnectionState
import com.example.data.telegram.TelegramUserInfo
import com.example.domain.DuplicateGroup
import com.example.domain.ZipAndFileTools
import com.example.domain.ZipPreviewEntry
import com.example.localization.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

enum class SortOrder {
    DATE_DESC,
    NAME_ASC,
    SIZE_DESC,
}

enum class MediaTab {
    PHOTOS,
    VIDEOS,
    AUDIO,
}

data class FilesFilterState(
    val query: String = "",
    val selectedCategory: FileCategory? = null,
    val sortOrder: SortOrder = SortOrder.DATE_DESC,
    val onlyFavorites: Boolean = false,
    val onlySplit: Boolean = false,
    val onlyMissing: Boolean = false,
    val isGridView: Boolean = false,
)

class MyCloudViewModel(application: Application) : AndroidViewModel(application) {

    private val app: MyCloudApplication
        get() = getApplication()

    private val secureVault get() = app.secureVault
    private val preferences get() = app.preferences
    private val indexRepo get() = app.indexRepo
    private val telegramClient get() = app.telegramClient
    private val transferEngine get() = app.transferEngine

    val authState: StateFlow<TelegramAuthState> = telegramClient.authState
    val authError: StateFlow<String?> = telegramClient.authError
    val connectionState: StateFlow<TelegramConnectionState> = telegramClient.connectionState
    val currentUser: StateFlow<TelegramUserInfo?> = telegramClient.currentUser
    val floodWaitSeconds: StateFlow<Int> = telegramClient.floodWaitSeconds
    val liveMetrics: StateFlow<Map<String, TransferLiveMetrics>> = transferEngine.liveMetrics

    val settings: StateFlow<com.example.data.prefs.UserSettings> = preferences.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        com.example.data.prefs.UserSettings()
    )

    val allFiles: StateFlow<List<CloudFileEntity>> = indexRepo.allFiles.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val favoriteFiles: StateFlow<List<CloudFileEntity>> = indexRepo.favorites.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val transfers: StateFlow<List<TransferTaskEntity>> = indexRepo.allTransfers.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _filterState = MutableStateFlow(FilesFilterState())
    val filterState: StateFlow<FilesFilterState> = _filterState.asStateFlow()

    val filteredFiles: StateFlow<List<CloudFileEntity>> = combine(allFiles, _filterState) { files, filter ->
        files.filter { file ->
            val matchesQuery = filter.query.isBlank() ||
                file.name.contains(filter.query, ignoreCase = true)
            val matchesCat = filter.selectedCategory == null || file.fileCategory == filter.selectedCategory
            val matchesFav = !filter.onlyFavorites || file.favorite
            val matchesSplit = !filter.onlySplit || file.isSplitArchive
            val matchesMissing = !filter.onlyMissing || file.isMissingOnTelegram
            matchesQuery && matchesCat && matchesFav && matchesSplit && matchesMissing
        }.let { list ->
            when (filter.sortOrder) {
                SortOrder.DATE_DESC -> list.sortedByDescending { it.dateEpochMillis }
                SortOrder.NAME_ASC -> list.sortedBy { it.name.lowercase() }
                SortOrder.SIZE_DESC -> list.sortedByDescending { it.size }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Protected mode lock state
    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    // Status message / snackbar
    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    // Viewer states
    private val _photoViewerFiles = MutableStateFlow<Pair<List<CloudFileEntity>, Int>?>(null)
    val photoViewerFiles: StateFlow<Pair<List<CloudFileEntity>, Int>?> = _photoViewerFiles.asStateFlow()

    private val _videoPlayerFile = MutableStateFlow<CloudFileEntity?>(null)
    val videoPlayerFile: StateFlow<CloudFileEntity?> = _videoPlayerFile.asStateFlow()

    private val _activeAudioFile = MutableStateFlow<CloudFileEntity?>(null)
    val activeAudioFile: StateFlow<CloudFileEntity?> = _activeAudioFile.asStateFlow()

    private val _audioQueue = MutableStateFlow<List<CloudFileEntity>>(emptyList())
    val audioQueue: StateFlow<List<CloudFileEntity>> = _audioQueue.asStateFlow()

    private val _pdfViewerFile = MutableStateFlow<Pair<CloudFileEntity, File>?>(null)
    val pdfViewerFile: StateFlow<Pair<CloudFileEntity, File>?> = _pdfViewerFile.asStateFlow()

    private val _zipPreviewState = MutableStateFlow<Triple<CloudFileEntity, File, List<ZipPreviewEntry>>?>(null)
    val zipPreviewState: StateFlow<Triple<CloudFileEntity, File, List<ZipPreviewEntry>>?> = _zipPreviewState.asStateFlow()

    private val _selectedInfoFile = MutableStateFlow<CloudFileEntity?>(null)
    val selectedInfoFile: StateFlow<CloudFileEntity?> = _selectedInfoFile.asStateFlow()

    private val _pendingDeleteFile = MutableStateFlow<CloudFileEntity?>(null)
    val pendingDeleteFile: StateFlow<CloudFileEntity?> = _pendingDeleteFile.asStateFlow()

    private val _pendingCancelTransfer = MutableStateFlow<TransferTaskEntity?>(null)
    val pendingCancelTransfer: StateFlow<TransferTaskEntity?> = _pendingCancelTransfer.asStateFlow()

    private val _duplicateGroups = MutableStateFlow<List<DuplicateGroup>?>(null)
    val duplicateGroups: StateFlow<List<DuplicateGroup>?> = _duplicateGroups.asStateFlow()

    init {
        viewModelScope.launch {
            val s = preferences.settingsFlow.first()
            if (s.pinEnabled && secureVault.hasPin()) {
                _isAppLocked.value = true
            }
        }
    }

    // Auth actions
    fun submitApiCredentials(apiId: Int, apiHash: String) {
        viewModelScope.launch {
            telegramClient.saveAndInitializeCredentials(apiId, apiHash)
        }
    }

    fun resetApiCredentials() {
        viewModelScope.launch {
            telegramClient.resetCredentials()
        }
    }

    fun submitPhoneNumber(phone: String) {
        viewModelScope.launch {
            telegramClient.submitPhoneNumber(phone)
        }
    }

    fun submitAuthCode(code: String) {
        viewModelScope.launch {
            telegramClient.submitAuthCode(code)
        }
    }

    fun submitTwoFactorPassword(password: String) {
        viewModelScope.launch {
            telegramClient.submitTwoFactorPassword(password)
        }
    }

    fun logout() {
        viewModelScope.launch {
            telegramClient.logout()
        }
    }

    // Sync & Verification
    fun syncChannel() {
        viewModelScope.launch {
            _isSyncing.value = true
            val res = telegramClient.syncStorageChannels()
            _isSyncing.value = false
            res.onSuccess { count ->
                _bannerMessage.value = "Synced $count items from Telegram"
            }.onFailure { err ->
                _bannerMessage.value = err.message ?: "Sync failed"
            }
        }
    }

    fun detectMissingFiles() {
        viewModelScope.launch {
            _isSyncing.value = true
            var missingCount = 0
            val files = indexRepo.getAllFilesOnce()
            for (file in files) {
                val exists = telegramClient.verifyMessageExists(file.chatId, file.messageId)
                indexRepo.markMissing(file.id, !exists)
                if (!exists) missingCount++
            }
            _isSyncing.value = false
            _bannerMessage.value = if (missingCount == 0) {
                "All ${files.size} indexed files verified on Telegram"
            } else {
                "Detected $missingCount missing file(s) on Telegram"
            }
        }
    }

    // Upload & Transfer actions
    fun uploadUris(uris: List<Uri>, destination: UploadDestination? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val dest = destination ?: settings.value.defaultDestination
            transferEngine.enqueueUploads(uris, dest)
            _bannerMessage.value = "Queued ${uris.size} file(s) for upload"
        }
    }

    fun createAndUploadZip(uris: List<Uri>, archiveName: String) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val res = ZipAndFileTools.createZipFromUris(getApplication(), uris, archiveName)
            res.onSuccess { zipFile ->
                transferEngine.enqueueLocalFileUpload(
                    file = zipFile,
                    mimeType = "application/zip",
                    destination = settings.value.defaultDestination
                )
                _bannerMessage.value = "Created ${zipFile.name} & queued upload"
            }.onFailure {
                _bannerMessage.value = it.message ?: "ZIP creation failed"
            }
        }
    }

    fun downloadFile(file: CloudFileEntity) {
        transferEngine.enqueueDownload(file) { localFile ->
            _bannerMessage.value = "Downloaded ${file.name} (${ZipAndFileTools.formatBytes(localFile.length())})"
        }
    }

    fun pauseTransfer(taskId: String) = transferEngine.pauseTransfer(taskId)
    fun resumeTransfer(task: TransferTaskEntity) = transferEngine.resumeOrRetryTransfer(task)

    fun requestCancelTransfer(task: TransferTaskEntity) {
        _pendingCancelTransfer.value = task
    }

    fun dismissCancelTransferDialog() {
        _pendingCancelTransfer.value = null
    }

    fun confirmCancelTransfer(task: TransferTaskEntity) {
        _pendingCancelTransfer.value = null
        transferEngine.cancelTransfer(task.id)
    }

    fun clearTransferHistory() {
        viewModelScope.launch { indexRepo.clearCompletedTransfers() }
    }

    // File actions & Viewers
    fun toggleFavorite(file: CloudFileEntity) {
        viewModelScope.launch { indexRepo.toggleFavorite(file) }
    }

    fun requestDelete(file: CloudFileEntity) {
        if (settings.value.confirmBeforeDelete) {
            _pendingDeleteFile.value = file
        } else {
            confirmDelete(file)
        }
    }

    fun dismissDeleteDialog() {
        _pendingDeleteFile.value = null
    }

    fun confirmDelete(file: CloudFileEntity) {
        _pendingDeleteFile.value = null
        viewModelScope.launch {
            if (file.isSplitArchive) {
                val parts = indexRepo.decodeSplitParts(file.splitPartsJson)
                for (p in parts) {
                    telegramClient.deleteCloudMessage(file.chatId, p.messageId)
                }
            }
            telegramClient.deleteCloudMessage(file.chatId, file.messageId)
            file.localPath?.let { path -> runCatching { File(path).delete() } }
            indexRepo.deleteFile(file.id)
            if (_selectedInfoFile.value?.id == file.id) _selectedInfoFile.value = null
            _bannerMessage.value = "Deleted ${file.name}"
        }
    }

    fun openFile(file: CloudFileEntity) {
        val local = file.localPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        if (local == null) {
            _bannerMessage.value = "Downloading ${file.name}..."
            transferEngine.enqueueDownload(file) { downloaded ->
                openDownloadedFile(file.copy(localPath = downloaded.absolutePath), downloaded)
            }
        } else {
            openDownloadedFile(file, local)
        }
    }

    private fun openDownloadedFile(file: CloudFileEntity, local: File) {
        val lower = file.name.lowercase()
        when {
            file.fileCategory == FileCategory.PHOTOS -> {
                val photos = allFiles.value.filter { it.fileCategory == FileCategory.PHOTOS }
                val idx = photos.indexOfFirst { it.id == file.id }.coerceAtLeast(0)
                _photoViewerFiles.value = photos.ifEmpty { listOf(file) } to idx
            }
            file.fileCategory == FileCategory.VIDEOS -> {
                _videoPlayerFile.value = file
            }
            file.fileCategory == FileCategory.AUDIO -> {
                val tracks = allFiles.value.filter { it.fileCategory == FileCategory.AUDIO }
                _audioQueue.value = tracks.ifEmpty { listOf(file) }
                _activeAudioFile.value = file
            }
            lower.endsWith(".pdf") || file.mimeType.equals("application/pdf", ignoreCase = true) -> {
                _pdfViewerFile.value = file to local
            }
            lower.endsWith(".zip") -> {
                viewModelScope.launch {
                    ZipAndFileTools.previewZip(local).onSuccess { entries ->
                        _zipPreviewState.value = Triple(file, local, entries)
                    }.onFailure {
                        _bannerMessage.value = "Cannot open ZIP: ${it.message}"
                    }
                }
            }
            else -> {
                _selectedInfoFile.value = file
            }
        }
    }

    fun openPhotoAt(photos: List<CloudFileEntity>, index: Int) {
        val target = photos.getOrNull(index) ?: return
        val local = target.localPath?.let { File(it) }?.takeIf { it.exists() }
        if (local != null) {
            _photoViewerFiles.value = photos to index
        } else {
            transferEngine.enqueueDownload(target) { downloaded ->
                _photoViewerFiles.value = photos.map {
                    if (it.id == target.id) it.copy(localPath = downloaded.absolutePath) else it
                } to index
            }
        }
    }

    fun closePhotoViewer() { _photoViewerFiles.value = null }
    fun closeVideoPlayer() { _videoPlayerFile.value = null }
    fun closeAudioPlayer() { _activeAudioFile.value = null }
    fun playAudioTrack(file: CloudFileEntity) { openFile(file) }
    fun closePdfViewer() { _pdfViewerFile.value = null }
    fun closeZipPreview() { _zipPreviewState.value = null }

    fun extractZipArchive(file: CloudFileEntity, zipFile: File) {
        viewModelScope.launch {
            val dest = File(
                getApplication<Application>().filesDir,
                "extracted/${file.name.removeSuffix(".zip")}"
            )
            ZipAndFileTools.extractZip(zipFile, dest).onSuccess { extracted ->
                _bannerMessage.value = "Extracted ${extracted.size} files to ${dest.name}/"
            }.onFailure {
                _bannerMessage.value = "Extract failed: ${it.message}"
            }
        }
    }

    fun savePlaybackPosition(fileId: String, positionMs: Long, durationMs: Long) {
        viewModelScope.launch {
            indexRepo.updatePlaybackProgress(fileId, positionMs, durationMs)
        }
    }

    fun showFileInfo(file: CloudFileEntity) { _selectedInfoFile.value = file }
    fun closeFileInfo() { _selectedInfoFile.value = null }

    fun decodeSplitParts(file: CloudFileEntity): List<SplitPartInfo> =
        indexRepo.decodeSplitParts(file.splitPartsJson)

    // Duplicate Finder
    fun scanDuplicates() {
        _duplicateGroups.value = ZipAndFileTools.findDuplicates(allFiles.value)
    }

    fun closeDuplicateFinder() {
        _duplicateGroups.value = null
    }

    // Filter updates
    fun updateSearchQuery(q: String) { _filterState.value = _filterState.value.copy(query = q) }
    fun selectCategory(cat: FileCategory?) { _filterState.value = _filterState.value.copy(selectedCategory = cat) }
    fun setSortOrder(order: SortOrder) { _filterState.value = _filterState.value.copy(sortOrder = order) }
    fun toggleFilterFavorites() { _filterState.value = _filterState.value.copy(onlyFavorites = !_filterState.value.onlyFavorites) }
    fun toggleFilterSplit() { _filterState.value = _filterState.value.copy(onlySplit = !_filterState.value.onlySplit) }
    fun toggleFilterMissing() { _filterState.value = _filterState.value.copy(onlyMissing = !_filterState.value.onlyMissing) }
    fun toggleGridView() { _filterState.value = _filterState.value.copy(isGridView = !_filterState.value.isGridView) }

    // Settings & Protected Mode
    fun setDarkTheme(enabled: Boolean) { viewModelScope.launch { preferences.setDarkTheme(enabled) } }
    fun setLanguage(lang: AppLanguage) { viewModelScope.launch { preferences.setLanguage(lang) } }
    fun setDefaultDestination(dest: UploadDestination) { viewModelScope.launch { preferences.setDefaultDestination(dest) } }
    fun setSplitThresholdBytes(bytes: Long) { viewModelScope.launch { preferences.setSplitThresholdBytes(bytes) } }
    fun setSplitChunkSizeBytes(bytes: Long) { viewModelScope.launch { preferences.setSplitChunkSizeBytes(bytes) } }
    fun setConfirmBeforeDelete(confirm: Boolean) { viewModelScope.launch { preferences.setConfirmBeforeDelete(confirm) } }

    suspend fun verifyPin(pin: String): Boolean {
        val ok = secureVault.verifyPin(pin)
        if (ok) _isAppLocked.value = false
        return ok
    }

    fun enablePin(pin: String) {
        viewModelScope.launch {
            secureVault.setPin(pin)
            preferences.setPinEnabled(true)
            _bannerMessage.value = "Protected Mode PIN enabled"
        }
    }

    fun disablePin() {
        viewModelScope.launch {
            secureVault.clearPin()
            preferences.setPinEnabled(false)
            _isAppLocked.value = false
            _bannerMessage.value = "Protected Mode PIN disabled"
        }
    }

    fun clearBannerMessage() { _bannerMessage.value = null }
}
