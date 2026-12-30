package app.trosic.downloads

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
import androidx.core.content.ContextCompat
import app.trosic.MainActivity
import app.trosic.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Keeps the process (and [DownloadHub]'s worker) alive while downloads run, with the
 * progress notification the platform requires of a foreground service. The service owns no
 * queue state of its own: it renders [DownloadHub.active] and stops itself when the list
 * drains. Declared with the `dataSync` foreground type - these are file transfers, and the
 * system reserves `mediaPlayback` for services actually playing media.
 */
internal class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadHub.init(this)
        createChannel()
        foreground(buildNotification(DownloadHub.active.value))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            intent.getStringExtra(EXTRA_TRACK_ID)?.let { DownloadHub.cancel(it) }
        }
        if (collectJob == null) {
            collectJob = scope.launch {
                DownloadHub.active.collect { list ->
                    if (list.isEmpty()) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        foreground(buildNotification(list))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun foreground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Progress for tracks downloading to Music/Trosic" },
        )
    }

    private fun buildNotification(list: List<ActiveDownload>): Notification {
        val current = list.firstOrNull { it.state == DownloadState.DOWNLOADING }
            ?: list.firstOrNull { it.state == DownloadState.QUEUED }
        val progress = current?.progress
        val titleText = when {
            current == null -> "Downloads"
            list.size > 1 -> "Downloading · ${list.size} tracks"
            else -> "Downloading"
        }
        val body = when {
            current == null -> "Preparing downloads"
            progress != null -> {
                val name = current.title?.takeIf { it.isNotBlank() } ?: "Track"
                val extra = if (list.size > 1) " · +${list.size - 1} more" else ""
                "$name — ${(progress * 100).toInt()}%$extra"
            }
            current.state == DownloadState.QUEUED -> "Waiting to download · ${list.size} queued"
            else -> {
                val name = current.title?.takeIf { it.isNotBlank() } ?: "Track"
                "$name — ${megabytes(current.downloadedBytes)} downloaded"
            }
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_playback)
            .setContentTitle(titleText)
            .setContentText(body.take(MAX_BODY_LENGTH))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
        if (progress != null) {
            builder.setProgress(100, (progress * 100).toInt(), false)
        } else if (current != null) {
            builder.setProgress(0, 0, true)
        }
        if (current != null) {
            builder.addAction(0, "Cancel", cancelIntent(current.trackId))
        }
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            OPEN_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelIntent(trackId: String): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL
            putExtra(EXTRA_TRACK_ID, trackId)
        }
        return PendingIntent.getService(
            this,
            trackId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun megabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)

    internal companion object {
        private const val NOTIFICATION_ID = 4211
        private const val CHANNEL_ID = "downloads"
        private const val ACTION_CANCEL = "app.trosic.downloads.CANCEL"
        private const val EXTRA_TRACK_ID = "trackId"
        private const val OPEN_REQUEST_CODE = 4212
        private const val MAX_BODY_LENGTH = 180

        /** Starts the foreground service that keeps [DownloadHub] running. */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, DownloadService::class.java),
                )
            }
        }
    }
}
