package app.trosic.updates

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.trosic.BuildConfig
import app.trosic.MainActivity
import app.trosic.R
import app.trosic.core.deezer.UrlConnectionHttp

/** The once-a-day, non-blocking update notice the previous Dart app showed at startup. */
class AppUpdateNotifier(private val context: Context) {
    fun checkIfDue(nowMillis: Long = System.currentTimeMillis()) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val lastCheck = preferences.getLong(LAST_CHECK_KEY, 0L)
        if (!updateCheckIsDue(nowMillis, lastCheck)) return

        // Record before the request, as the Dart app did: a network outage should not cause a
        // GitHub API request on every app launch.
        preferences.edit().putLong(LAST_CHECK_KEY, nowMillis).apply()

        val release = runCatching { GitHubUpdateChecker(UrlConnectionHttp()).latest() }
            .getOrNull() ?: return
        val currentVersion = if (BuildConfig.DEBUG) {
            BuildConfig.VERSION_NAME.removeSuffix("-debug")
        } else {
            BuildConfig.VERSION_NAME
        }
        if (!hasNewerRelease(release, currentVersion)) return
        if (release.apkFor(Build.SUPPORTED_ABIS.toList()) == null) return
        showNotification(release)
    }

    private fun showNotification(release: AppRelease) {
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "App updates",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "New Trosic versions" },
            )
        }

        val openApp = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_update)
            .setContentTitle("Trosic ${release.tag} is available")
            .setContentText("Open Settings → App updates to review and install.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Open Settings → App updates to read the release notes and install the update."),
            )
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        try {
            notifications.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // The user can revoke notification permission after the check.
        }
    }

    private companion object {
        const val PREFERENCES = "app_updates"
        const val LAST_CHECK_KEY = "last_check_epoch_ms"
        const val CHANNEL_ID = "trosic_updates"
        const val NOTIFICATION_ID = 4_206
    }
}
