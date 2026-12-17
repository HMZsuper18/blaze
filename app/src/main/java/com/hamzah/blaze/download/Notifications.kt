package com.hamzah.blaze.download

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.core.app.NotificationManagerCompat
import com.hamzah.blaze.MainActivity
import com.hamzah.blaze.R
import com.hamzah.blaze.data.DownloadRecord
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tf
import java.io.File

object Notifications {
    const val CHANNEL_DOWNLOADS = "downloads"
    const val CHANNEL_COMPRESSION = "compression"
    const val CHANNEL_COMPLETE = "complete"
    const val PROGRESS_ID = 1001
    const val COMPRESSION_PROGRESS_ID = 1002
    const val COMPRESSION_COMPLETE_ID = 1003
    const val ACTION_CANCEL = "com.hamzah.blaze.CANCEL_DOWNLOAD"
    const val ACTION_CANCEL_COMPRESSION = "com.hamzah.blaze.CANCEL_COMPRESSION"
    const val EXTRA_ID = "record_id"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val downloadChannel = NotificationChannel(
            CHANNEL_DOWNLOADS,
            t(context, "Downloads"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = t(context, "Background download progress")
            setShowBadge(false)
        }
        val completeChannel = NotificationChannel(
            CHANNEL_COMPLETE,
            t(context, "Finished downloads"),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = t(context, "Download results and warnings")
        }
        val compressionChannel = NotificationChannel(
            CHANNEL_COMPRESSION,
            t(context, "Video compression"),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = t(context, "Background HEVC compression progress")
            setShowBadge(false)
        }
        manager.createNotificationChannel(downloadChannel)
        manager.createNotificationChannel(compressionChannel)
        manager.createNotificationChannel(completeChannel)
    }

    fun foreground(
        context: Context,
        record: DownloadRecord,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val notification = progressNotification(context, record.id, record.title, text, progress, indeterminate)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                PROGRESS_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    fun progressNotification(
        context: Context,
        recordId: Long,
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setContentIntent(openApp(context))
            .addAction(0, t(context, "Cancel"), cancelAction(context, recordId))
            .build()
    }

    fun downloadPlaceholderForeground(context: Context): ForegroundInfo {
        val notification = progressNotification(
            context = context,
            recordId = 0L,
            title = context.getString(R.string.app_name),
            text = t(context, "Preparing download…"),
            progress = 0,
            indeterminate = true
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                PROGRESS_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(PROGRESS_ID, notification)
        }
    }

    fun compressionForeground(
        context: Context,
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val notification = compressionNotification(context, title, text, progress, indeterminate)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                COMPRESSION_PROGRESS_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(COMPRESSION_PROGRESS_ID, notification)
        }
    }

    fun updateCompressionProgress(
        context: Context,
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ) {
        notifySafely(
            context,
            COMPRESSION_PROGRESS_ID,
            compressionNotification(context, title, text, progress, indeterminate)
        )
    }

    private fun compressionNotification(
        context: Context,
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        return NotificationCompat.Builder(context, CHANNEL_COMPRESSION)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setContentIntent(openApp(context))
            .addAction(0, t(context, "Cancel"), compressionCancelAction(context))
            .build()
    }

    fun compressionCancelAction(context: Context): PendingIntent {
        val intent = Intent(context, CancelDownloadReceiver::class.java).apply {
            action = ACTION_CANCEL_COMPRESSION
        }
        return PendingIntent.getBroadcast(
            context,
            12_345,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun compressionFinished(context: Context, summary: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(t(context, "Video compression finished"))
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, COMPRESSION_COMPLETE_ID, builder.build())
    }

    fun compatibilityFinished(context: Context, summary: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(t(context, "Videos ready for other apps"))
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, COMPRESSION_COMPLETE_ID, builder.build())
    }

    fun cancelCompressionProgress(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(COMPRESSION_PROGRESS_ID)
        }
    }

    fun queued(context: Context, recordId: Long, title: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(title)
            .setContentText(t(context, "Queued…"))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .setContentIntent(openApp(context))
            .addAction(0, t(context, "Cancel"), cancelAction(context, recordId))
        notifySafely(context, PROGRESS_ID, builder.build())
    }

    fun updateProgress(
        context: Context,
        record: DownloadRecord,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ) {
        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(record.title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setContentIntent(openApp(context))
            .addAction(0, t(context, "Cancel"), cancelAction(context, record.id))
        notifySafely(context, PROGRESS_ID, builder.build())
    }

    fun completed(context: Context, record: DownloadRecord, warning: String?) {
        val text = if (warning.isNullOrBlank()) t(context, "Download complete.") else t(context, warning)
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(tf(context, "%s • done", record.title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, completionId(record.id), builder.build())
    }

    fun failed(context: Context, record: DownloadRecord, error: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(tf(context, "%s • failed", record.title))
            .setContentText(t(context, error))
            .setStyle(NotificationCompat.BigTextStyle().bigText(error))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, completionId(record.id), builder.build())
    }

    fun canceled(context: Context, record: DownloadRecord) {
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(tf(context, "%s • canceled", record.title))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, completionId(record.id), builder.build())
    }

    fun completionId(id: Long): Int = 20_000 + (id % 100_000).toInt()

    fun cancelAction(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, CancelDownloadReceiver::class.java).apply {
            action = ACTION_CANCEL
            putExtra(EXTRA_ID, id)
        }
        return PendingIntent.getBroadcast(
            context,
            id.toInt() + 7_000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            11,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(context: Context, id: Int, notification: Notification) {
        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }

    fun fileFor(record: DownloadRecord): File? {
        val folder = record.folderPath?.let(::File) ?: return null
        val name = when (record.mediaType) {
            com.hamzah.blaze.data.MediaType.VIDEO -> "video.mp4"
            com.hamzah.blaze.data.MediaType.AUDIO -> "audio.m4a"
            com.hamzah.blaze.data.MediaType.IMAGE -> null
        }
        if (name != null) return File(folder, name).takeIf { it.exists() }
        val images = setOf("jpg", "jpeg", "png", "webp")
        return folder.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in images }
            ?.maxByOrNull { it.length() }
    }
}
