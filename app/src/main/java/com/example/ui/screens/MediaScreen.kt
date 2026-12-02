package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.example.data.local.CloudFileEntity
import com.example.data.local.FileCategory
import com.example.domain.ZipAndFileTools
import com.example.localization.LocalStrings
import com.example.ui.MediaTab
import com.example.ui.theme.CategoryAudioColor
import com.example.ui.theme.CategoryPhotoColor
import com.example.ui.theme.CategoryVideoColor
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun MediaScreen(
    allFiles: List<CloudFileEntity>,
    activeAudioFile: CloudFileEntity?,
    audioQueue: List<CloudFileEntity>,
    onOpenPhoto: (List<CloudFileEntity>, Int) -> Unit,
    onOpenVideo: (CloudFileEntity) -> Unit,
    onPlayAudio: (CloudFileEntity) -> Unit,
    onCloseAudio: () -> Unit,
    onSaveAudioProgress: (String, Long, Long) -> Unit,
) {
    val s = LocalStrings.current
    var selectedTab by remember { mutableStateOf(MediaTab.PHOTOS) }

    val photos = remember(allFiles) { allFiles.filter { it.fileCategory == FileCategory.PHOTOS } }
    val videos = remember(allFiles) { allFiles.filter { it.fileCategory == FileCategory.VIDEOS } }
    val audios = remember(allFiles) { allFiles.filter { it.fileCategory == FileCategory.AUDIO } }
    val continueWatching = remember(allFiles) {
        allFiles.filter {
            (it.fileCategory == FileCategory.VIDEOS || it.fileCategory == FileCategory.AUDIO) &&
                it.lastPlaybackPositionMs > 1500L
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab.ordinal) {
            Tab(
                selected = selectedTab == MediaTab.PHOTOS,
                onClick = { selectedTab = MediaTab.PHOTOS },
                text = { Text("${s.mediaPhotos} (${photos.size})") }
            )
            Tab(
                selected = selectedTab == MediaTab.VIDEOS,
                onClick = { selectedTab = MediaTab.VIDEOS },
                text = { Text("${s.mediaVideos} (${videos.size})") }
            )
            Tab(
                selected = selectedTab == MediaTab.AUDIO,
                onClick = { selectedTab = MediaTab.AUDIO },
                text = { Text("${s.mediaAudio} (${audios.size})") }
            )
        }

        // Continue Watching Carousel
        if (continueWatching.isNotEmpty()) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Text(
                    text = s.continueWatching,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(continueWatching, key = { it.id }) { item ->
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier
                                .width(200.dp)
                                .clickable {
                                    if (item.fileCategory == FileCategory.VIDEOS) onOpenVideo(item)
                                    else onPlayAudio(item)
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(6.dp))
                                val frac = if (item.durationMs > 0L) {
                                    (item.lastPlaybackPositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0.3f
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                MediaTab.PHOTOS -> {
                    if (photos.isEmpty()) {
                        EmptyMediaState(s.catPhotos)
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(112.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(photos, key = { _, it -> it.id }) { idx, photo ->
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(CategoryPhotoColor.copy(alpha = 0.14f))
                                        .clickable { onOpenPhoto(photos, idx) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    val local = photo.localPath?.takeIf { File(it).exists() }
                                    if (local != null) {
                                        AsyncImage(
                                            model = File(local),
                                            contentDescription = photo.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.padding(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Image, contentDescription = null, tint = CategoryPhotoColor)
                                            Text(
                                                text = photo.name,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                MediaTab.VIDEOS -> {
                    if (videos.isEmpty()) {
                        EmptyMediaState(s.catVideos)
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(videos, key = { it.id }) { vid ->
                                Card(
                                    shape = MaterialTheme.shapes.medium,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenVideo(vid) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(CategoryVideoColor.copy(alpha = 0.18f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.VideoFile, contentDescription = null, tint = CategoryVideoColor)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(vid.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                ZipAndFileTools.formatBytes(vid.size),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }

                MediaTab.AUDIO -> {
                    if (audios.isEmpty()) {
                        EmptyMediaState(s.catAudio)
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 140.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(audios, key = { it.id }) { track ->
                                val isCurrent = activeAudioFile?.id == track.id
                                Card(
                                    shape = MaterialTheme.shapes.medium,
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPlayAudio(track) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(CategoryAudioColor.copy(alpha = 0.18f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = CategoryAudioColor)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(track.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                ZipAndFileTools.formatBytes(track.size),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play audio")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // In-App Audio Queue Player Bar
            if (activeAudioFile != null && activeAudioFile.localPath != null && File(activeAudioFile.localPath).exists()) {
                AudioQueueMiniPlayer(
                    track = activeAudioFile,
                    queue = audioQueue,
                    onSelectTrack = onPlayAudio,
                    onClose = onCloseAudio,
                    onSaveProgress = onSaveAudioProgress,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyMediaState(label: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AudioQueueMiniPlayer(
    track: CloudFileEntity,
    queue: List<CloudFileEntity>,
    onSelectTrack: (CloudFileEntity) -> Unit,
    onClose: () -> Unit,
    onSaveProgress: (String, Long, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val player = remember(track.id) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(File(track.localPath!!).toURI().toString()))
            prepare()
            if (track.lastPlaybackPositionMs > 0L) seekTo(track.lastPlaybackPositionMs)
            playWhenReady = true
        }
    }
    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(1L) }
    var speed by remember { mutableFloatStateOf(1f) }

    DisposableEffect(track.id) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        }
        player.addListener(listener)
        onDispose {
            onSaveProgress(track.id, player.currentPosition, player.duration.coerceAtLeast(1L))
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(track.id) {
        while (true) {
            positionMs = player.currentPosition
            durationMs = player.duration.coerceAtLeast(1L)
            delay(400)
        }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = CategoryAudioColor)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${s.playQueue}: ${queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0) + 1}/${queue.size.coerceAtLeast(1)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val speeds = listOf(1f, 1.25f, 1.5f, 2f)
                FilterChip(
                    selected = speed != 1f,
                    onClick = {
                        val next = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                        speed = next
                        player.playbackParameters = PlaybackParameters(next)
                    },
                    label = { Text("${speed}x") }
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = s.close)
                }
            }

            Slider(
                value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = { frac -> player.seekTo((frac * durationMs).toLong()) },
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val idx = queue.indexOfFirst { it.id == track.id }
                IconButton(
                    onClick = { if (idx > 0) onSelectTrack(queue[idx - 1]) },
                    enabled = idx > 0
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                }
                IconButton(
                    onClick = { if (player.isPlaying) player.pause() else player.play() },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play or Pause",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                IconButton(
                    onClick = { if (idx in 0 until queue.lastIndex) onSelectTrack(queue[idx + 1]) },
                    enabled = idx in 0 until queue.lastIndex
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
                }
            }
        }
    }
}
