package com.hourlydual.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private var afterCamera: (() -> Unit)? = null
    private var askedNotifications = false

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = afterCamera
        afterCamera = null
        if (granted) next?.invoke() else Bus.ping()
    }

    private var afterLocation: (() -> Unit)? = null
    private var askedLocation = false

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = afterLocation
        afterLocation = null
        // Photos still work without a location.
        next?.invoke()
        Bus.ping()
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        continueEnable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, whatever the system theme is.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            HourlyTheme {
                val state = rememberHomeState()
                HomeScreen(
                    state = state,
                    onToggle = { if (state.enabled) disable() else beginEnable() },
                    onTakeNow = { withCamera { withLocation { startCapture() } } },
                    onAllowExact = { openExactAlarmSettings() },
                    onAllowBattery = { promptBattery() },
                    onAllowLocation = ::fixLocation,
                    onInterval = ::setInterval,
                    onOpen = ::openPhoto,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val store = SettingsStore(this)
        if (store.enabled) {
            if (CaptureScheduler.canExact(this)) CaptureScheduler.arm(this)
            // Also when already running: location may have been allowed since.
            if (cameraGranted()) CaptureService.start(this)
            CaptureService.settingsChanged()
        }
        Bus.ping()
    }

    private fun beginEnable() {
        withCamera { withLocation { continueEnable() } }
    }

    private fun continueEnable() {
        if (Build.VERSION.SDK_INT >= 33 && !notificationGranted() && !askedNotifications) {
            askedNotifications = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        if (!CaptureScheduler.canExact(this)) {
            openExactAlarmSettings()
            return
        }
        val store = SettingsStore(this)
        store.enabled = true
        if (!CaptureScheduler.arm(this)) {
            store.enabled = false
            openExactAlarmSettings()
            return
        }
        CaptureService.start(this)
        promptBattery()
    }

    private fun disable() {
        SettingsStore(this).enabled = false
        CaptureScheduler.cancel(this)
        Notifications.clearProblem(this)
        CaptureService.settingsChanged()
    }

    private fun startCapture() {
        CaptureService.start(this, captureNow = true)
    }

    private fun withCamera(block: () -> Unit) {
        if (cameraGranted()) {
            block()
        } else {
            afterCamera = block
            askCamera.launch(Manifest.permission.CAMERA)
        }
    }

    private fun withLocation(block: () -> Unit) {
        if (LocationFix.allowed(this) || askedLocation) {
            block()
        } else {
            askedLocation = true
            afterLocation = block
            askLocation.launch(LOCATION)
        }
    }

    private fun fixLocation() {
        when {
            LocationFix.allowed(this) ->
                runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            // After a refusal Android may no longer show the prompt, so go to the app's settings.
            askedLocation -> runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                )
            }
            else -> withLocation { }
        }
    }

    private fun setInterval(minutes: Int) {
        val store = SettingsStore(this)
        store.intervalMinutes = minutes
        if (store.enabled) {
            if (CaptureScheduler.canExact(this)) CaptureScheduler.arm(this)
            CaptureService.settingsChanged()
        }
    }

    private fun cameraGranted(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun notificationGranted(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }
        Bus.ping()
    }

    @SuppressLint("BatteryLife")
    private fun promptBattery() {
        val power = getSystemService(android.os.PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(packageName)) return
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }
    }

    private fun openPhoto(uri: Uri) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/jpeg")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(view) }
    }

    private companion object {
        val LOCATION = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }
}
