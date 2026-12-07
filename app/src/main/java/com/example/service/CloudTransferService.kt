package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MyCloudApplication
import com.example.R
import com.example.data.local.TransferDirection
import com.example.data.local.TransferLiveMetrics
import com.example.data.local.TransferStatus
import com.example.data.local.TransferTaskEntity
import com.example.domain.ZipAndFileTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

class CloudTransferService : Service() {

    companion object {
        const val CHANNEL_ID = "mycloud_transfers"
        const val NOTIFICATION_ID = 4102

        const val ACTION_START_SYNC = "com.example.action.START_SYNC"
        const val ACTION_PAUSE_TASK = "com.example.action.PAUSE_TASK"
        const val ACTION_CANCEL_TASK = "com.example.action.CANCEL_TASK"
        const val EXTRA_TASK_ID = "extra_task_id"

        fun startForegroundSync(context: Context) {
            val intent = Intent(context, CloudTransferService::class.java).apply {
                action = ACTION_START_SYNC
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var isForegroundStarted = false

    private val app: MyCloudApplication
        get() = application as MyCloudApplication

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_TASK -> {
                intent.getStringExtra(EXTRA_TASK_ID)?.let { taskId ->
                    app.transferEngine.pauseTransfer(taskId)
                }
            }
            ACTION_CANCEL_TASK -> {
                intent.getStringExtra(EXTRA_TASK_ID)?.let { taskId ->
                    app.transferEngine.cancelTransfer(taskId)
                }
            }
            else -> {
                ensureForegroundStarted(null, TransferLiveMetrics())
            }
        }
        startObservingTransfers()
        return START_STICKY
    }

    private fun startObservingTransfers() {
        if (observerJob != null) return
        observerJob = serviceScope.launch {
            combine(
                app.indexRepo.allTransfers,
                app.transferEngine.liveMetrics
            ) { tasks, metrics ->
                tasks to metrics
            }.collect { (tasks, metrics) ->
                val activeTasks = tasks.filter {
                    it.transferStatus in setOf(
                        TransferStatus.RUNNING,
                        TransferStatus.QUEUED,
                        TransferStatus.FLOOD_WAIT
                    )
                }
                if (activeTasks.isEmpty()) {
                    stopForegroundAndSelf()
                } else {
                    val primary = activeTasks.firstOrNull {
                        it.transferStatus == TransferStatus.RUNNING && it.transferDirection == TransferDirection.UPLOAD
                    } ?: activeTasks.firstOrNull {
                        it.transferStatus == TransferStatus.RUNNING
                    } ?: activeTasks.first()

                    val taskMetrics = metrics[primary.id] ?: TransferLiveMetrics()
                    val notification = buildNotification(primary, activeTasks.size, taskMetrics)
                    ensureForegroundStarted(notification)
                }
            }
        }
    }

    private fun ensureForegroundStarted(
        prebuiltNotification: Notification?,
        fallbackMetrics: TransferLiveMetrics = TransferLiveMetrics(),
    ) {
        val notification = prebuiltNotification ?: buildIdleSyncNotification()
        if (!isForegroundStarted) {
            isForegroundStarted = true
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } else {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildIdleSyncNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("My Cloud")
            .setContentText("Syncing transfers...")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun buildNotification(
        task: TransferTaskEntity,
        activeCount: Int,
        metrics: TransferLiveMetrics,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, CloudTransferService::class.java).apply {
                action = ACTION_PAUSE_TASK
                putExtra(EXTRA_TASK_ID, task.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, CloudTransferService::class.java).apply {
                action = ACTION_CANCEL_TASK
                putExtra(EXTRA_TASK_ID, task.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val displayName = ZipAndFileTools.truncateMiddleKeepingExtension(task.fileName, 28)
        val title = if (activeCount > 1) "$displayName (+${activeCount - 1})" else displayName
        val speedMb = String.format(Locale.US, "%.2f MB/s", metrics.speedBytesPerSec / (1024.0 * 1024.0))
        val percent = task.progressPercent
        val verb = if (task.transferDirection == TransferDirection.UPLOAD) "Uploading" else "Downloading"
        val contentText = when (task.transferStatus) {
            TransferStatus.FLOOD_WAIT -> task.statusDetail.ifBlank { "FloodWait: retrying..." }
            TransferStatus.QUEUED -> "Queued • $percent%"
            else -> "$verb $percent% • $speedMb"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, task.transferStatus == TransferStatus.QUEUED)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Pause", pauseIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    private fun stopForegroundAndSelf() {
        isForegroundStarted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Cloud Transfers",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing uploads and downloads for My Cloud"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ dataSync time limit safety: pause active transfers gracefully
        serviceScope.launch {
            app.transferEngine.pauseAllActive()
            stopForegroundAndSelf()
        }
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
