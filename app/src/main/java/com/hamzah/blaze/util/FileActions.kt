package com.hamzah.blaze.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.core.content.FileProvider
import com.hamzah.blaze.data.DownloadRecord
import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.download.Notifications
import java.io.File

object FileActions {
    fun play(context: Context, record: DownloadRecord): Boolean {
        val file = Notifications.fileFor(record) ?: return false
        return playFile(context, file, chooser = record.mediaType != MediaType.IMAGE)
    }

    fun play(context: Context, item: DownloadedMedia): Boolean {
        return playFile(context, item.mainFile, chooser = item.mediaType != MediaType.IMAGE)
    }

    private fun playFile(context: Context, file: File, chooser: Boolean = true): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mimeFor(file))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (chooser) {
                context.startActivity(Intent.createChooser(intent, "Open with"))
            } else {
                context.startActivity(intent)
            }
            true
        }.getOrElse {
            Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun mimeFor(file: File): String {
        return when (file.extension.lowercase()) {
            "mp4", "m4v", "mov" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "3gp" -> "video/3gpp"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "aac" -> "audio/aac"
            "opus", "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            else -> "application/octet-stream"
        }
    }

    fun openFolder(context: Context, folder: File): Boolean {
        val externalRoot = Environment.getExternalStorageDirectory()
        val relative = runCatching { folder.relativeTo(externalRoot) }.getOrNull()
        if (relative == null || relative.path.startsWith("..")) {
            Toast.makeText(context, "Could not open the folder", Toast.LENGTH_SHORT).show()
            return false
        }

        val documentUri: Uri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:" + relative.path
        )
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK

        val explicitHandlers = listOf(
            "com.google.android.documentsui" to "com.android.documentsui.files.FilesActivity",
            "com.android.documentsui" to "com.android.documentsui.files.FilesActivity"
        )
        for ((pkg, activity) in explicitHandlers) {
            val intent = Intent(Intent.ACTION_VIEW)
                .setClassName(pkg, activity)
                .setDataAndType(documentUri, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(flags)
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }

        val implicitIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(documentUri, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(flags)
        if (runCatching { context.startActivity(implicitIntent) }.isSuccess) return true

        Toast.makeText(context, "Could not open the folder", Toast.LENGTH_SHORT).show()
        return false
    }

    fun openRoot(context: Context): Boolean = openFolder(context, Storage.root())
}
