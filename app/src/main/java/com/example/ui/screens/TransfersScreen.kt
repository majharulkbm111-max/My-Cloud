package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.data.local.TransferDirection
import com.example.data.local.TransferLiveMetrics
import com.example.data.local.TransferStatus
import com.example.data.local.TransferTaskEntity
import com.example.domain.ZipAndFileTools
import com.example.localization.LocalStrings
import com.example.ui.theme.StatusConnectedGreen
import com.example.ui.theme.StatusErrorRed
import com.example.ui.theme.StatusWarningAmber
import java.util.Locale

@Composable
fun TransfersScreen(
    transfers: List<TransferTaskEntity>,
    liveMetrics: Map<String, TransferLiveMetrics>,
    floodWaitSeconds: Int,
    onPause: (String) -> Unit,
    onResumeOrRetry: (TransferTaskEntity) -> Unit,
    onRequestCancel: (TransferTaskEntity) -> Unit,
    onClearHistory: () -> Unit,
) {
    val s = LocalStrings.current
    val active = transfers.filter {
        it.transferStatus in setOf(
            TransferStatus.QUEUED,
            TransferStatus.RUNNING,
            TransferStatus.PAUSED,
            TransferStatus.FLOOD_WAIT
        )
    }
    val history = transfers.filter {
        it.transferStatus in setOf(
            TransferStatus.COMPLETED,
            TransferStatus.FAILED,
            TransferStatus.CANCELLED
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (floodWaitSeconds > 0) {
            item {
                Surface(
                    color = StatusWarningAmber.copy(alpha = 0.18f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = StatusWarningAmber)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${s.floodWaitNotice} ${floodWaitSeconds}s",
                            style = MaterialTheme.typography.bodyMedium,
                            color = StatusWarningAmber
                        )
                    }
                }
            }
        }

        if (transfers.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.noTransfers,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (active.isNotEmpty()) {
            item {
                Text(s.activeTransfers, style = MaterialTheme.typography.titleMedium)
            }
            items(active, key = { it.id }) { task ->
                TransferTaskCard(
                    task = task,
                    metrics = liveMetrics[task.id],
                    onPause = { onPause(task.id) },
                    onResumeOrRetry = { onResumeOrRetry(task) },
                    onRequestCancel = { onRequestCancel(task) }
                )
            }
        }

        if (history.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(s.transferHistory, style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = onClearHistory,
                        modifier = Modifier.testTag("clear_transfer_history")
                    ) {
                        Text(s.clearHistory)
                    }
                }
            }
            items(history, key = { it.id }) { task ->
                TransferTaskCard(
                    task = task,
                    metrics = null,
                    onPause = {},
                    onResumeOrRetry = { onResumeOrRetry(task) },
                    onRequestCancel = {}
                )
            }
        }
    }
}

