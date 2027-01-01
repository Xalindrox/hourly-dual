package com.hourlydual.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

class CaptureAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = SettingsStore(context)
        if (!store.enabled) return
        // Re-arm before the work, so a crash during capture does not drop the following shot.
        if (CaptureScheduler.canExact(context)) CaptureScheduler.arm(context)
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val problem = when {
            !granted -> "Camera permission is off, so these photos were skipped."
            !CaptureService.captureIfRunning() -> Notifications.PAUSED
            else -> return
        }
        store.noteRun(problem, null, null)
        Notifications.problem(context, problem)
    }
}
