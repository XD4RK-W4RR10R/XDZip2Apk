package com.example.data.local

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Local notifications for cloud build completion.
 *
 * Polling-based only: a notification is posted when the app itself observes
 * a tracked run finishing (auto-poll or manual refresh). There is no
 * WorkManager/background polling, so nothing fires while the app process
 * is dead. Safe without the POST_NOTIFICATIONS permission: posting is
 * skipped silently instead of crashing.
 */
object BuildNotifier {

    private const val CHANNEL_ID = "build_results"

    fun notifyBuildFinished(context: Context, appName: String, success: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Build results",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Notifies when a cloud build succeeds or fails"
                    }
                )
            }
            val title = if (success) "Build succeeded" else "Build failed"
            val text = if (success) {
                "$appName finished building on GitHub Actions."
            } else {
                "$appName build failed on GitHub Actions. Open Builds for details."
            }
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }
            val notification = builder
                .setSmallIcon(
                    if (success) android.R.drawable.stat_sys_download_done
                    else android.R.drawable.stat_notify_error
                )
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build()
            manager.notify((appName.hashCode() and 0x3fffffff) + 1000, notification)
        }
    }
}
