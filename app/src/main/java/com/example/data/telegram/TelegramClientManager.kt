package com.example.data.telegram

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.data.local.CloudFileEntity
import com.example.data.local.CloudIndexRepository
import com.example.data.local.FileCategory
import com.example.data.local.SplitPartInfo
import com.example.data.local.UploadDestination
import com.example.data.prefs.AppPreferencesRepository
import com.example.data.security.SecureVaultStore
import com.example.data.security.TelegramApiCredentials
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

sealed interface TelegramAuthState {
    data object Checking : TelegramAuthState
    data object NeedsApiCredentials : TelegramAuthState
    data object Initializing : TelegramAuthState
    data object WaitPhoneNumber : TelegramAuthState
    data class WaitCode(val codeHint: String = "") : TelegramAuthState
    data class WaitPassword(val passwordHint: String = "") : TelegramAuthState
    data object Ready : TelegramAuthState
    data class Error(val message: String) : TelegramAuthState
}

enum class TelegramConnectionState {
    CONNECTING,
    UPDATING,
    READY,
    WAITING_FOR_NETWORK,
}

data class TelegramUserInfo(
    val id: Long,
    val fullName: String,
    val username: String,
    val phoneNumber: String,
    val avatarPath: String? = null,
)

class TransferAbortException(
    val isPaused: Boolean,
    val isCancelled: Boolean,
    val transferredBytes: Long = 0L,
    val partialPath: String? = null,
) : Exception(if (isPaused) "Transfer paused" else "Transfer cancelled")

