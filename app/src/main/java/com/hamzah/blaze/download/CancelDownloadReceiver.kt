package com.hamzah.blaze.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.hamzah.blaze.compress.MediaCompression
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.engine.YtDlpEngine

class CancelDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Notifications.ACTION_CANCEL_COMPRESSION) {
            MediaCompression.cancel(context)
            runCatching {
                NotificationManagerCompat.from(context)
                    .cancel(Notifications.COMPRESSION_PROGRESS_ID)
            }
            return
        }
        if (intent.action != Notifications.ACTION_CANCEL) return
        val id = intent.getLongExtra(Notifications.EXTRA_ID, -1L)
        if (id <= 0L) return
        Downloads.init(context)
        Downloads.cancel(id)
        YtDlpEngine.cancel(id)
        runCatching {
            NotificationManagerCompat.from(context).cancel(Notifications.PROGRESS_ID)
        }
    }
}
