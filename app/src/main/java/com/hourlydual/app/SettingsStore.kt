package com.hourlydual.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/** In-process signal so the open screen refreshes when a capture finishes. */
object Bus {
    val ticks = MutableStateFlow(0)
    val capturing = MutableStateFlow(false)

    fun ping() {
        ticks.value = ticks.value + 1
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("hourly", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLED, value).apply()
            Bus.ping()
        }

    var nextAt: Long
        get() = prefs.getLong(KEY_NEXT, 0L)
        set(value) {
            prefs.edit().putLong(KEY_NEXT, value).apply()
            Bus.ping()
        }

    var intervalMinutes: Int
        get() = prefs.getInt(KEY_INTERVAL, DEFAULT_INTERVAL).takeIf { it in INTERVAL_CHOICES } ?: DEFAULT_INTERVAL
        set(value) {
            prefs.edit().putInt(KEY_INTERVAL, value).apply()
            Bus.ping()
        }

    val lastRunAt: Long get() = prefs.getLong(KEY_LAST, 0L)
    val summary: String get() = prefs.getString(KEY_SUMMARY, "").orEmpty()
    val backUri: String? get() = prefs.getString(KEY_BACK, null)
    val frontUri: String? get() = prefs.getString(KEY_FRONT, null)

    fun noteRun(summary: String, back: String?, front: String?) {
        val edit = prefs.edit()
            .putLong(KEY_LAST, System.currentTimeMillis())
            .putString(KEY_SUMMARY, summary)
        if (back != null) edit.putString(KEY_BACK, back)
        if (front != null) edit.putString(KEY_FRONT, front)
        edit.apply()
        Bus.ping()
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_NEXT = "nextAt"
        const val KEY_INTERVAL = "intervalMinutes"
        const val KEY_LAST = "lastRunAt"
        const val KEY_SUMMARY = "summary"
        const val KEY_BACK = "back"
        const val KEY_FRONT = "front"
    }
}