class TelegramClientManager(
    private val context: Context,
    private val secureVault: SecureVaultStore,
    private val preferences: AppPreferencesRepository,
    private val indexRepo: CloudIndexRepository,
) : Client.ResultHandler {

    companion object {
        private const val TAG = "TelegramClientManager"
        private const val CLOUD_CHANNEL_TITLE = "MyCloud Storage"
        private const val SPLIT_MANIFEST_MARKER = "MYCLOUD_SPLIT_V1:"
        private const val META_MARKER = "MYCLOUD_META:"

        @Volatile
        private var nativeLoaded = false

        private fun ensureNativeLoaded(): Boolean {
            if (nativeLoaded) return true
            return try {
                System.loadLibrary("tdjni")
                nativeLoaded = true
                true
            } catch (_: UnsatisfiedLinkError) {
                try {
                    System.loadLibrary("tdjson")
                    nativeLoaded = true
                    true
                } catch (e: UnsatisfiedLinkError) {
                    Log.e(TAG, "Failed to load TDLib native library", e)
                    false
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var client: Client? = null
    private var currentCredentials: TelegramApiCredentials? = null

    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.Checking)
    val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    private val _connectionState = MutableStateFlow(TelegramConnectionState.CONNECTING)
    val connectionState: StateFlow<TelegramConnectionState> = _connectionState.asStateFlow()

    private val _currentUser = MutableStateFlow<TelegramUserInfo?>(null)
    val currentUser: StateFlow<TelegramUserInfo?> = _currentUser.asStateFlow()

    private val _floodWaitSeconds = MutableStateFlow(0)
    val floodWaitSeconds: StateFlow<Int> = _floodWaitSeconds.asStateFlow()

    private val _myCloudChannelId = MutableStateFlow(0L)
    val myCloudChannelId: StateFlow<Long> = _myCloudChannelId.asStateFlow()

    private val _savedMessagesChatId = MutableStateFlow(0L)
    val savedMessagesChatId: StateFlow<Long> = _savedMessagesChatId.asStateFlow()

    private val _fileUpdates = MutableSharedFlow<TdApi.File>(extraBufferCapacity = 128)
    val fileUpdates = _fileUpdates.asSharedFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val activeFileWaiters = ConcurrentHashMap<Int, (TdApi.File) -> Unit>()

    fun bootstrap() {
        scope.launch {
            val savedChannel = preferences.settingsFlow.first().myCloudChannelId
            if (savedChannel != 0L) _myCloudChannelId.value = savedChannel

            val creds = secureVault.loadApiCredentials()
            if (creds == null) {
                _authState.value = TelegramAuthState.NeedsApiCredentials
            } else {
                startTdlibClient(creds)
            }
        }
    }

    suspend fun saveAndInitializeCredentials(apiId: Int, apiHash: String) {
        _authError.value = null
        val cleanHash = apiHash.trim()
        secureVault.saveApiCredentials(apiId, cleanHash)
        startTdlibClient(TelegramApiCredentials(apiId, cleanHash))
    }

    suspend fun resetCredentials() {
        runCatching { client?.send(TdApi.Close()) {} }
        client = null
        secureVault.clearApiCredentials()
        _authError.value = null
        _authState.value = TelegramAuthState.NeedsApiCredentials
    }

    private fun startTdlibClient(creds: TelegramApiCredentials) {
        currentCredentials = creds
        _authState.value = TelegramAuthState.Initializing
        if (!ensureNativeLoaded()) {
            _authState.value = TelegramAuthState.Error("TDLib native library could not be loaded on this ABI.")
            return
        }
        try {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        } catch (_: Throwable) {
        }
        if (client == null) {
            client = Client.create(this, null, null)
        }
    }

    override fun onResult(object_: TdApi.Object?) {
        when (object_) {
            is TdApi.UpdateAuthorizationState -> handleAuthorizationState(object_.authorizationState)
            is TdApi.UpdateConnectionState -> handleConnectionState(object_.state)
            is TdApi.UpdateFile -> {
                _fileUpdates.tryEmit(object_.file)
                activeFileWaiters[object_.file.id]?.invoke(object_.file)
            }
            is TdApi.UpdateNewMessage -> {
                val msg = object_.message
                if (msg.chatId == _myCloudChannelId.value || msg.chatId == _savedMessagesChatId.value) {
                    scope.launch {
                        parseMessageToCloudFile(msg)?.let { indexRepo.upsertFile(it) }
                    }
                }
            }
        }
    }

    private fun handleConnectionState(state: TdApi.ConnectionState) {
        _connectionState.value = when (state.constructor) {
            TdApi.ConnectionStateReady.CONSTRUCTOR -> TelegramConnectionState.READY
            TdApi.ConnectionStateUpdating.CONSTRUCTOR -> TelegramConnectionState.UPDATING
            TdApi.ConnectionStateWaitingForNetwork.CONSTRUCTOR -> TelegramConnectionState.WAITING_FOR_NETWORK
            else -> TelegramConnectionState.CONNECTING
        }
    }

    private fun handleAuthorizationState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val creds = currentCredentials ?: run {
                    _authState.value = TelegramAuthState.NeedsApiCredentials
                    return
                }
                scope.launch {
                    val dbKey = secureVault.getOrCreateTdlibDbKey()
                    val tdDir = File(context.filesDir, "tdlib_vault").apply { mkdirs() }
                    val filesDir = File(tdDir, "files").apply { mkdirs() }
                    val params = TdApi.SetTdlibParameters().apply {
                        useTestDc = false
                        databaseDirectory = tdDir.absolutePath
                        filesDirectory = filesDir.absolutePath
                        databaseEncryptionKey = dbKey
                        useFileDatabase = true
                        useChatInfoDatabase = true
                        useMessageDatabase = true
                        useSecretChats = false
                        apiId = creds.apiId
                        apiHash = creds.apiHash
                        systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
                        deviceModel = Build.MODEL ?: "Android"
                        systemVersion = Build.VERSION.RELEASE ?: "14"
                        applicationVersion = "1.0"
                    }
                    sendRaw(params).onFailure { err ->
                        _authError.value = err.message
                        _authState.value = TelegramAuthState.Error(err.message ?: "Failed to initialize TDLib")
                    }
                }
            }

            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _authState.value = TelegramAuthState.WaitPhoneNumber
            }

            is TdApi.AuthorizationStateWaitCode -> {
                val hint = state.codeInfo.phoneNumber
                _authState.value = TelegramAuthState.WaitCode(hint)
            }

            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = TelegramAuthState.WaitPassword(state.passwordHint)
            }

            is TdApi.AuthorizationStateReady -> {
                _authError.value = null
                _authState.value = TelegramAuthState.Ready
                scope.launch {
                    refreshProfileAndStorageChats()
                }
            }

            is TdApi.AuthorizationStateClosed -> {
                client = null
                currentCredentials?.let {
                    if (_authState.value !is TelegramAuthState.NeedsApiCredentials) {
                        startTdlibClient(it)
                    }
                }
            }
        }
    }

    suspend fun submitPhoneNumber(phone: String): Result<Unit> {
        _authError.value = null
        return sendWithRetry(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null))
            .map { }
            .onFailure { _authError.value = it.message }
    }

    suspend fun submitAuthCode(code: String): Result<Unit> {
        _authError.value = null
        return sendWithRetry(TdApi.CheckAuthenticationCode(code.trim()))
            .map { }
            .onFailure { _authError.value = it.message }
    }

    suspend fun submitTwoFactorPassword(password: String): Result<Unit> {
        _authError.value = null
        return sendWithRetry(TdApi.CheckAuthenticationPassword(password))
            .map { }
            .onFailure { _authError.value = it.message }
    }

    suspend fun logout(): Result<Unit> {
        val result = sendWithRetry(TdApi.LogOut())
        _currentUser.value = null
        _myCloudChannelId.value = 0L
        _savedMessagesChatId.value = 0L
        preferences.setMyCloudChannelId(0L)
        return result.map { }
    }

    suspend fun refreshProfileAndStorageChats() {
        val meResult = sendWithRetry(TdApi.GetMe())
        val me = meResult.getOrNull() as? TdApi.User ?: return

        val username = me.usernames?.activeUsernames?.firstOrNull()?.let { "@$it" }
            ?: me.phoneNumber.let { "+$it" }
        val fullName = listOf(me.firstName, me.lastName).filter { it.isNotBlank() }.joinToString(" ")
            .ifBlank { username }

        _currentUser.value = TelegramUserInfo(
            id = me.id,
            fullName = fullName,
            username = username,
            phoneNumber = me.phoneNumber,
        )

        val savedChat = sendWithRetry(TdApi.CreatePrivateChat(me.id, false)).getOrNull() as? TdApi.Chat
        if (savedChat != null) {
            _savedMessagesChatId.value = savedChat.id
        }

        ensureMyCloudChannel()
        syncStorageChannels()
    }

    private suspend fun ensureMyCloudChannel() {
        val savedId = preferences.settingsFlow.first().myCloudChannelId
        if (savedId != 0L) {
            val chatRes = sendWithRetry(TdApi.GetChat(savedId))
            val existing = chatRes.getOrNull() as? TdApi.Chat
            if (existing != null) {
                _myCloudChannelId.value = existing.id
                return
            }
        }

        sendWithRetry(TdApi.LoadChats(TdApi.ChatListMain(), 50))
        val chatsRes = sendWithRetry(TdApi.GetChats(TdApi.ChatListMain(), 100)).getOrNull() as? TdApi.Chats
        if (chatsRes != null) {
            for (chatId in chatsRes.chatIds) {
                val chat = sendWithRetry(TdApi.GetChat(chatId)).getOrNull() as? TdApi.Chat
                if (chat != null && chat.title.equals(CLOUD_CHANNEL_TITLE, ignoreCase = true) &&
                    chat.type is TdApi.ChatTypeSupergroup && (chat.type as TdApi.ChatTypeSupergroup).isChannel
                ) {
                    _myCloudChannelId.value = chat.id
                    preferences.setMyCloudChannelId(chat.id)
                    return
                }
            }
        }

        val created = sendWithRetry(
            TdApi.CreateNewSupergroupChat(
                CLOUD_CHANNEL_TITLE,
                false,
                true,
                "Personal cloud storage vault managed by My Cloud",
                null,
                0,
                false
            )
        ).getOrNull() as? TdApi.Chat

        if (created != null) {
            _myCloudChannelId.value = created.id
            preferences.setMyCloudChannelId(created.id)
        }
    }

    suspend fun syncStorageChannels(): Result<Int> {
        var totalIndexed = 0
        val channelId = _myCloudChannelId.value
        val savedId = _savedMessagesChatId.value

        if (channelId != 0L) {
            totalIndexed += syncSingleChat(channelId, UploadDestination.MY_CLOUD_CHANNEL)
        }
        if (savedId != 0L) {
            totalIndexed += syncSingleChat(savedId, UploadDestination.SAVED_MESSAGES)
        }
        return Result.success(totalIndexed)
    }

    private suspend fun syncSingleChat(chatId: Long, destination: UploadDestination): Int {
        var fromMsgId = 0L
        var count = 0
        val collected = mutableListOf<CloudFileEntity>()

        for (page in 0 until 5) {
            val history = sendWithRetry(
                TdApi.GetChatHistory(chatId, fromMsgId, 0, 50, false)
            ).getOrNull() as? TdApi.Messages ?: break

            val msgs = history.messages
            if (msgs.isEmpty()) break

            for (msg in msgs) {
                parseMessageToCloudFile(msg, destination)?.let {
                    collected.add(it)
                    count++
                }
            }
            fromMsgId = msgs.last().id
        }

        if (collected.isNotEmpty()) {
            val existingMap = indexRepo.getAllFilesOnce().associateBy { it.id }
            val merged = collected.map { fresh ->
                val prev = existingMap[fresh.id]
                if (prev != null) {
                    fresh.copy(
                        favorite = prev.favorite,
                        localPath = prev.localPath ?: fresh.localPath,
                        lastPlaybackPositionMs = prev.lastPlaybackPositionMs,
                        durationMs = if (prev.durationMs > 0L) prev.durationMs else fresh.durationMs,
                        isMissingOnTelegram = false,
                    )
                } else {
                    fresh
                }
            }
            indexRepo.upsertFiles(merged)
        }
        return count
    }

    fun getChatIdForDestination(destination: UploadDestination): Long =
        when (destination) {
            UploadDestination.MY_CLOUD_CHANNEL ->
                if (_myCloudChannelId.value != 0L) _myCloudChannelId.value else _savedMessagesChatId.value
            UploadDestination.SAVED_MESSAGES ->
                if (_savedMessagesChatId.value != 0L) _savedMessagesChatId.value else _myCloudChannelId.value
        }

    suspend fun uploadLocalFileAsMessage(
        chatId: Long,
        localFilePath: String,
        displayFileName: String,
        mimeType: String,
        caption: String,
        sha256: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit,
        onAbortSignal: ((() -> Unit) -> Unit)? = null,
        onStatusDetail: ((String) -> Unit)? = null,
        isPaused: () -> Boolean,
        isCancelled: () -> Boolean,
    ): Result<TdApi.Message> {
        var attempt = 0
        val maxAttempts = 5
        var backoffMs = 2000L

        while (true) {
            if (isPaused() || isCancelled()) {
                return Result.failure(TransferAbortException(isPaused(), isCancelled()))
            }

            if (_connectionState.value == TelegramConnectionState.WAITING_FOR_NETWORK) {
                onStatusDetail?.invoke("Waiting for network...")
                while (_connectionState.value == TelegramConnectionState.WAITING_FOR_NETWORK) {
                    if (isPaused() || isCancelled()) {
                        return Result.failure(TransferAbortException(isPaused(), isCancelled()))
                    }
                    delay(400)
                }
            }

            val inputFile = TdApi.InputFileLocal(localFilePath)
            val metaCaption = if (caption.startsWith(SPLIT_MANIFEST_MARKER) || caption.startsWith("MYCLOUD_PART:")) {
                caption
            } else {
                val metaJson = JSONObject().apply {
                    put("name", displayFileName)
                    put("sha256", sha256)
                }.toString()
                "$META_MARKER$metaJson"
            }
            val formattedCaption = TdApi.FormattedText(metaCaption, emptyArray())
            val content: TdApi.InputMessageContent = TdApi.InputMessageDocument(
                inputFile,
                null,
                false,
                formattedCaption
            )

            val sentResult = sendWithRetry(
                function = TdApi.SendMessage(chatId, null, null, null, null, content),
                isAborted = { isPaused() || isCancelled() },
                onFloodWaitCountdown = { sec -> onStatusDetail?.invoke("FloodWait: retrying in ${sec}s") }
            )

            val initialMessage = sentResult.getOrElse { err ->
                if (err is TransferAbortException) return Result.failure(err)
                if (isRetryableNetworkError(err) && attempt < maxAttempts) {
                    attempt++
                    onStatusDetail?.invoke("Network drop, retrying in ${backoffMs / 1000}s...")
                    if (!waitWithAbortCheck(backoffMs) { isPaused() || isCancelled() }) {
                        return Result.failure(TransferAbortException(isPaused(), isCancelled()))
                    }
                    backoffMs = (backoffMs * 2).coerceAtMost(32_000L)
                    continue
                }
                return Result.failure(err)
            } as? TdApi.Message ?: return Result.failure(IllegalStateException("Unexpected SendMessage response"))

            val tdFile = extractTdFile(initialMessage) ?: return Result.success(initialMessage)
            if (tdFile.remote?.isUploadingCompleted == true) {
                onProgress(tdFile.size, tdFile.size)
                return Result.success(initialMessage)
            }

            val completion = CompletableDeferred<Result<TdApi.Message>>()
            var lastUploaded = tdFile.remote?.uploadedSize ?: 0L

            val abortNow = {
                activeFileWaiters.remove(tdFile.id)
                client?.send(TdApi.DeleteMessages(chatId, longArrayOf(initialMessage.id), true)) {}
                if (!completion.isCompleted) {
                    completion.complete(
                        Result.failure(
                            TransferAbortException(
                                isPaused = isPaused(),
                                isCancelled = isCancelled(),
                                transferredBytes = lastUploaded,
                            )
                        )
                    )
                }
            }
            onAbortSignal?.invoke(abortNow)

            activeFileWaiters[tdFile.id] = { updatedFile ->
                val total = updatedFile.expectedSize.coerceAtLeast(updatedFile.size).coerceAtLeast(1L)
                val uploaded = updatedFile.remote?.uploadedSize ?: 0L
                lastUploaded = uploaded
                onProgress(uploaded, total)
                if (updatedFile.remote?.isUploadingCompleted == true) {
                    activeFileWaiters.remove(tdFile.id)
                    completion.complete(Result.success(initialMessage))
                } else if (isPaused() || isCancelled()) {
                    abortNow()
                }
            }

            while (!completion.isCompleted) {
                if (isPaused() || isCancelled()) {
                    abortNow()
                    break
                }
                delay(150)
            }

            val result = completion.await()
            val err = result.exceptionOrNull()
            if (err != null && err !is TransferAbortException && isRetryableNetworkError(err) && attempt < maxAttempts) {
                attempt++
                onStatusDetail?.invoke("Connection lost, retrying in ${backoffMs / 1000}s...")
                if (!waitWithAbortCheck(backoffMs) { isPaused() || isCancelled() }) {
                    return Result.failure(TransferAbortException(isPaused(), isCancelled(), lastUploaded))
                }
                backoffMs = (backoffMs * 2).coerceAtMost(32_000L)
                continue
            }
            return result
        }
    }

    suspend fun downloadFileToLocal(
        tdFileId: Int,
        remoteFileId: String = "",
        savedOffsetBytes: Long = 0L,
        onFileResolved: (resolvedTdFileId: Int, remoteId: String, partialPath: String?) -> Unit = { _, _, _ -> },
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onAbortSignal: ((() -> Unit) -> Unit)? = null,
        onStatusDetail: ((String) -> Unit)? = null,
        isPaused: () -> Boolean,
        isCancelled: () -> Boolean,
    ): Result<String> {
        if (tdFileId == 0 && remoteFileId.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing Telegram file ID"))
        }

        var attempt = 0
        val maxAttempts = 5
        var backoffMs = 2000L
        var lastKnownOffset = savedOffsetBytes

        while (true) {
            if (isPaused() || isCancelled()) {
                return Result.failure(TransferAbortException(isPaused(), isCancelled(), lastKnownOffset))
            }

            if (_connectionState.value == TelegramConnectionState.WAITING_FOR_NETWORK) {
                onStatusDetail?.invoke("Waiting for network...")
                while (_connectionState.value == TelegramConnectionState.WAITING_FOR_NETWORK) {
                    if (isPaused() || isCancelled()) {
                        return Result.failure(TransferAbortException(isPaused(), isCancelled(), lastKnownOffset))
                    }
                    delay(400)
                }
            }

            // Resolve TdApi.File by tdFileId first, then fallback to GetRemoteFile (for app restart recovery)
            val resolvedFile = resolveTdFile(tdFileId, remoteFileId, isAborted = { isPaused() || isCancelled() })
                .getOrElse { err ->
                    if (err is TransferAbortException) return Result.failure(err)
                    if (isRetryableNetworkError(err) && attempt < maxAttempts) {
                        attempt++
                        onStatusDetail?.invoke("Network error, retrying in ${backoffMs / 1000}s...")
                        if (!waitWithAbortCheck(backoffMs) { isPaused() || isCancelled() }) {
                            return Result.failure(TransferAbortException(isPaused(), isCancelled(), lastKnownOffset))
                        }
                        backoffMs = (backoffMs * 2).coerceAtMost(32_000L)
                        continue
                    }
                    return Result.failure(err)
                }

            val activeFileId = resolvedFile.id
            val resolvedRemoteId = resolvedFile.remote?.id.orEmpty().ifBlank { remoteFileId }
            var lastPartialPath = resolvedFile.local?.path?.takeIf { it.isNotBlank() }
            onFileResolved(activeFileId, resolvedRemoteId, lastPartialPath)

            if (resolvedFile.local?.isDownloadingCompleted == true &&
                lastPartialPath != null &&
                File(lastPartialPath).exists()
            ) {
                val finalTotal = resolvedFile.expectedSize.coerceAtLeast(resolvedFile.size)
                onProgress(finalTotal, finalTotal)
                return Result.success(lastPartialPath)
            }

            // Determine resume offset without restarting from 0
            val prefixBytes = resolvedFile.local?.downloadedPrefixSize ?: 0L
            lastKnownOffset = maxOf(lastKnownOffset, prefixBytes)
            val requestOffset = if (prefixBytes > 0L) prefixBytes else lastKnownOffset

            val completion = CompletableDeferred<Result<String>>()

            val abortNow: () -> Unit = {
                activeFileWaiters.remove(activeFileId)
                // Immediately abort TDLib's active MTProto chunk loop while keeping partial bytes
                client?.send(TdApi.CancelDownloadFile(activeFileId, false)) {}
                if (!completion.isCompleted) {
                    completion.complete(
                        Result.failure(
                            TransferAbortException(
                                isPaused = isPaused(),
                                isCancelled = isCancelled(),
                                transferredBytes = lastKnownOffset,
                                partialPath = lastPartialPath,
                            )
                        )
                    )
                }
            }
            onAbortSignal?.invoke(abortNow)

            activeFileWaiters[activeFileId] = { file ->
                val total = file.expectedSize.coerceAtLeast(file.size).coerceAtLeast(1L)
                val reported = maxOf(file.local.downloadedSize, file.local.downloadedPrefixSize, lastKnownOffset)
                lastKnownOffset = reported
                if (file.local.path.isNotBlank()) lastPartialPath = file.local.path
                onProgress(reported.coerceAtMost(total), total)
                if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) {
                    activeFileWaiters.remove(activeFileId)
                    completion.complete(Result.success(file.local.path))
                } else if (isPaused() || isCancelled()) {
                    abortNow()
                }
            }

            val dlRes = sendWithRetry(
                function = TdApi.DownloadFile(activeFileId, 32, requestOffset, 0L, false),
                isAborted = { isPaused() || isCancelled() },
                onFloodWaitCountdown = { sec -> onStatusDetail?.invoke("FloodWait: retrying in ${sec}s") }
            )
            if (dlRes.isFailure) {
                activeFileWaiters.remove(activeFileId)
                val err = dlRes.exceptionOrNull()
                if (err is TransferAbortException) return Result.failure(err)
                if (err != null && isRetryableNetworkError(err) && attempt < maxAttempts) {
                    attempt++
                    onStatusDetail?.invoke("Network drop, retrying in ${backoffMs / 1000}s...")
                    if (!waitWithAbortCheck(backoffMs) { isPaused() || isCancelled() }) {
                        return Result.failure(TransferAbortException(isPaused(), isCancelled(), lastKnownOffset, lastPartialPath))
                    }
                    backoffMs = (backoffMs * 2).coerceAtMost(32_000L)
                    continue
                }
                return Result.failure(err ?: IllegalStateException("Download failed"))
            }

            while (!completion.isCompleted) {
                if (isPaused() || isCancelled()) {
                    abortNow()
                    break
                }
                delay(150)
            }

            val result = completion.await()
            val err = result.exceptionOrNull()
            if (err != null && err !is TransferAbortException && isRetryableNetworkError(err) && attempt < maxAttempts) {
                attempt++
                onStatusDetail?.invoke("Network drop, retrying in ${backoffMs / 1000}s...")
                if (!waitWithAbortCheck(backoffMs) { isPaused() || isCancelled() }) {
                    return Result.failure(TransferAbortException(isPaused(), isCancelled(), lastKnownOffset, lastPartialPath))
                }
                backoffMs = (backoffMs * 2).coerceAtMost(32_000L)
                continue
            }
            return result
        }
    }

    private suspend fun resolveTdFile(
        tdFileId: Int,
        remoteFileId: String,
        isAborted: () -> Boolean,
    ): Result<TdApi.File> {
        if (tdFileId != 0) {
            val res = sendWithRetry(TdApi.GetFile(tdFileId), isAborted = isAborted)
            val file = res.getOrNull() as? TdApi.File
            if (file != null) return Result.success(file)
        }
        if (remoteFileId.isNotBlank()) {
            val res = sendWithRetry(TdApi.GetRemoteFile(remoteFileId, null), isAborted = isAborted)
            val file = res.getOrNull() as? TdApi.File
            if (file != null) return Result.success(file)
            return Result.failure(res.exceptionOrNull() ?: IllegalStateException("Could not resolve remote file"))
        }
        return Result.failure(IllegalArgumentException("Unable to resolve Telegram file"))
    }

    suspend fun deleteTdFileCache(tdFileId: Int) {
        if (tdFileId != 0) {
            runCatching { sendRaw(TdApi.DeleteFile(tdFileId)) }
        }
    }

    suspend fun verifyMessageExists(chatId: Long, messageId: Long): Boolean {
        val result = sendWithRetry(TdApi.GetMessage(chatId, messageId))
        return result.isSuccess && result.getOrNull() is TdApi.Message
    }

    suspend fun deleteCloudMessage(chatId: Long, messageId: Long): Result<Unit> {
        return sendWithRetry(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true)).map { }
    }

    private fun parseMessageToCloudFile(
        msg: TdApi.Message,
        explicitDest: UploadDestination? = null,
    ): CloudFileEntity? {
        val dest = explicitDest ?: if (msg.chatId == _savedMessagesChatId.value) {
            UploadDestination.SAVED_MESSAGES
        } else {
            UploadDestination.MY_CLOUD_CHANNEL
        }
        val dateMillis = msg.date.toLong() * 1000L

        return when (val content = msg.content) {
            is TdApi.MessageDocument -> {
                val doc = content.document
                val captionText = content.caption?.text.orEmpty()
                if (captionText.startsWith("MYCLOUD_PART:") && doc.fileName.contains(".mcpart")) {
                    return null
                }
                if (captionText.startsWith(SPLIT_MANIFEST_MARKER)) {
                    val jsonStr = captionText.removePrefix(SPLIT_MANIFEST_MARKER)
                    val parsed = parseSplitManifestCaption(jsonStr, msg, dest, doc.document)
                    if (parsed != null) return parsed
                }
                var originalName = doc.fileName
                var sha = ""
                if (captionText.startsWith(META_MARKER)) {
                    runCatching {
                        val obj = JSONObject(captionText.removePrefix(META_MARKER))
                        val metaName = obj.optString("name", "")
                        if (metaName.isNotBlank()) originalName = metaName
                        sha = obj.optString("sha256", "")
                    }
                }
                CloudFileEntity(
                    id = "${msg.chatId}_${msg.id}",
                    messageId = msg.id,
                    chatId = msg.chatId,
                    destination = dest.name,
                    name = originalName.ifBlank { "document_${msg.id}" },
                    size = doc.document.expectedSize.coerceAtLeast(doc.document.size),
                    mimeType = doc.mimeType.ifBlank { "application/octet-stream" },
                    category = FileCategory.classify(originalName, doc.mimeType).name,
                    dateEpochMillis = dateMillis,
                    tdFileId = doc.document.id,
                    remoteFileId = doc.document.remote?.id.orEmpty(),
                    localPath = doc.document.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    sha256 = sha,
                )
            }

            is TdApi.MessagePhoto -> {
                val largest = content.photo.sizes.maxByOrNull { it.photo.size } ?: return null
                val name = content.caption?.text?.takeIf { it.isNotBlank() } ?: "Photo_${msg.id}.jpg"
                CloudFileEntity(
                    id = "${msg.chatId}_${msg.id}",
                    messageId = msg.id,
                    chatId = msg.chatId,
                    destination = dest.name,
                    name = name,
                    size = largest.photo.expectedSize.coerceAtLeast(largest.photo.size),
                    mimeType = "image/jpeg",
                    category = FileCategory.PHOTOS.name,
                    dateEpochMillis = dateMillis,
                    tdFileId = largest.photo.id,
                    remoteFileId = largest.photo.remote?.id.orEmpty(),
                    localPath = largest.photo.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                )
            }

            is TdApi.MessageVideo -> {
                val vid = content.video
                val name = vid.fileName.ifBlank { "Video_${msg.id}.mp4" }
                CloudFileEntity(
                    id = "${msg.chatId}_${msg.id}",
                    messageId = msg.id,
                    chatId = msg.chatId,
                    destination = dest.name,
                    name = name,
                    size = vid.video.expectedSize.coerceAtLeast(vid.video.size),
                    mimeType = vid.mimeType.ifBlank { "video/mp4" },
                    category = FileCategory.VIDEOS.name,
                    dateEpochMillis = dateMillis,
                    tdFileId = vid.video.id,
                    remoteFileId = vid.video.remote?.id.orEmpty(),
                    localPath = vid.video.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    durationMs = vid.duration * 1000L,
                )
            }

            is TdApi.MessageAudio -> {
                val aud = content.audio
                val name = aud.fileName.ifBlank { "${aud.title.ifBlank { "Audio_${msg.id}" }}.mp3" }
                CloudFileEntity(
                    id = "${msg.chatId}_${msg.id}",
                    messageId = msg.id,
                    chatId = msg.chatId,
                    destination = dest.name,
                    name = name,
                    size = aud.audio.expectedSize.coerceAtLeast(aud.audio.size),
                    mimeType = aud.mimeType.ifBlank { "audio/mpeg" },
                    category = FileCategory.AUDIO.name,
                    dateEpochMillis = dateMillis,
                    tdFileId = aud.audio.id,
                    remoteFileId = aud.audio.remote?.id.orEmpty(),
                    localPath = aud.audio.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    durationMs = aud.duration * 1000L,
                )
            }

            else -> null
        }
    }

    private fun parseSplitManifestCaption(
        jsonStr: String,
        msg: TdApi.Message,
        dest: UploadDestination,
        manifestTdFile: TdApi.File,
    ): CloudFileEntity? {
        return runCatching {
            val obj = JSONObject(jsonStr)
            val originalName = obj.getString("name")
            val totalSize = obj.getLong("size")
            val mime = obj.optString("mime", "application/octet-stream")
            val fullSha = obj.optString("sha256", "")
            val partsArr = obj.optJSONArray("parts") ?: JSONArray()
            val partsList = mutableListOf<SplitPartInfo>()
            for (i in 0 until partsArr.length()) {
                val p = partsArr.getJSONObject(i)
                partsList.add(
                    SplitPartInfo(
                        partIndex = p.getInt("idx"),
                        messageId = p.getLong("msgId"),
                        tdFileId = p.optInt("tdId", 0),
                        remoteFileId = p.optString("remoteId", ""),
                        sizeBytes = p.getLong("size"),
                        sha256 = p.optString("sha256", ""),
                        partFileName = p.optString("partName", "$originalName.mcpart$i"),
                    )
                )
            }
            CloudFileEntity(
                id = "${msg.chatId}_${msg.id}",
                messageId = msg.id,
                chatId = msg.chatId,
                destination = dest.name,
                name = originalName,
                size = totalSize,
                mimeType = mime,
                category = FileCategory.classify(originalName, mime).name,
                dateEpochMillis = msg.date.toLong() * 1000L,
                tdFileId = manifestTdFile.id,
                remoteFileId = manifestTdFile.remote?.id.orEmpty(),
                sha256 = fullSha,
                isSplitArchive = true,
                splitPartsJson = indexRepo.encodeSplitParts(partsList),
            )
        }.getOrNull()
    }

    private fun extractTdFile(msg: TdApi.Message): TdApi.File? = when (val c = msg.content) {
        is TdApi.MessageDocument -> c.document.document
        is TdApi.MessagePhoto -> c.photo.sizes.maxByOrNull { it.photo.size }?.photo
        is TdApi.MessageVideo -> c.video.video
        is TdApi.MessageAudio -> c.audio.audio
        else -> null
    }

    private suspend fun <T : TdApi.Object> sendWithRetry(
        function: TdApi.Function<T>,
        isAborted: () -> Boolean = { false },
        onFloodWaitCountdown: ((Int) -> Unit)? = null,
    ): Result<TdApi.Object> {
        var attempts = 0
        var backoffMs = 1500L
        while (attempts < 5) {
            if (isAborted()) {
                return Result.failure(TransferAbortException(isPaused = true, isCancelled = false))
            }
            val res = sendRaw(function)
            if (res.isSuccess) return res
            val err = res.exceptionOrNull()
            if (err is TdLibException && err.code == 429) {
                val waitSec = parseRetryAfterSeconds(err.message).coerceIn(1, 60)
                for (remaining in waitSec downTo 1) {
                    if (isAborted()) {
                        _floodWaitSeconds.value = 0
                        return Result.failure(TransferAbortException(isPaused = true, isCancelled = false))
                    }
                    _floodWaitSeconds.value = remaining
                    onFloodWaitCountdown?.invoke(remaining)
                    delay(1000L)
                }
                _floodWaitSeconds.value = 0
                attempts++
            } else if (err != null && isRetryableNetworkError(err)) {
                if (!waitWithAbortCheck(backoffMs, isAborted)) {
                    return Result.failure(TransferAbortException(isPaused = true, isCancelled = false))
                }
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
                attempts++
            } else {
                return res
            }
        }
        return sendRaw(function)
    }

    private suspend fun <T : TdApi.Object> sendRaw(function: TdApi.Function<T>): Result<TdApi.Object> {
        val activeClient = client ?: return Result.failure(IllegalStateException("Telegram client not initialized"))
        val deferred = CompletableDeferred<Result<TdApi.Object>>()
        activeClient.send(function) { obj ->
            when (obj) {
                is TdApi.Error -> deferred.complete(Result.failure(TdLibException(obj.code, obj.message)))
                null -> deferred.complete(Result.failure(IllegalStateException("Null response from TDLib")))
                else -> deferred.complete(Result.success(obj))
            }
        }
        return deferred.await()
    }

    private suspend fun waitWithAbortCheck(totalMs: Long, isAborted: () -> Boolean): Boolean {
        var elapsed = 0L
        while (elapsed < totalMs) {
            if (isAborted()) return false
            delay(200L)
            elapsed += 200L
        }
        return !isAborted()
    }

    private fun isRetryableNetworkError(err: Throwable): Boolean {
        if (err is TdLibException) {
            if (err.code in listOf(408, 429, 500, 502, 503, 504)) return true
        }
        val msg = err.message?.lowercase().orEmpty()
        return msg.contains("timeout") ||
            msg.contains("network") ||
            msg.contains("connection") ||
            msg.contains("reset") ||
            msg.contains("socket") ||
            msg.contains("canceled") && err !is TransferAbortException
    }

    private fun parseRetryAfterSeconds(message: String): Int {
        val regex = Regex("retry after (\\d+)", RegexOption.IGNORE_CASE)
        return regex.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 5
    }
}

class TdLibException(val code: Int, override val message: String) : Exception("[$code] $message")
