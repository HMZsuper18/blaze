package com.hamzah.blaze

import android.app.Application
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.data.SnaptubeImporter
import com.hamzah.blaze.download.DownloadScheduler
import com.hamzah.blaze.download.Notifications
import com.hamzah.blaze.download.SnaptubeScheduler
import com.hamzah.blaze.util.ThumbnailStore

class BlazeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Downloads.init(this)
        ThumbnailStore.init(this)
        Notifications.createChannels(this)
        SnaptubeImporter.setRunning(this, false)
        SnaptubeScheduler.cancel(this)
        if (Downloads.activeCount() > 0) {
            DownloadScheduler.enqueue(this)
        }
    }
}
