package com.hourlydual.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

object CaptureScheduler {
    private const val TAG = "HourlyDual"
    private const val OP_CODE = 41
    private const val SHOW_CODE = 42

    fun canExact(context: Context): Boolean {
        val alarms = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
    }

    /** Arm the next shot. Returns false when exact alarms are not allowed. */
    fun arm(context: Context): Boolean {
        val at = nextShot(SettingsStore(context).intervalMinutes).toEpochMilli()
        val alarms = context.getSystemService(AlarmManager::class.java)
        return try {
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, showIntent(context)), operation(context))
            SettingsStore(context).nextAt = at
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "exact alarm not allowed", e)
            false
        }
    }

    fun cancel(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        alarms.cancel(operation(context))
        SettingsStore(context).nextAt = 0L
    }

    private fun operation(context: Context): PendingIntent {
        val intent = Intent(context, CaptureAlarmReceiver::class.java).setAction("com.hourlydual.app.CAPTURE")
        return PendingIntent.getBroadcast(
            context,
            OP_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun showIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
        return PendingIntent.getActivity(
            context,
            SHOW_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
