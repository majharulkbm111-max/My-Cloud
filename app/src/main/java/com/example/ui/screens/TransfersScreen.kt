package com.example.ui.screens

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TransferDirection
import com.example.data.local.TransferStatus
import com.example.data.local.TransferTaskEntity
import com.example.domain.ZipAndFileTools
import com.example.localization.LocalStrings
import com.example.ui.theme.StatusConnectedGreen
import com.example.ui.theme.StatusErrorRed
import com.example.ui.theme.StatusWarningAmber

@Composable
fun TransfersScreen(
    transfers: List<TransferTaskEntity>,
    floodWaitSeconds: Int,
    onPause: (String) -> Unit,
    onResumeOrRetry: (TransferTaskEntity) -> Unit,
    onCancel: (String) -> Unit,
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
                    onPause = { onPause(task.id) },
                    onResumeOrRetry = { onResumeOrRetry(task) },
                    onCancel = { onCancel(task.id) }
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
                    onPause = {},
                    onResumeOrRetry = { onResumeOrRetry(task) },
                    onCancel = {}
                )
            }
        }
    }
}

@Composable
private fun TransferTaskCard(
    task: TransferTaskEntity,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val s = LocalStrings.current
    val status = task.transferStatus
    val isUpload = task.transferDirection == TransferDirection.UPLOAD

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (status) {
                        TransferStatus.COMPLETED -> Icons.Rounded.CheckCircle
                        TransferStatus.FAILED -> Icons.Rounded.ErrorOutline
                        else -> if (isUpload) Icons.Rounded.CloudUpload else Icons.Rounded.CloudDownload
                    },
                    contentDescription = null,
                    tint = when (status) {
                        TransferStatus.COMPLETED -> StatusConnectedGreen
                        TransferStatus.FAILED -> StatusErrorRed
                        else -> MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(26.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val partBadge = if (task.totalParts > 1) {
                        " • ${s.uploadingPart} ${task.currentPart}/${task.totalParts}"
                    } else ""
                    Text(
                        text = "${ZipAndFileTools.formatBytes(task.transferredBytes)} / ${ZipAndFileTools.formatBytes(task.totalBytes)}$partBadge",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (status) {
                    TransferStatus.RUNNING, TransferStatus.QUEUED -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Rounded.Pause, contentDescription = s.pause)
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Rounded.Close, contentDescription = s.cancel)
                        }
                    }
                    TransferStatus.PAUSED -> {
                        IconButton(onClick = onResumeOrRetry) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = s.resume)
                        }
                        IconButton(onClick = onCancel) {
                            Icon(Icons.Rounded.Close, contentDescription = s.cancel)
                        }
                    }
                    TransferStatus.FAILED, TransferStatus.CANCELLED -> {
                        IconButton(onClick = onResumeOrRetry) {
                            Icon(Icons.Rounded.Refresh, contentDescription = s.retry)
                        }
                    }
                    TransferStatus.COMPLETED, TransferStatus.FLOOD_WAIT -> Unit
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

            val detail = task.errorMessage ?: task.statusDetail
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (task.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
