package io.github.becomeillusory.fanqiemusic

import android.app.Application
import io.github.becomeillusory.fanqiemusic.download.DownloadManager

class FanqieApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DownloadManager.init(this)
    }
}
