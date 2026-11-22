package com.hamzah.blaze.download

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
import java.io.File

object Notifications {
    const val CHANNEL_DOWNLOADS = "downloads"
    const val CHANNEL_COMPLETE = "complete"
    const val PROGRESS_ID = 1001
    const val IMPORT_ID = 1300
    const val ACTION_CANCEL = "com.hamzah.blaze.CANCEL_DOWNLOAD"
    const val EXTRA_ID = "record_id"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val downloadChannel = NotificationChannel(
            CHANNEL_DOWNLOADS,
            context.getString(R.string.channel_downloads),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_downloads_description)
            setShowBadge(false)
        }
        val completeChannel = NotificationChannel(
            CHANNEL_COMPLETE,
            context.getString(R.string.channel_complete),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_complete_description)
        }
        manager.createNotificationChannel(downloadChannel)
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
            .addAction(0, "Cancel", cancelAction(context, recordId))
            .build()
    }

    fun queued(context: Context, recordId: Long, title: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle(title)
            .setContentText("Queued…")
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .setContentIntent(openApp(context))
            .addAction(0, "Cancel", cancelAction(context, recordId))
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
            .addAction(0, "Cancel", cancelAction(context, record.id))
        notifySafely(context, PROGRESS_ID, builder.build())
    }

    fun importForeground(
        context: Context,
        text: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("Importing from Snaptube")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(max.coerceAtLeast(1), progress.coerceIn(0, max.coerceAtLeast(1)), indeterminate)
            .setContentIntent(openApp(context))
            .build()
        return ForegroundInfo(
            IMPORT_ID,
            notification,
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    fun updateImport(
        context: Context,
        text: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean
    ) {
        val notification = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("Importing from Snaptube")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setProgress(max.coerceAtLeast(1), progress.coerceIn(0, max.coerceAtLeast(1)), indeterminate)
            .setContentIntent(openApp(context))
            .build()
        notifySafely(context, IMPORT_ID, notification)
    }

    fun importComplete(context: Context, videos: Int, audio: Int, captions: Int, failed: Int) {
        val text = buildString {
            append("Copied $videos videos")
            if (audio > 0) append(", $audio audio files")
            if (captions > 0) append(", $captions caption files")
            if (failed > 0) append(". $failed items were skipped")
            append(".")
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("Snaptube import finished")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        notifySafely(context, IMPORT_ID + 1, notification)
    }

    fun importFailed(context: Context, message: String) {
        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("Snaptube import failed")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        notifySafely(context, IMPORT_ID + 1, notification)
    }

    fun completed(context: Context, record: DownloadRecord, warning: String?) {
        val text = if (warning.isNullOrBlank()) "Download complete." else warning
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("${record.title} • done")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, completionId(record.id), builder.build())
    }

    fun failed(context: Context, record: DownloadRecord, error: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("${record.title} • failed")
            .setContentText(error)
            .setStyle(NotificationCompat.BigTextStyle().bigText(error))
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
        notifySafely(context, completionId(record.id), builder.build())
    }

    fun canceled(context: Context, record: DownloadRecord) {
        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_blaze)
            .setContentTitle("${record.title} • canceled")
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
