package com.hourlydual.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Android 11+ only gives a service the camera if it was started while the app was visible, and
 * Android 14+ refuses to start one from the background at all. So the service is started from the
 * open app and stays up between hours. The alarm asks the running instance for a pair of photos
 * and must never start the service itself. The camera is open only during a capture.
 */
class CaptureService : LifecycleService() {
    private var busy = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        try {
            goForeground()
        } catch (e: RuntimeException) {
            Log.e(TAG, "camera service not allowed", e)
            Notifications.problem(this, Notifications.PAUSED)
            stopSelf()
            return Service.START_NOT_STICKY
        }
        instance = this
        Notifications.clearProblem(this)
        if (intent?.action == ACTION_CAPTURE) capture()
        // Not sticky: a restart by the system would come back without camera access.
        return Service.START_NOT_STICKY
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        Bus.capturing.value = false
        super.onDestroy()
    }

    /** Declaring the location type without its permission is an error, so add it only when allowed. */
    private fun goForeground() {
        val notification = Notifications.ongoing(this, busy)
        val location = if (LocationFix.allowed(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            startForeground(Notifications.ONGOING_ID, notification, location)
            return
        }
        val camera = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        try {
            startForeground(Notifications.ONGOING_ID, notification, camera or location)
        } catch (e: SecurityException) {
            if (location == 0) throw e
            startForeground(Notifications.ONGOING_ID, notification, camera)
        }
    }

    private fun capture() {
        if (busy) return
        busy = true
        Bus.capturing.value = true
        refresh()
        val wakeLock = getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "HourlyDual:capture",
        ).apply {
            setReferenceCounted(false)
            acquire(150_000L)
        }
        lifecycleScope.launch {
            val store = SettingsStore(applicationContext)
            try {
                val result = DualCapture(applicationContext, this@CaptureService).capturePair()
                store.noteRun(result.summary, result.back.uri?.toString(), result.front.uri?.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "capture failed", t)
                store.noteRun(t.message ?: "Capture failed", null, null)
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                busy = false
                Bus.capturing.value = false
                refresh()
            }
        }
    }

    /** Show the current schedule, or stop if scheduled photos are off and nothing is running. */
    private fun refresh() {
        if (!busy && !SettingsStore(this).enabled) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            Notifications.updateOngoing(this, busy)
        }
    }

    companion object {
        private const val TAG = "HourlyDual"
        private const val ACTION_CAPTURE = "com.hourlydual.app.CAPTURE_NOW"

        // Same process, main thread only.
        private var instance: CaptureService? = null

        val running: Boolean get() = instance != null

        /** Call only while the app is on screen. */
        fun start(context: Context, captureNow: Boolean = false) {
            val intent = Intent(context, CaptureService::class.java)
            if (captureNow) intent.action = ACTION_CAPTURE
            ContextCompat.startForegroundService(context, intent)
        }

        /** Safe from the background. Returns false when the service is not up. */
        fun captureIfRunning(): Boolean {
            val service = instance ?: return false
            service.capture()
            return true
        }

        fun settingsChanged() {
            instance?.refresh()
        }
    }
}
