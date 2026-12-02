package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.data.local.FileCategory
import com.example.data.local.UploadDestination
import com.example.data.telegram.TelegramConnectionState
import com.example.data.telegram.TelegramUserInfo
import com.example.domain.ZipAndFileTools
import com.example.localization.LocalStrings
import com.example.ui.theme.CategoryArchiveColor
import com.example.ui.theme.CategoryAudioColor
import com.example.ui.theme.CategoryDocumentColor
import com.example.ui.theme.CategoryOtherColor
import com.example.ui.theme.CategoryPhotoColor
import com.example.ui.theme.CategoryVideoColor
import com.example.ui.theme.StatusConnectedGreen
import com.example.ui.theme.StatusWarningAmber

@Composable
fun HomeScreen(
    user: TelegramUserInfo?,
    connectionState: TelegramConnectionState,
    allFiles: List<CloudFileEntity>,
    favorites: List<CloudFileEntity>,
    defaultDestination: UploadDestination,
    isSyncing: Boolean,
    onSearchClick: () -> Unit,
    onUploadClick: () -> Unit,
    onDestinationSelected: (UploadDestination) -> Unit,
    onCategoryClick: (FileCategory) -> Unit,
    onSeeAllFiles: () -> Unit,
    onSyncClick: () -> Unit,
    onFileClick: (CloudFileEntity) -> Unit,
    onToggleFavorite: (CloudFileEntity) -> Unit,
) {
    val s = LocalStrings.current
    val totalSize = allFiles.sumOf { it.size }
    val byCategory = allFiles.groupBy { it.fileCategory }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Search Bar
        item {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .clickable(onClick = onSearchClick)
                    .testTag("home_search_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = s.searchPlaceholder,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = s.searchPlaceholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onSyncClick, modifier = Modifier.testTag("home_sync_button")) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = s.syncChannel,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            if (isSyncing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
        }

        // Account Card
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val initials = (user?.fullName ?: "MC")
                        .split(" ")
                        .take(2)
                        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                        .joinToString("")
                        .ifBlank { "MC" }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = user?.fullName ?: s.appTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = user?.username ?: "@telegram",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val (badgeColor, badgeText) = when (connectionState) {
                        TelegramConnectionState.READY -> StatusConnectedGreen to s.connected
                        TelegramConnectionState.WAITING_FOR_NETWORK -> StatusWarningAmber to s.disconnected
                        else -> MaterialTheme.colorScheme.primary to s.reconnecting
                    }
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = badgeColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Storage Card with Colored Segmented Bar + Upload + Target Switcher
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = s.storageOverview,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = ZipAndFileTools.formatBytes(totalSize),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${allFiles.size} ${s.filesCountSuffix}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Button(
                            onClick = onUploadClick,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.testTag("home_upload_button")
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.uploadButton)
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Multi-colored storage breakdown bar
                    StorageBreakdownBar(byCategory = byCategory, totalSize = totalSize)

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LegendDot(CategoryPhotoColor, s.catPhotos)
                        LegendDot(CategoryVideoColor, s.catVideos)
                        LegendDot(CategoryAudioColor, s.catAudio)
                        LegendDot(CategoryDocumentColor, s.catDocuments)
                    }

                    Spacer(Modifier.height(12.dp))

                    // Quick destination toggle: MyCloud Storage channel vs Saved Messages
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = defaultDestination == UploadDestination.MY_CLOUD_CHANNEL,
                            onClick = { onDestinationSelected(UploadDestination.MY_CLOUD_CHANNEL) },
                            leadingIcon = { Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(s.channelMyCloudStorage, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = defaultDestination == UploadDestination.SAVED_MESSAGES,
                            onClick = { onDestinationSelected(UploadDestination.SAVED_MESSAGES) },
                            leadingIcon = { Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(s.quickSaveSavedMessages, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Favorites Horizontal Strip
        if (favorites.isNotEmpty()) {
            item {
                Column {
                    Text(
                        text = s.favorites,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(favorites.take(10), key = { it.id }) { fav ->
                            Card(
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                modifier = Modifier
                                    .width(156.dp)
                                    .clickable { onFileClick(fav) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = iconForCategory(fav.fileCategory),
                                            contentDescription = null,
                                            tint = colorForCategory(fav.fileCategory),
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = StatusWarningAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = fav.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = ZipAndFileTools.formatBytes(fav.size),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Category Cards (2-column layout inside LazyColumn)
        item {
            Text(
                text = s.categories,
                style = MaterialTheme.typography.titleMedium
            )
        }

        val catPairs = FileCategory.entries.chunked(2)
        items(catPairs) { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pair.forEach { cat ->
                    val itemsInCat = byCategory[cat].orEmpty()
                    val catBytes = itemsInCat.sumOf { it.size }
                    CategoryTileCard(
                        title = categoryLabel(cat, s),
                        count = itemsInCat.size,
                        sizeText = ZipAndFileTools.formatBytes(catBytes),
                        icon = iconForCategory(cat),
                        accent = colorForCategory(cat),
                        onClick = { onCategoryClick(cat) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("category_card_${cat.name.lowercase()}")
                    )
                }
            }
        }

        // Recently Uploaded Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(s.recentlyUploaded, style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onSeeAllFiles) {
                    Text(s.seeAll)
                }
            }
        }

        if (allFiles.isEmpty()) {
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(s.noFilesYet, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            s.noFilesHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(allFiles.take(8), key = { it.id }) { file ->
                CloudFileRowCard(
                    file = file,
                    onClick = { onFileClick(file) },
                    onToggleFavorite = { onToggleFavorite(file) }
                )
            }
        }
    }
}

@Composable
private fun StorageBreakdownBar(
    byCategory: Map<FileCategory, List<CloudFileEntity>>,
    totalSize: Long,
) {
    val segments = listOf(
        FileCategory.PHOTOS to CategoryPhotoColor,
        FileCategory.VIDEOS to CategoryVideoColor,
        FileCategory.AUDIO to CategoryAudioColor,
        FileCategory.DOCUMENTS to CategoryDocumentColor,
        FileCategory.ARCHIVES to CategoryArchiveColor,
        FileCategory.OTHER to CategoryOtherColor,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        if (totalSize > 0L) {
            segments.forEach { (cat, color) ->
                val catSize = byCategory[cat]?.sumOf { it.size } ?: 0L
                val weight = (catSize.toFloat() / totalSize.toFloat())
                if (weight > 0.01f) {
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .height(10.dp)
                            .background(color)
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CategoryTileCard(
    title: String,
    count: Int,
    sizeText: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$count • $sizeText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CloudFileRowCard(
    file: CloudFileEntity,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val accent = colorForCategory(file.fileCategory)
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(iconForCategory(file.fileCategory), contentDescription = null, tint = accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = ZipAndFileTools.formatBytes(file.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (file.isSplitArchive) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "SPLIT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (file.isMissingOnTelegram) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "MISSING",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (file.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = "Favorite",
                    tint = if (file.favorite) StatusWarningAmber else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

fun iconForCategory(category: FileCategory): ImageVector = when (category) {
    FileCategory.PHOTOS -> Icons.Rounded.Image
    FileCategory.VIDEOS -> Icons.Rounded.VideoFile
    FileCategory.AUDIO -> Icons.Rounded.AudioFile
    FileCategory.DOCUMENTS -> Icons.Rounded.Description
    FileCategory.ARCHIVES -> Icons.Rounded.FolderZip
    FileCategory.OTHER -> Icons.Rounded.InsertDriveFile
}

fun colorForCategory(category: FileCategory): Color = when (category) {
    FileCategory.PHOTOS -> CategoryPhotoColor
    FileCategory.VIDEOS -> CategoryVideoColor
    FileCategory.AUDIO -> CategoryAudioColor
    FileCategory.DOCUMENTS -> CategoryDocumentColor
    FileCategory.ARCHIVES -> CategoryArchiveColor
    FileCategory.OTHER -> CategoryOtherColor
}

fun categoryLabel(category: FileCategory, s: com.example.localization.CloudStrings): String = when (category) {
    FileCategory.PHOTOS -> s.catPhotos
    FileCategory.VIDEOS -> s.catVideos
    FileCategory.AUDIO -> s.catAudio
    FileCategory.DOCUMENTS -> s.catDocuments
    FileCategory.ARCHIVES -> s.catArchives
    FileCategory.OTHER -> s.catOther
}
