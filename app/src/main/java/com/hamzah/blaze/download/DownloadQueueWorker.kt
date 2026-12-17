package com.hamzah.blaze.download

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.hamzah.blaze.compress.MediaCompression
import com.hamzah.blaze.data.DownloadRecord
import com.hamzah.blaze.data.DownloadStatus
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.engine.SubtitleSelector
import com.hamzah.blaze.engine.YtDlpEngine
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tf
import com.hamzah.blaze.util.FileNaming
import com.hamzah.blaze.util.Storage
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import java.io.File

private const val TAG = "BlazeWorker"

class DownloadQueueWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo =
        Notifications.downloadPlaceholderForeground(applicationContext)

    override suspend fun doWork(): Result {
        Notifications.createChannels(applicationContext)
        Downloads.init(applicationContext)

        val recovered = Downloads.resetInterrupted()
        if (recovered > 0) {
            Log.i(TAG, "Recovered $recovered interrupted download(s)")
        }

        supervisorScope {
            val semaphore = Semaphore(5)
            val jobs = mutableListOf<Job>()
            while (!isStopped) {
                if (!semaphore.tryAcquire()) {
                    kotlinx.coroutines.delay(200)
                    continue
                }
                val queued = Downloads.nextQueued()
                if (queued == null) {
                    semaphore.release()
                    break
                }
                Downloads.setStatus(queued.id, DownloadStatus.PROBING)
                jobs += launch {
                    try {
                        process(queued)
                    } finally {
                        semaphore.release()
                    }
                }
            }
            jobs.forEach { it.join() }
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

        var current = record
        if (record.title.isBlank()) {
            Downloads.setStatus(record.id, DownloadStatus.PROBING)
            setForeground(
                Notifications.foreground(
                    applicationContext,
                    record.copy(title = t(applicationContext, "Reading video…")),
                    t(applicationContext, "Reading video…"),
                    0,
                    true
                )
            )
            val probe = try {
                YtDlpEngine.probe(applicationContext, record.url, record.platform)
            } catch (error: Throwable) {
                val message = YtDlpEngine.friendlyError(error)
                Downloads.fail(record.id, message)
                Notifications.failed(applicationContext, record, message)
                return
            }
            val isImage = probe.isImagePost
            val wantsCaptions = !isImage &&
                record.platform == com.hamzah.blaze.util.Platform.YOUTUBE &&
                record.captionsWanted
            val selection = if (wantsCaptions) {
                probe.defaultCaptionLanguage?.let {
                    SubtitleSelector.choose(
                        it,
                        probe.manualSubtitles,
                        probe.automaticCaptions
                    )
                }
            } else {
                null
            }
            val captionLang = if (selection != null) probe.defaultCaptionLanguage else null
            val warning = when {
                isImage -> null
                wantsCaptions && selection == null ->
                    "No Arabic or English captions were available. The download will continue without captions."
                else -> record.warning
            }
            val quality = if (isImage) {
                null
            } else {
                record.quality
                    ?: probe.videoHeights.firstOrNull { it <= 720 }
                    ?: probe.videoHeights.firstOrNull()
            }
            current = record.copy(
                title = probe.title,
                thumbnail = probe.thumbnail,
                mediaType = if (isImage) MediaType.IMAGE else record.mediaType,
                quality = quality,
                captionsWanted = selection != null,
                captionLang = captionLang,
                captionKey = selection?.key,
                captionAuto = selection?.auto == true,
                warning = warning
            )
            Downloads.updateProbe(
                id = record.id,
                title = current.title,
                thumbnail = current.thumbnail,
                mediaType = current.mediaType,
                quality = current.quality,
                captionsWanted = current.captionsWanted,
                captionLang = current.captionLang,
                captionKey = current.captionKey,
                captionAuto = current.captionAuto,
                warning = current.warning
            )
            if (isStopped || Downloads.get(record.id)?.status == DownloadStatus.CANCELED) {
                Downloads.setStatus(record.id, DownloadStatus.CANCELED)
                Notifications.canceled(applicationContext, current)
                return
            }
        }

        val folder = try {
            val safeTitle = FileNaming.sanitizeTitle(current.title)
            val target = current.folderPath?.let(::File)
                ?: FileNaming.uniqueFolder(Storage.ensureRoot(), current.platform, safeTitle)
            if (!target.exists() && !target.mkdirs()) {
                throw IllegalStateException("Could not create the Blaze folder")
            }
            target
        } catch (error: Throwable) {
            val message = YtDlpEngine.friendlyError(error)
            Downloads.fail(record.id, message)
            Notifications.failed(applicationContext, current, message)
            return
        }

        Downloads.setFolder(record.id, folder.absolutePath)
        current = current.copy(folderPath = folder.absolutePath)
        Downloads.setStatus(record.id, DownloadStatus.PROBING)

        setForeground(
            Notifications.foreground(
                applicationContext,
                current,
                t(applicationContext, "Preparing downloader…"),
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
                    t(applicationContext, "Connecting…"),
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
                            t(applicationContext, "Connecting…")
                        } else if (progress >= 95) {
                            t(applicationContext, "Finishing…")
                        } else if (current.mediaType == MediaType.IMAGE) {
                            tf(applicationContext, "Downloading photos… %d%%", progress)
                        } else {
                            tf(applicationContext, "Downloading… %d%%", progress)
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
            if (current.mediaType == MediaType.VIDEO) {
                MediaCompression.enqueueAuto(applicationContext, result.mainFile)
            }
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
