package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.TransferStatus
import com.example.data.telegram.TelegramAuthState
import com.example.localization.LocalStrings
import com.example.localization.stringsFor
import com.example.ui.MyCloudViewModel
import com.example.ui.components.CancelTransferConfirmDialog
import com.example.ui.components.CreateZipDialog
import com.example.ui.components.DeleteConfirmDialog
import com.example.ui.components.DuplicateFinderDialog
import com.example.ui.components.FileInfoDialog
import com.example.ui.components.PdfReaderOverlay
import com.example.ui.components.PhotoViewerOverlay
import com.example.ui.components.PinLockOverlay
import com.example.ui.components.PinSetupDialog
import com.example.ui.components.VideoPlayerOverlay
import com.example.ui.components.ZipPreviewDialog
import com.example.ui.screens.AuthSetupScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MediaScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TransfersScreen
import com.example.ui.theme.MyCloudTheme

const val ROUTE_HOME = "home"
const val ROUTE_FILES = "files"
const val ROUTE_MEDIA = "media"
const val ROUTE_TRANSFERS = "transfers"
const val ROUTE_SETTINGS = "settings"

private data class BottomNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MyCloudViewModel = viewModel()
            MyCloudRootApp(viewModel = viewModel)
        }
    }
}

@Composable
fun MyCloudRootApp(viewModel: MyCloudViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val floodWaitSeconds by viewModel.floodWaitSeconds.collectAsStateWithLifecycle()
    val allFiles by viewModel.allFiles.collectAsStateWithLifecycle()
    val favorites by viewModel.favoriteFiles.collectAsStateWithLifecycle()
    val filteredFiles by viewModel.filteredFiles.collectAsStateWithLifecycle()
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    val liveMetrics by viewModel.liveMetrics.collectAsStateWithLifecycle()
    val isAppLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()

    val photoViewerState by viewModel.photoViewerFiles.collectAsStateWithLifecycle()
    val videoPlayerFile by viewModel.videoPlayerFile.collectAsStateWithLifecycle()
    val activeAudioFile by viewModel.activeAudioFile.collectAsStateWithLifecycle()
    val audioQueue by viewModel.audioQueue.collectAsStateWithLifecycle()
    val pdfViewerState by viewModel.pdfViewerFile.collectAsStateWithLifecycle()
    val zipPreviewState by viewModel.zipPreviewState.collectAsStateWithLifecycle()
    val selectedInfoFile by viewModel.selectedInfoFile.collectAsStateWithLifecycle()
    val pendingDeleteFile by viewModel.pendingDeleteFile.collectAsStateWithLifecycle()
    val pendingCancelTransfer by viewModel.pendingCancelTransfer.collectAsStateWithLifecycle()
    val duplicateGroups by viewModel.duplicateGroups.collectAsStateWithLifecycle()

    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showCreateZipDialog by remember { mutableStateOf(false) }
    var pendingZipName by remember { mutableStateOf("archive.zip") }
    var pendingNotificationAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingNotificationAction?.invoke()
        pendingNotificationAction = null
    }

    val runWithNotificationPermission: (() -> Unit) -> Unit = { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotificationAction = action
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val multiUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadUris(uris)
        }
    }

    val zipFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.createAndUploadZip(uris, pendingZipName)
        }
    }

    val strings = stringsFor(settings.language)

    CompositionLocalProvider(LocalStrings provides strings) {
        MyCloudTheme(darkTheme = settings.darkTheme) {
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isAppLocked -> {
                        PinLockOverlay(onVerifyPin = { pin -> viewModel.verifyPin(pin) })
                    }

                    authState !is TelegramAuthState.Ready -> {
                        AuthSetupScreen(
                            authState = authState,
                            authError = authError,
                            floodWaitSeconds = floodWaitSeconds,
                            currentLanguage = settings.language,
                            onLanguageChange = viewModel::setLanguage,
                            onSubmitApiCredentials = viewModel::submitApiCredentials,
                            onResetApiCredentials = viewModel::resetApiCredentials,
                            onSubmitPhone = viewModel::submitPhoneNumber,
                            onSubmitOtp = viewModel::submitAuthCode,
                            onSubmit2Fa = viewModel::submitTwoFactorPassword
                        )
                    }

                    else -> {
                        val navController = rememberNavController()
                        val navBackStackEntry by navController.currentBackStackEntryAsState()
                        val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_HOME
                        val snackbarHostState = remember { SnackbarHostState() }

                        LaunchedEffect(bannerMessage) {
                            bannerMessage?.let { msg ->
                                snackbarHostState.showSnackbar(msg)
                                viewModel.clearBannerMessage()
                            }
                        }

                        val activeTransferCount = transfers.count {
                            it.transferStatus in setOf(
                                TransferStatus.RUNNING,
                                TransferStatus.QUEUED,
                                TransferStatus.PAUSED,
                                TransferStatus.FLOOD_WAIT
                            )
                        }

                        val navItems = listOf(
                            BottomNavItem(ROUTE_HOME, strings.navHome, Icons.Filled.Home, Icons.Outlined.Home),
                            BottomNavItem(ROUTE_FILES, strings.navFiles, Icons.Filled.Folder, Icons.Outlined.Folder),
                            BottomNavItem(ROUTE_MEDIA, strings.navMedia, Icons.Filled.PermMedia, Icons.Outlined.PermMedia),
                            BottomNavItem(ROUTE_TRANSFERS, strings.navTransfers, Icons.Filled.SwapVert, Icons.Outlined.SwapVert),
                            BottomNavItem(ROUTE_SETTINGS, strings.navSettings, Icons.Filled.Settings, Icons.Outlined.Settings),
                        )

                        Scaffold(
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            floatingActionButton = {
                                if (currentRoute == ROUTE_HOME || currentRoute == ROUTE_FILES) {
                                    FloatingActionButton(
                                        onClick = { runWithNotificationPermission { multiUploadLauncher.launch(arrayOf("*/*")) } },
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.testTag("fab_upload")
                                    ) {
                                        Icon(
                                            Icons.Filled.CloudUpload,
                                            contentDescription = strings.uploadButton
                                        )
                                    }
                                }
                            },
                            bottomBar = {
                                NavigationBar {
                                    navItems.forEach { item ->
                                        val selected = currentRoute == item.route
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = {
                                                navController.navigate(item.route) {
                                                    popUpTo(navController.graph.findStartDestination().id) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                if (item.route == ROUTE_TRANSFERS && activeTransferCount > 0) {
                                                    BadgedBox(badge = {
                                                        Badge { Text(activeTransferCount.toString()) }
                                                    }) {
                                                        Icon(
                                                            if (selected) item.selectedIcon else item.unselectedIcon,
                                                            contentDescription = item.label
                                                        )
                                                    }
                                                } else {
                                                    Icon(
                                                        if (selected) item.selectedIcon else item.unselectedIcon,
                                                        contentDescription = item.label
                                                    )
                                                }
                                            },
                                            label = {
                                                Text(
                                                    text = item.label,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            modifier = Modifier.testTag("nav_${item.route}")
                                        )
                                    }
                                }
                            }
                        ) { innerPadding ->
                            NavHost(
                                navController = navController,
                                startDestination = ROUTE_HOME,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                composable(ROUTE_HOME) {
                                    HomeScreen(
                                        user = currentUser,
                                        connectionState = connectionState,
                                        allFiles = allFiles,
                                        favorites = favorites,
                                        defaultDestination = settings.defaultDestination,
                                        isSyncing = isSyncing,
                                        onSearchClick = {
                                            viewModel.selectCategory(null)
                                            navController.navigate(ROUTE_FILES)
                                        },
                                        onUploadClick = { runWithNotificationPermission { multiUploadLauncher.launch(arrayOf("*/*")) } },
                                        onDestinationSelected = viewModel::setDefaultDestination,
                                        onCategoryClick = { cat ->
                                            viewModel.selectCategory(cat)
                                            navController.navigate(ROUTE_FILES)
                                        },
                                        onSeeAllFiles = {
                                            viewModel.selectCategory(null)
                                            navController.navigate(ROUTE_FILES)
                                        },
                                        onSyncClick = viewModel::syncChannel,
                                        onFileClick = viewModel::openFile,
                                        onToggleFavorite = viewModel::toggleFavorite
                                    )
                                }

                                composable(ROUTE_FILES) {
                                    FilesScreen(
                                        files = filteredFiles,
                                        filterState = filterState,
                                        onQueryChange = viewModel::updateSearchQuery,
                                        onCategorySelect = viewModel::selectCategory,
                                        onSortChange = viewModel::setSortOrder,
                                        onToggleFavoritesFilter = viewModel::toggleFilterFavorites,
                                        onToggleSplitFilter = viewModel::toggleFilterSplit,
                                        onToggleMissingFilter = viewModel::toggleFilterMissing,
                                        onToggleGridView = viewModel::toggleGridView,
                                        onCreateZipClick = { showCreateZipDialog = true },
                                        onFindDuplicatesClick = viewModel::scanDuplicates,
                                        onVerifyFilesClick = viewModel::detectMissingFiles,
                                        onOpenFile = viewModel::openFile,
                                        onDownloadFile = viewModel::downloadFile,
                                        onToggleFavorite = viewModel::toggleFavorite,
                                        onShowInfo = viewModel::showFileInfo,
                                        onDeleteFile = viewModel::requestDelete
                                    )
                                }

                                composable(ROUTE_MEDIA) {
                                    MediaScreen(
                                        allFiles = allFiles,
                                        activeAudioFile = activeAudioFile,
                                        audioQueue = audioQueue,
                                        onOpenPhoto = viewModel::openPhotoAt,
                                        onOpenVideo = viewModel::openFile,
                                        onPlayAudio = viewModel::playAudioTrack,
                                        onCloseAudio = viewModel::closeAudioPlayer,
                                        onSaveAudioProgress = viewModel::savePlaybackPosition
                                    )
                                }

                                composable(ROUTE_TRANSFERS) {
                                    TransfersScreen(
                                        transfers = transfers,
                                        liveMetrics = liveMetrics,
                                        floodWaitSeconds = floodWaitSeconds,
                                        onPause = viewModel::pauseTransfer,
                                        onResumeOrRetry = viewModel::resumeTransfer,
                                        onRequestCancel = viewModel::requestCancelTransfer,
                                        onClearHistory = viewModel::clearTransferHistory
                                    )
                                }

                                composable(ROUTE_SETTINGS) {
                                    SettingsScreen(
                                        settings = settings,
                                        onDarkThemeChange = viewModel::setDarkTheme,
                                        onLanguageChange = viewModel::setLanguage,
                                        onDestinationChange = viewModel::setDefaultDestination,
                                        onSplitThresholdChange = viewModel::setSplitThresholdBytes,
                                        onSplitChunkSizeChange = viewModel::setSplitChunkSizeBytes,
                                        onSetupOrChangePin = { showPinSetupDialog = true },
                                        onDisablePin = viewModel::disablePin,
                                        onConfirmDeleteChange = viewModel::setConfirmBeforeDelete,
                                        onScanDuplicates = viewModel::scanDuplicates,
                                        onDetectMissingFiles = viewModel::detectMissingFiles,
                                        onSyncChannel = viewModel::syncChannel,
                                        onResetApiCredentials = viewModel::resetApiCredentials,
                                        onLogout = viewModel::logout
                                    )
                                }
                            }
                        }
                    }
                }

                // Fullscreen Overlays
                photoViewerState?.let { (photos, idx) ->
                    PhotoViewerOverlay(
                        photos = photos,
                        initialIndex = idx,
                        onClose = viewModel::closePhotoViewer
                    )
                }

                videoPlayerFile?.let { vid ->
                    VideoPlayerOverlay(
                        file = vid,
                        onSaveProgress = viewModel::savePlaybackPosition,
                        onClose = viewModel::closeVideoPlayer
                    )
                }

                pdfViewerState?.let { (cloudFile, localPdf) ->
                    PdfReaderOverlay(
                        file = cloudFile,
                        pdfFile = localPdf,
                        onClose = viewModel::closePdfViewer
                    )
                }

                // Modal Dialogs
                zipPreviewState?.let { (cloudFile, zipFile, entries) ->
                    ZipPreviewDialog(
                        file = cloudFile,
                        zipFile = zipFile,
                        entries = entries,
                        onExtract = { viewModel.extractZipArchive(cloudFile, zipFile) },
                        onClose = viewModel::closeZipPreview
                    )
                }

                if (showCreateZipDialog) {
                    CreateZipDialog(
                        onConfirmCreate = { archiveName ->
                            pendingZipName = archiveName
                            showCreateZipDialog = false
                            zipFilesLauncher.launch(arrayOf("*/*"))
                        },
                        onDismiss = { showCreateZipDialog = false }
                    )
                }

                selectedInfoFile?.let { infoFile ->
                    FileInfoDialog(
                        file = infoFile,
                        splitParts = viewModel.decodeSplitParts(infoFile),
                        onOpen = { viewModel.openFile(infoFile) },
                        onDownload = { viewModel.downloadFile(infoFile) },
                        onDelete = { viewModel.requestDelete(infoFile) },
                        onClose = viewModel::closeFileInfo
                    )
                }

                pendingDeleteFile?.let { delFile ->
                    DeleteConfirmDialog(
                        file = delFile,
                        onConfirm = { viewModel.confirmDelete(delFile) },
                        onDismiss = viewModel::dismissDeleteDialog
                    )
                }

                pendingCancelTransfer?.let { cancelTask ->
                    CancelTransferConfirmDialog(
                        task = cancelTask,
                        onConfirm = { viewModel.confirmCancelTransfer(cancelTask) },
                        onDismiss = viewModel::dismissCancelTransferDialog
                    )
                }

                duplicateGroups?.let { groups ->
                    DuplicateFinderDialog(
                        groups = groups,
                        onDeleteFile = viewModel::requestDelete,
                        onClose = viewModel::closeDuplicateFinder
                    )
                }

                if (showPinSetupDialog) {
                    PinSetupDialog(
                        onPinConfirmed = { newPin ->
                            viewModel.enablePin(newPin)
                            showPinSetupDialog = false
                        },
                        onDismiss = { showPinSetupDialog = false }
                    )
                }
            }
        }
    }
}
