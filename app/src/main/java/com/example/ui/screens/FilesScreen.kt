package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.CloudFileEntity
import com.example.data.local.FileCategory
import com.example.domain.ZipAndFileTools
import com.example.localization.LocalStrings
import com.example.ui.FilesFilterState
import com.example.ui.SortOrder
import com.example.ui.theme.StatusWarningAmber
import java.io.File

@Composable
fun FilesScreen(
    files: List<CloudFileEntity>,
    filterState: FilesFilterState,
    onQueryChange: (String) -> Unit,
    onCategorySelect: (FileCategory?) -> Unit,
    onSortChange: (SortOrder) -> Unit,
    onToggleFavoritesFilter: () -> Unit,
    onToggleSplitFilter: () -> Unit,
    onToggleMissingFilter: () -> Unit,
    onToggleGridView: () -> Unit,
    onCreateZipClick: () -> Unit,
    onFindDuplicatesClick: () -> Unit,
    onVerifyFilesClick: () -> Unit,
    onOpenFile: (CloudFileEntity) -> Unit,
    onDownloadFile: (CloudFileEntity) -> Unit,
    onToggleFavorite: (CloudFileEntity) -> Unit,
    onShowInfo: (CloudFileEntity) -> Unit,
    onDeleteFile: (CloudFileEntity) -> Unit,
) {
    val s = LocalStrings.current
    val tabs: List<FileCategory?> = listOf(null) + FileCategory.entries
    val selectedTabIndex = tabs.indexOf(filterState.selectedCategory).coerceAtLeast(0)
    var showSortMenu by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search Box
        OutlinedTextField(
            value = filterState.query,
            onValueChange = onQueryChange,
            placeholder = { Text(s.searchPlaceholder) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (filterState.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("files_search_input")
        )

        // Category Tabs
        ScrollableTabRow(
            selectedTabIndex = selectedTabIndex,
            edgePadding = 16.dp,
            containerColor = MaterialTheme.colorScheme.background,
            divider = {}
        ) {
            tabs.forEachIndexed { idx, cat ->
                val label = if (cat == null) s.catAll else categoryLabel(cat, s)
                Tab(
                    selected = selectedTabIndex == idx,
                    onClick = { onCategorySelect(cat) },
                    text = { Text(label) }
                )
            }
        }

        // Filter + Sort + View Mode Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                AssistChip(
                    onClick = { showSortMenu = true },
                    leadingIcon = { Icon(Icons.Rounded.Sort, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = {
                        Text(
                            when (filterState.sortOrder) {
                                SortOrder.DATE_DESC -> s.sortByDate
                                SortOrder.NAME_ASC -> s.sortByName
                                SortOrder.SIZE_DESC -> s.sortBySize
                            }
                        )
                    }
                )
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(s.sortByDate) },
                        onClick = { onSortChange(SortOrder.DATE_DESC); showSortMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text(s.sortByName) },
                        onClick = { onSortChange(SortOrder.NAME_ASC); showSortMenu = false }
                    )
                    DropdownMenuItem(
                        text = { Text(s.sortBySize) },
                        onClick = { onSortChange(SortOrder.SIZE_DESC); showSortMenu = false }
                    )
                }
            }

            FilterChip(
                selected = filterState.onlyFavorites,
                onClick = onToggleFavoritesFilter,
                label = { Text(s.filterFavorites) }
            )
            FilterChip(
                selected = filterState.onlySplit,
                onClick = onToggleSplitFilter,
                label = { Text(s.filterSplitFiles) }
            )
            FilterChip(
                selected = filterState.onlyMissing,
                onClick = onToggleMissingFilter,
                label = { Text(s.filterMissing) }
            )
            IconButton(onClick = onToggleGridView, modifier = Modifier.testTag("toggle_grid_list")) {
                Icon(
                    imageVector = if (filterState.isGridView) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = if (filterState.isGridView) s.listView else s.gridView
                )
            }
        }

        // Quick Tools Row (Create ZIP, Duplicate Finder, Integrity Verify)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(
                onClick = onCreateZipClick,
                leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(s.createZip) },
                modifier = Modifier.testTag("files_create_zip_chip")
            )
            AssistChip(
                onClick = onFindDuplicatesClick,
                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(s.findDuplicates) },
                modifier = Modifier.testTag("files_duplicates_chip")
            )
            AssistChip(
                onClick = onVerifyFilesClick,
                leadingIcon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(s.verifyIntegrity) },
                modifier = Modifier.testTag("files_verify_chip")
            )
        }

        if (files.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.noFilesYet,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (filterState.isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(files, key = { it.id }) { file ->
                    FileGridCard(
                        file = file,
                        onOpen = { onOpenFile(file) },
                        onDownload = { onDownloadFile(file) },
                        onToggleFavorite = { onToggleFavorite(file) },
                        onInfo = { onShowInfo(file) },
                        onDelete = { onDeleteFile(file) }
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(files, key = { it.id }) { file ->
                    FileListCard(
                        file = file,
                        onOpen = { onOpenFile(file) },
                        onDownload = { onDownloadFile(file) },
                        onToggleFavorite = { onToggleFavorite(file) },
                        onInfo = { onShowInfo(file) },
                        onDelete = { onDeleteFile(file) }
                    )
                }
            }
        }
    }
}

@Composable
private fun FileListCard(
    file: CloudFileEntity,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit,
) {
    val s = LocalStrings.current
    var menuExpanded by remember { mutableStateOf(false) }
    val accent = colorForCategory(file.fileCategory)

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val localImg = file.localPath?.takeIf { file.fileCategory == FileCategory.PHOTOS && File(it).exists() }
            if (localImg != null) {
                AsyncImage(
                    model = File(localImg),
                    contentDescription = file.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(iconForCategory(file.fileCategory), contentDescription = null, tint = accent)
                }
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
                    contentDescription = s.favoriteToggle,
                    tint = if (file.favorite) StatusWarningAmber else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More actions")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(s.open) },
                        onClick = { menuExpanded = false; onOpen() }
                    )
                    DropdownMenuItem(
                        text = { Text(s.download) },
                        leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        onClick = { menuExpanded = false; onDownload() }
                    )
                    DropdownMenuItem(
                        text = { Text(s.fileInfo) },
                        leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        onClick = { menuExpanded = false; onInfo() }
                    )
                    DropdownMenuItem(
                        text = { Text(s.delete, color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun FileGridCard(
    file: CloudFileEntity,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onToggleFavorite: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit,
) {
    val s = LocalStrings.current
    var menuExpanded by remember { mutableStateOf(false) }
    val accent = colorForCategory(file.fileCategory)

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.clickable(onClick = onOpen)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                val localImg = file.localPath?.takeIf { file.fileCategory == FileCategory.PHOTOS && File(it).exists() }
                if (localImg != null) {
                    AsyncImage(
                        model = File(localImg),
                        contentDescription = file.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        iconForCategory(file.fileCategory),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(38.dp)
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        imageVector = if (file.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = s.favoriteToggle,
                        tint = if (file.favorite) StatusWarningAmber else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = ZipAndFileTools.formatBytes(file.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text(s.download) }, onClick = { menuExpanded = false; onDownload() })
                        DropdownMenuItem(text = { Text(s.fileInfo) }, onClick = { menuExpanded = false; onInfo() })
                        DropdownMenuItem(
                            text = { Text(s.delete, color = MaterialTheme.colorScheme.error) },
                            onClick = { menuExpanded = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}
