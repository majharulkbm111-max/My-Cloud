package com.example

import android.app.Application
import com.example.data.local.CloudIndexRepository
import com.example.data.local.MyCloudDatabase
import com.example.data.prefs.AppPreferencesRepository
import com.example.data.security.SecureVaultStore
import com.example.data.telegram.TelegramClientManager
import com.example.domain.CloudTransferEngine

class MyCloudApplication : Application() {

    lateinit var secureVault: SecureVaultStore
        private set
    lateinit var preferences: AppPreferencesRepository
        private set
    lateinit var database: MyCloudDatabase
        private set
    lateinit var indexRepo: CloudIndexRepository
        private set
    lateinit var telegramClient: TelegramClientManager
        private set
    lateinit var transferEngine: CloudTransferEngine
        private set

    override fun onCreate() {
        super.onCreate()
        secureVault = SecureVaultStore(this)
        preferences = AppPreferencesRepository(this)
        database = MyCloudDatabase.getInstance(this)
        indexRepo = CloudIndexRepository(database.cloudFileDao(), database.transferTaskDao())
        telegramClient = TelegramClientManager(this, secureVault, preferences, indexRepo)
        transferEngine = CloudTransferEngine(this, telegramClient, indexRepo, preferences)

        telegramClient.bootstrap()
        transferEngine.recoverInterruptedTransfers()
    }
}
