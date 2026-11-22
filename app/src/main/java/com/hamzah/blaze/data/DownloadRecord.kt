package com.hamzah.blaze.data

import androidx.compose.runtime.Immutable

import com.hamzah.blaze.util.Platform

enum class MediaType {
    VIDEO,
    AUDIO,
    IMAGE
}

enum class DownloadStatus {
    QUEUED,
    PROBING,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELED
}

@Immutable
data class DownloadRecord(
    val id: Long,
    val url: String,
    val platform: Platform,
    val title: String,
    val thumbnail: String?,
    val mediaType: MediaType,
    val quality: Int?,
    val captionsWanted: Boolean,
    val captionLang: String?,
    val captionKey: String?,
    val captionAuto: Boolean,
    val status: DownloadStatus,
    val progress: Int,
    val folderPath: String?,
    val error: String?,
    val warning: String?,
    val createdAt: Long,
    val updatedAt: Long
)

data class NewDownload(
    val url: String,
    val platform: Platform,
    val title: String,
    val thumbnail: String?,
    val mediaType: MediaType,
    val quality: Int?,
    val captionsWanted: Boolean,
    val captionLang: String?,
    val captionKey: String?,
    val captionAuto: Boolean,
    val warning: String?
)
