package com.hourlydual.app

import android.app.Application

class HourlyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
    }
}
