package com.hamzah.blaze

import android.app.Application
import com.hamzah.blaze.compress.CompressionScheduler
import com.hamzah.blaze.compress.MediaCompression
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.download.DownloadScheduler
import com.hamzah.blaze.download.Notifications
import com.hamzah.blaze.engine.YtDlpEngine
import com.hamzah.blaze.engine.YouTubeEngine
import com.hamzah.blaze.i18n.BlazeLanguage
import com.hamzah.blaze.transfer.TransferManager
import com.hamzah.blaze.util.ThumbnailStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BlazeApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        BlazeLanguage.init(this)
        Downloads.init(this)
        ThumbnailStore.init(this)
        Notifications.createChannels(this)
        TransferManager.warmUp(this)
        if (Downloads.activeCount() > 0) {
            DownloadScheduler.enqueue(this)
        }
        if (MediaCompression.hasPending(this)) {
            CompressionScheduler.enqueue(this)
        }
        if (com.hamzah.blaze.compress.DecompressionQueue.pendingPaths(this).isNotEmpty()) {
            com.hamzah.blaze.compress.DecompressionQueue.resume(this)
        }
        appScope.launch {
            runCatching { YouTubeEngine.warmUp() }
        }
        appScope.launch {
            delay(1_500)
            runCatching { YtDlpEngine.ensureReady(this@BlazeApp) }
        }
    }
}
