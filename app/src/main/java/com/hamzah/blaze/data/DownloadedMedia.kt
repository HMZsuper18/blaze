package com.hamzah.blaze.data

import androidx.compose.runtime.Immutable

import com.hamzah.blaze.util.Platform
import java.io.File

@Immutable
data class DownloadedMedia(
    val folder: File,
    val platform: Platform,
    val title: String,
    val mainFile: File,
    val captionsFile: File?,
    val mediaType: MediaType,
    val size: Long,
    val lastModified: Long,
    val thumbnailUrl: String?,
    val thumbnailFile: File?,
    val sourceUrl: String?,
    val progress: PlaybackProgress? = null,
    val openFolder: File = folder,
    val directSource: Boolean = false,
    val imageCount: Int = 0
)
