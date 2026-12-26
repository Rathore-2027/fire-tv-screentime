package com.screentime.firetv

import android.app.Application
import com.screentime.firetv.data.AppDetector
import com.screentime.firetv.data.PrefsStore

class ScreenTimeApp : Application() {
    lateinit var store: PrefsStore
        private set
    lateinit var detector: AppDetector
        private set

    override fun onCreate() {
        super.onCreate()
        store = PrefsStore(this)
        detector = AppDetector(this)
    }
}
