package com.aiearbudmemory.app

import android.app.Application

class AiEarbudMemoryApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.crashReporter.install()
    }
}

