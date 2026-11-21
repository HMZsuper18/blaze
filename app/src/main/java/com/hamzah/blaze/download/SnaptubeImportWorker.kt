package com.hamzah.blaze.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hamzah.blaze.data.SnaptubeImporter

class SnaptubeImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        SnaptubeImporter.prepareDirectMode(applicationContext)
        return Result.success()
    }
}