@Composable
private fun TransferTaskCard(
    task: TransferTaskEntity,
    metrics: TransferLiveMetrics?,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onRequestCancel: () -> Unit,
) {
    val s = LocalStrings.current
    val status = task.transferStatus
    val isUpload = task.transferDirection == TransferDirection.UPLOAD

    val statusLabel = when (status) {
        TransferStatus.RUNNING, TransferStatus.QUEUED -> if (isUpload) s.statusUploading else s.statusDownloading
        TransferStatus.PAUSED -> s.statusPaused
        TransferStatus.FAILED -> s.statusFailed
        TransferStatus.COMPLETED -> s.statusCompleted
        TransferStatus.CANCELLED -> s.statusCancelled
        TransferStatus.FLOOD_WAIT -> s.statusRetrying
    }

    val statusColor = when (status) {
        TransferStatus.COMPLETED -> StatusConnectedGreen
        TransferStatus.FAILED -> StatusErrorRed
        TransferStatus.FLOOD_WAIT -> StatusWarningAmber
        TransferStatus.PAUSED -> MaterialTheme.colorScheme.secondary
        TransferStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
        TransferStatus.RUNNING, TransferStatus.QUEUED -> MaterialTheme.colorScheme.primary
    }

    val speedMbPerSec = (metrics?.speedBytesPerSec ?: 0.0) / (1024.0 * 1024.0)
    val etaSeconds = metrics?.etaSeconds ?: -1L
    val isActive = status in setOf(TransferStatus.RUNNING, TransferStatus.QUEUED, TransferStatus.FLOOD_WAIT)

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("transfer_card_${task.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (status) {
                        TransferStatus.COMPLETED -> Icons.Rounded.CheckCircle
                        TransferStatus.FAILED -> Icons.Rounded.ErrorOutline
                        TransferStatus.FLOOD_WAIT -> Icons.Rounded.WarningAmber
                        else -> if (isUpload) Icons.Rounded.CloudUpload else Icons.Rounded.CloudDownload
                    },
                    contentDescription = statusLabel,
                    tint = statusColor,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    MiddleEllipsisFileName(
                        fileName = task.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = statusColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                modifier = Modifier
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("transfer_status_${task.id}")
                            )
                        }
                        Text(
                            text = "${task.progressPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (task.totalParts > 1) {
                            Text(
                                text = "${s.uploadingPart} ${task.currentPart}/${task.totalParts}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                when (status) {
                    TransferStatus.RUNNING, TransferStatus.QUEUED, TransferStatus.FLOOD_WAIT -> {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier.testTag("transfer_pause_${task.id}")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = s.pause)
                        }
                        IconButton(
                            onClick = onRequestCancel,
                            modifier = Modifier.testTag("transfer_cancel_${task.id}")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = s.cancel)
                        }
                    }
                    TransferStatus.PAUSED -> {
                        IconButton(
                            onClick = onResumeOrRetry,
                            modifier = Modifier.testTag("transfer_resume_${task.id}")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = s.resume)
                        }
                        IconButton(
                            onClick = onRequestCancel,
                            modifier = Modifier.testTag("transfer_cancel_${task.id}")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = s.cancel)
                        }
                    }
                    TransferStatus.FAILED, TransferStatus.CANCELLED -> {
                        IconButton(
                            onClick = onResumeOrRetry,
                            modifier = Modifier.testTag("transfer_retry_${task.id}")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = s.retry)
                        }
                    }
                    TransferStatus.COMPLETED -> Unit
                }
            }

            if (status != TransferStatus.COMPLETED && status != TransferStatus.CANCELLED) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { task.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${ZipAndFileTools.formatBytes(task.transferredBytes)} / ${ZipAndFileTools.formatBytes(task.totalBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val rightMetric = when {
                    isActive -> {
                        val speedText = String.format(Locale.US, "%.2f MB/s", speedMbPerSec)
                        val etaText = formatEta(etaSeconds)
                        if (etaText != null) "$speedText • ${s.etaLabel} $etaText" else speedText
                    }
                    status == TransferStatus.PAUSED -> "0.00 MB/s"
                    else -> ""
                }
                if (rightMetric.isNotEmpty()) {
                    Text(
                        text = rightMetric,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val detail = task.errorMessage ?: task.statusDetail
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (task.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MiddleEllipsisFileName(
    fileName: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier) {
        val maxWidthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }
        val display = remember(fileName, maxWidthPx, style) {
            val fullWidth = textMeasurer.measure(fileName, style = style, maxLines = 1).size.width
            if (fullWidth <= maxWidthPx) {
                fileName
            } else {
                val dotIndex = fileName.lastIndexOf('.')
                val hasExt = dotIndex > 0 && dotIndex < fileName.length - 1 && (fileName.length - dotIndex) <= 10
                val ext = if (hasExt) fileName.substring(dotIndex) else ""
                val base = if (hasExt) fileName.substring(0, dotIndex) else fileName

                var low = 4
                var high = base.length
                var best = ZipAndFileTools.truncateMiddleKeepingExtension(fileName, 16)
                while (low <= high) {
                    val mid = (low + high) ushr 1
                    val front = ((mid * 2) / 3).coerceAtLeast(2)
                    val back = (mid - front).coerceAtLeast(1)
                    val candidate = if (front + back >= base.length) {
                        fileName
                    } else {
                        "${base.take(front)}...${base.takeLast(back)}$ext"
                    }
                    val width = textMeasurer.measure(candidate, style = style, maxLines = 1).size.width
                    if (width <= maxWidthPx) {
                        best = candidate
                        low = mid + 1
                    } else {
                        high = mid - 1
                    }
                }
                best
            }
        }
        Text(
            text = display,
            style = style,
            maxLines = 1
        )
    }
}

private fun formatEta(etaSeconds: Long): String? {
    if (etaSeconds < 0L) return null
    val hours = etaSeconds / 3600L
    val mins = (etaSeconds % 3600L) / 60L
    val secs = etaSeconds % 60L
    return when {
        hours > 0L -> String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        mins > 0L -> String.format(Locale.US, "%02d:%02d", mins, secs)
        else -> "${secs}s"
    }
}
