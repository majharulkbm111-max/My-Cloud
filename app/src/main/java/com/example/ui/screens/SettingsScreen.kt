package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.UploadDestination
import com.example.data.prefs.UserSettings
import com.example.localization.AppLanguage
import com.example.localization.LocalStrings

@Composable
fun SettingsScreen(
    settings: UserSettings,
    onDarkThemeChange: (Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onDestinationChange: (UploadDestination) -> Unit,
    onSplitThresholdChange: (Long) -> Unit,
    onSplitChunkSizeChange: (Long) -> Unit,
    onSetupOrChangePin: () -> Unit,
    onDisablePin: () -> Unit,
    onConfirmDeleteChange: (Boolean) -> Unit,
    onScanDuplicates: () -> Unit,
    onDetectMissingFiles: () -> Unit,
    onSyncChannel: () -> Unit,
    onResetApiCredentials: () -> Unit,
    onLogout: () -> Unit,
) {
    val s = LocalStrings.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Appearance & Language
        item {
            SectionTitle(s.appearanceSection)
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.DarkMode, contentDescription = null) },
                        headlineContent = { Text(s.darkMode) },
                        trailingContent = {
                            Switch(
                                checked = settings.darkTheme,
                                onCheckedChange = onDarkThemeChange,
                                modifier = Modifier.testTag("settings_dark_mode_switch")
                            )
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row {
                            Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(s.languageLabel, style = MaterialTheme.typography.titleSmall)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = settings.language == lang,
                                    onClick = { onLanguageChange(lang) },
                                    label = { Text(lang.displayName) },
                                    modifier = Modifier.testTag("settings_lang_${lang.code}")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Storage & Large File Splitter
        item {
            SectionTitle(s.storageAndSplitterSection)
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(s.defaultUploadTarget, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.defaultDestination == UploadDestination.MY_CLOUD_CHANNEL,
                            onClick = { onDestinationChange(UploadDestination.MY_CLOUD_CHANNEL) },
                            leadingIcon = { Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(s.channelMyCloudStorage) }
                        )
                        FilterChip(
                            selected = settings.defaultDestination == UploadDestination.SAVED_MESSAGES,
                            onClick = { onDestinationChange(UploadDestination.SAVED_MESSAGES) },
                            leadingIcon = { Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(s.quickSaveSavedMessages) }
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(s.splitThresholdLabel, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    val thresholds = listOf(
                        100_000_000L to "100 MB",
                        500_000_000L to "500 MB",
                        1_000_000_000L to "1 GB",
                        2_000_000_000L to "2 GB",
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        thresholds.forEach { (bytes, label) ->
                            FilterChip(
                                selected = settings.splitThresholdBytes == bytes,
                                onClick = { onSplitThresholdChange(bytes) },
                                label = { Text(label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(s.chunkSizeLabel, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    val chunkSizes = listOf(
                        50_000_000L to "50 MB",
                        250_000_000L to "250 MB",
                        500_000_000L to "500 MB",
                        1_000_000_000L to "1 GB",
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        chunkSizes.forEach { (bytes, label) ->
                            FilterChip(
                                selected = settings.splitChunkSizeBytes == bytes,
                                onClick = { onSplitChunkSizeChange(bytes) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }

        // Protected Mode
        item {
            SectionTitle(s.securitySection)
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        headlineContent = { Text(s.protectedModePin) },
                        trailingContent = {
                            if (settings.pinEnabled) {
                                Row {
                                    TextButton(onClick = onSetupOrChangePin) { Text(s.changePin) }
                                    TextButton(onClick = onDisablePin) { Text(s.disablePin) }
                                }
                            } else {
                                TextButton(
                                    onClick = onSetupOrChangePin,
                                    modifier = Modifier.testTag("settings_set_pin_button")
                                ) {
                                    Text(s.setPin)
                                }
                            }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Shield, contentDescription = null) },
                        headlineContent = { Text(s.confirmDeleteToggle) },
                        trailingContent = {
                            Switch(
                                checked = settings.confirmBeforeDelete,
                                onCheckedChange = onConfirmDeleteChange
                            )
                        }
                    )
                }
            }
        }

        // Vault Maintenance
        item {
            SectionTitle(s.toolsSection)
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        headlineContent = { Text(s.duplicateFinderTitle) },
                        modifier = Modifier.clickable(onClick = onScanDuplicates)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null) },
                        headlineContent = { Text(s.checkMissingFiles) },
                        modifier = Modifier.clickable(onClick = onDetectMissingFiles)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Sync, contentDescription = null) },
                        headlineContent = { Text(s.syncChannel) },
                        modifier = Modifier.clickable(onClick = onSyncChannel)
                    )
                }
            }
        }

        // Account & Session Security
        item {
            SectionTitle(s.accountSection)
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(s.encryptedSessionNote, style = MaterialTheme.typography.bodyMedium) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        headlineContent = { Text(s.changeCredentials) },
                        modifier = Modifier.clickable(onClick = onResetApiCredentials)
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Icon(Icons.Rounded.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        headlineContent = { Text(s.logout, color = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clickable(onClick = onLogout)
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}
