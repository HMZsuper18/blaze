package com.hamzah.blaze.download

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hamzah.blaze.data.DownloadRecord
import com.hamzah.blaze.data.DownloadStatus
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.engine.YtDlpEngine
import com.hamzah.blaze.util.FileNaming
import com.hamzah.blaze.util.Storage
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.launch
import java.io.File

private const val TAG = "BlazeWorker"

class DownloadQueueWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        Notifications.createChannels(applicationContext)
        Downloads.init(applicationContext)

        val recovered = Downloads.resetInterrupted()
        if (recovered > 0) {
            Log.i(TAG, "Recovered $recovered interrupted download(s)")
        }

        while (!isStopped) {
            val queued = Downloads.nextQueued() ?: break
            process(queued)
        }
        if (!isStopped) {
            YtDlpEngine.autoUpdateIfDue(applicationContext)
        }
        return Result.success()
    }

    private suspend fun process(record: DownloadRecord) {
        Log.d(TAG, "Processing #${record.id}: ${record.title}")
        if (!Storage.hasAccess(applicationContext)) {
            val error = "Storage access is required. Grant All files access in Blaze settings."
            Downloads.fail(record.id, error)
            Notifications.failed(applicationContext, record, error)
            return
        }

        val folder = try {
            val safeTitle = FileNaming.sanitizeTitle(record.title)
            val target = record.folderPath?.let(::File)
                ?: FileNaming.uniqueFolder(Storage.ensureRoot(), record.platform, safeTitle)
            if (!target.exists() && !target.mkdirs()) {
                throw IllegalStateException("Could not create the Blaze folder")
            }
            target
        } catch (error: Throwable) {
            val message = YtDlpEngine.friendlyError(error)
            Downloads.fail(record.id, message)
            Notifications.failed(applicationContext, record, message)
            return
        }

        Downloads.setFolder(record.id, folder.absolutePath)
        val current = record.copy(folderPath = folder.absolutePath)
        val preparing = if (current.mediaType == MediaType.IMAGE) {
            "Preparing photos…"
        } else {
            "Preparing video…"
        }
        Downloads.setStatus(record.id, DownloadStatus.PROBING)

        setForeground(
            Notifications.foreground(
                applicationContext,
                current,
                "Preparing downloader…",
                0,
                true
            )
        )

        try {
            if (isStopped || Downloads.get(record.id)?.status == DownloadStatus.CANCELED) {
                Downloads.setStatus(record.id, DownloadStatus.CANCELED)
                Notifications.canceled(applicationContext, current)
                return
            }

            Downloads.setStatus(record.id, DownloadStatus.DOWNLOADING)
            setForeground(
                Notifications.foreground(
                    applicationContext,
                    current,
                    preparing,
                    0,
                    true
                )
            )

            val stopWatcher = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                while (!isStopped) kotlinx.coroutines.delay(400)
                YtDlpEngine.cancel(record.id)
            }

            var lastProgress = -1
            var lastUpdate = 0L
            val result = try {
                YtDlpEngine.download(applicationContext, current) { progress ->
                val now = SystemClock.elapsedRealtime()
                if (progress != lastProgress && (now - lastUpdate > 400 || progress >= 100)) {
                    lastProgress = progress
                    lastUpdate = now
                    Downloads.setProgress(record.id, progress)
                    Notifications.updateProgress(
                        applicationContext,
                        current,
                        if (progress <= 0) {
                            preparing
                        } else if (current.mediaType == MediaType.IMAGE) {
                            "Downloading photos… $progress%"
                        } else {
                            "Downloading… $progress%"
                        },
                        progress,
                        progress <= 0
                    )
                    }
                }
            } finally {
                stopWatcher.cancel()
            }

            if (isStopped || Downloads.get(record.id)?.status == DownloadStatus.CANCELED) {
                Downloads.setStatus(record.id, DownloadStatus.CANCELED)
                Notifications.canceled(applicationContext, current)
                return
            }

            Log.d(TAG, "Finished #${record.id} at ${result.mainFile.absolutePath}")
            Downloads.complete(record.id, folder.absolutePath, result.warning)
            Notifications.completed(
                applicationContext,
                current.copy(folderPath = folder.absolutePath),
                result.warning
            )
        } catch (canceled: YoutubeDL.CanceledException) {
            Downloads.setStatus(record.id, DownloadStatus.CANCELED)
            Notifications.canceled(applicationContext, current)
        } catch (error: Throwable) {
            val latest = Downloads.get(record.id)
            if (latest?.status == DownloadStatus.CANCELED || isStopped) {
                Downloads.setStatus(record.id, DownloadStatus.CANCELED)
                Notifications.canceled(applicationContext, current)
            } else {
                val message = YtDlpEngine.friendlyError(error)
                Log.e(TAG, "Download #${record.id} failed: $message", error)
                Downloads.fail(record.id, message)
                Notifications.failed(applicationContext, current, message)
            }
        }
    }
}
