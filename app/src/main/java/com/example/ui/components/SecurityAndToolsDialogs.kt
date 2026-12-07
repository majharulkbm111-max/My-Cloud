package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CloudFileEntity
import com.example.data.local.TransferTaskEntity
import com.example.domain.DuplicateGroup
import com.example.domain.ZipAndFileTools
import com.example.localization.LocalStrings
import kotlinx.coroutines.launch

@Composable
fun PinLockOverlay(
    onVerifyPin: suspend (String) -> Boolean,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var entered by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(s.enterPinTitle, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(20.dp))

            PinDotsRow(count = entered.length)
            errorMsg?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(28.dp))
            PinKeypad(
                onDigit = { digit ->
                    if (entered.length < 4) {
                        errorMsg = null
                        val next = entered + digit
                        entered = next
                        if (next.length == 4) {
                            scope.launch {
                                val ok = onVerifyPin(next)
                                if (!ok) {
                                    entered = ""
                                    errorMsg = s.wrongPinError
                                }
                            }
                        }
                    }
                },
                onBackspace = {
                    if (entered.isNotEmpty()) entered = entered.dropLast(1)
                }
            )
        }
    }
}

@Composable
fun PinSetupDialog(
    onPinConfirmed: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    var firstPin by remember { mutableStateOf("") }
    var secondPin by remember { mutableStateOf("") }
    var isConfirmStep by remember { mutableStateOf(false) }
    var mismatchError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isConfirmStep) s.confirmPinTitle else s.setPin) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                PinDotsRow(count = if (isConfirmStep) secondPin.length else firstPin.length)
                mismatchError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(16.dp))
                PinKeypad(
                    onDigit = { digit ->
                        mismatchError = null
                        if (!isConfirmStep) {
                            if (firstPin.length < 4) {
                                firstPin += digit
                                if (firstPin.length == 4) isConfirmStep = true
                            }
                        } else {
                            if (secondPin.length < 4) {
                                secondPin += digit
                                if (secondPin.length == 4) {
                                    if (secondPin == firstPin) {
                                        onPinConfirmed(secondPin)
                                    } else {
                                        mismatchError = s.wrongPinError
                                        secondPin = ""
                                    }
                                }
                            }
                        }
                    },
                    onBackspace = {
                        if (!isConfirmStep && firstPin.isNotEmpty()) firstPin = firstPin.dropLast(1)
                        else if (isConfirmStep && secondPin.isNotEmpty()) secondPin = secondPin.dropLast(1)
                    }
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

@Composable
private fun PinDotsRow(count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(4) { idx ->
            val filled = idx < count
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(
                        if (filled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline
                    )
            )
        }
    }
}

@Composable
private fun PinKeypad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("", "0", "DEL")
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { key ->
                    when (key) {
                        "" -> Spacer(Modifier.size(64.dp))
                        "DEL" -> Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onBackspace),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Delete digit")
                        }
                        else -> Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .clickable { onDigit(key) }
                                .testTag("pin_key_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(key, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DeleteConfirmDialog(
    file: CloudFileEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.confirmDeleteTitle) },
        text = { Text("${file.name}\n\n${s.confirmDeleteMessage}") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(s.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

@Composable
fun CancelTransferConfirmDialog(
    task: TransferTaskEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val displayName = ZipAndFileTools.truncateMiddleKeepingExtension(task.fileName, 36)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.confirmCancelTitle) },
        text = { Text("$displayName\n\n${s.confirmCancelMessage}") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("confirm_cancel_transfer_button")
            ) {
                Text(s.cancel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_cancel_transfer_button")
            ) {
                Text(s.close)
            }
        }
    )
}

@Composable
fun DuplicateFinderDialog(
    groups: List<DuplicateGroup>,
    onDeleteFile: (CloudFileEntity) -> Unit,
    onClose: () -> Unit,
) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(s.duplicateFinderTitle) },
        text = {
            if (groups.isEmpty()) {
                Text(s.noDuplicatesFound, style = MaterialTheme.typography.bodyLarge)
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(groups, key = { it.signature }) { group ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${group.files.size} copies • Reclaim ${ZipAndFileTools.formatBytes(group.wastedBytes)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(4.dp))
                                group.files.forEach { file ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = file.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { onDeleteFile(file) }) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = s.delete,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(s.close) }
        }
    )
}
