package com.pixel.companion

import android.app.Application
import com.pixel.companion.core.AppContainer

class PixelApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
