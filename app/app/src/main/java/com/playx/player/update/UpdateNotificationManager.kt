package com.playx.player.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.playx.player.MainActivity
import com.playx.player.R

/**
 * Posts a local notification when an OTA update is detected.
 */
object UpdateNotificationManager {
    private const val CHANNEL_ID = "gx_app_updates"
    private const val CHANNEL_NAME = "GX Player Updates"
    private const val NOTIF_ID = 4105
    const val ACTION_SHOW_UPDATE = "com.playx.player.ACTION_SHOW_OTA_UPDATE"

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when a new GX Player update is available"
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun showUpdateAvailable(
        context: Context,
        versionName: String,
        releaseNotes: String = ""
    ) {
        val appContext = context.applicationContext
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel(appContext)

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            action = ACTION_SHOW_UPDATE
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = releaseNotes.trim().ifBlank { "Tap to install the latest version of GX Player." }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_playx_launcher_mono)
            .setContentTitle("GX Player $versionName Available")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        NotificationManagerCompat.from(appContext).notify(NOTIF_ID, notification)
    }

    fun dismiss(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIF_ID)
    }
}
