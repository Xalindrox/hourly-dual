package com.hourlydual.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * After a reboot, a clock change, or an update, put the next shot back on the alarm clock.
 * A reboot or update also ends the camera service, and only the open app may start it again.
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!SettingsStore(context).enabled) return
        if (CaptureScheduler.canExact(context)) CaptureScheduler.arm(context)
        if (CaptureService.running) {
            CaptureService.settingsChanged()
        } else {
            Notifications.problem(context, Notifications.PAUSED)
        }
    }
}
