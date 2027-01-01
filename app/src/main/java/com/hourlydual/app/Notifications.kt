package com.hourlydual.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import java.util.Date

object Notifications {
    private const val CAPTURE = "capture"
    private const val SCHEDULE = "schedule"
    private const val PROBLEM = "problem"
    const val PAUSED = "Photos are paused. Tap to open the app and resume."
    const val ONGOING_ID = 7
    private const val PROBLEM_ID = 9

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CAPTURE, "Taking photos", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown for a few seconds while photos are taken"
                setSound(null, null)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(SCHEDULE, "Schedule", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows when the next photos will be taken"
                setSound(null, null)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(PROBLEM, "Problems", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Shown when a scheduled photo could not be taken"
            },
        )
    }

    /** The one notification the camera service keeps up while scheduled photos are on. */
    fun ongoing(context: Context, capturing: Boolean): Notification {
        ensureChannels(context)
        val nextAt = SettingsStore(context).nextAt
        val builder = NotificationCompat.Builder(context, if (capturing) CAPTURE else SCHEDULE)
            .setSmallIcon(R.drawable.ic_stat)
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context))
        if (capturing) {
            builder.setContentTitle("Taking photos").setContentText("Back camera, then front camera")
        } else {
            builder.setContentTitle("Hourly Dual is on")
            if (nextAt > 0L) {
                builder.setContentText("Next photos at ${DateFormat.getTimeFormat(context).format(Date(nextAt))}")
            }
        }
        return builder.build()
    }

    fun updateOngoing(context: Context, capturing: Boolean) {
        context.getSystemService(NotificationManager::class.java).notify(ONGOING_ID, ongoing(context, capturing))
    }

    fun clearProblem(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(PROBLEM_ID)
    }

    fun problem(context: Context, text: String) {
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, PROBLEM)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Hourly Dual needs attention")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(PROBLEM_ID, notification)
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            3,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
