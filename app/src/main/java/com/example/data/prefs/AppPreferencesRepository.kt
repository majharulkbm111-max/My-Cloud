package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.UploadDestination
import com.example.localization.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "mycloud_settings")

data class UserSettings(
    val darkTheme: Boolean = true,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val defaultDestination: UploadDestination = UploadDestination.MY_CLOUD_CHANNEL,
    val splitThresholdBytes: Long = 2_000_000_000L, // 2 GB default
    val splitChunkSizeBytes: Long = 500_000_000L,   // 500 MB per part default
    val confirmBeforeDelete: Boolean = true,
    val pinEnabled: Boolean = false,
    val myCloudChannelId: Long = 0L,
)

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val LANGUAGE = stringPreferencesKey("language")
        val DEFAULT_DEST = stringPreferencesKey("default_destination")
        val SPLIT_THRESHOLD = longPreferencesKey("split_threshold_bytes")
        val SPLIT_CHUNK_SIZE = longPreferencesKey("split_chunk_size_bytes")
        val CONFIRM_DELETE = booleanPreferencesKey("confirm_before_delete")
        val PIN_ENABLED = booleanPreferencesKey("pin_enabled")
        val MY_CLOUD_CHANNEL_ID = longPreferencesKey("my_cloud_channel_id")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            language = prefs[Keys.LANGUAGE]?.let { code ->
                AppLanguage.entries.firstOrNull { it.code == code }
            } ?: AppLanguage.ENGLISH,
            defaultDestination = prefs[Keys.DEFAULT_DEST]?.let { name ->
                runCatching { UploadDestination.valueOf(name) }.getOrNull()
            } ?: UploadDestination.MY_CLOUD_CHANNEL,
            splitThresholdBytes = prefs[Keys.SPLIT_THRESHOLD] ?: 2_000_000_000L,
            splitChunkSizeBytes = prefs[Keys.SPLIT_CHUNK_SIZE] ?: 500_000_000L,
            confirmBeforeDelete = prefs[Keys.CONFIRM_DELETE] ?: true,
            pinEnabled = prefs[Keys.PIN_ENABLED] ?: false,
            myCloudChannelId = prefs[Keys.MY_CLOUD_CHANNEL_ID] ?: 0L,
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setDefaultDestination(destination: UploadDestination) {
        context.dataStore.edit { it[Keys.DEFAULT_DEST] = destination.name }
    }

    suspend fun setSplitThresholdBytes(bytes: Long) {
        context.dataStore.edit { it[Keys.SPLIT_THRESHOLD] = bytes }
    }

    suspend fun setSplitChunkSizeBytes(bytes: Long) {
        context.dataStore.edit { it[Keys.SPLIT_CHUNK_SIZE] = bytes }
    }

    suspend fun setConfirmBeforeDelete(confirm: Boolean) {
        context.dataStore.edit { it[Keys.CONFIRM_DELETE] = confirm }
    }

    suspend fun setPinEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PIN_ENABLED] = enabled }
    }

    suspend fun setMyCloudChannelId(chatId: Long) {
        context.dataStore.edit { it[Keys.MY_CLOUD_CHANNEL_ID] = chatId }
    }
}
