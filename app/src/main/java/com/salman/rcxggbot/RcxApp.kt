package com.salman.rcxggbot

import android.app.Application

class RcxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Create the notification channel early so the foreground service can
        // post instantly when started.
        EngineService.createChannel(this)
    }
}
