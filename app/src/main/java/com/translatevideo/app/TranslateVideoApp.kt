package com.translatevideo.app

import android.app.Application
import com.translatevideo.app.data.di.AppContainer

class TranslateVideoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
