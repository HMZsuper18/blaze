package com.hamzah.blaze.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.hamzah.blaze.util.Platform

object Downloads {
    private const val DB_NAME = "blaze.db"
    private const val DB_VERSION = 1
    private const val TABLE = "downloads"
    private val lock = Any()

    private lateinit var helper: Helper

    fun init(context: Context) {
        if (::helper.isInitialized) return
        synchronized(lock) {
            if (!::helper.isInitialized) {
                helper = Helper(context.applicationContext)
            }
        }
    }

    fun insert(item: NewDownload): Long = synchronized(lock) {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("url", item.url)
            put("platform", item.platform.name)
            put("title", item.title)
            put("thumbnail", item.thumbnail)
            put("media_type", item.mediaType.name)
            put("quality", item.quality)
            put("captions_wanted", if (item.captionsWanted) 1 else 0)
            put("caption_lang", item.captionLang)
            put("caption_key", item.captionKey)
            put("caption_auto", if (item.captionAuto) 1 else 0)
            put("status", DownloadStatus.QUEUED.name)
            put("progress", 0)
            put("warning", item.warning)
            put("created_at", now)
            put("updated_at", now)
        }
        helper.writableDatabase.insert(TABLE, null, values)
    }

    fun get(id: Long): DownloadRecord? = synchronized(lock) {
        helper.readableDatabase.query(
            TABLE,
            null,
            "id = ?",
            arrayOf(id.toString()),
            null,
            null,
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toRecord() else null
        }
    }

    fun nextQueued(): DownloadRecord? = synchronized(lock) {
        helper.readableDatabase.query(
            TABLE,
            null,
            "status = ?",
            arrayOf(DownloadStatus.QUEUED.name),
            null,
            null,
            "created_at ASC",
            "1"
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.toRecord() else null
        }
    }

    fun setStatus(
        id: Long,
        status: DownloadStatus,
        error: String? = null,
        warning: String? = null,
        folderPath: String? = null
    ) = synchronized(lock) {
        val values = ContentValues().apply {
            put("status", status.name)
            put("updated_at", System.currentTimeMillis())
            if (error != null) put("error", error)
            if (warning != null) put("warning", warning)
            if (folderPath != null) put("folder_path", folderPath)
        }
        helper.writableDatabase.update(TABLE, values, "id = ?", arrayOf(id.toString()))
    }

    fun updateProbe(
        id: Long,
        title: String,
        thumbnail: String?,
        mediaType: MediaType,
        quality: Int?,
        captionsWanted: Boolean,
        captionLang: String?,
        captionKey: String?,
        captionAuto: Boolean,
        warning: String?
    ) = synchronized(lock) {
        val values = ContentValues().apply {
            put("title", title)
            if (thumbnail.isNullOrBlank()) putNull("thumbnail") else put("thumbnail", thumbnail)
            put("media_type", mediaType.name)
            if (quality == null) putNull("quality") else put("quality", quality)
            put("captions_wanted", if (captionsWanted) 1 else 0)
            if (captionLang == null) putNull("caption_lang") else put("caption_lang", captionLang)
            if (captionKey == null) putNull("caption_key") else put("caption_key", captionKey)
            put("caption_auto", if (captionAuto) 1 else 0)
            if (warning.isNullOrBlank()) putNull("warning") else put("warning", warning)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(TABLE, values, "id = ?", arrayOf(id.toString()))
    }

    fun setFolder(id: Long, folderPath: String) = synchronized(lock) {
        val values = ContentValues().apply {
            put("folder_path", folderPath)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(TABLE, values, "id = ?", arrayOf(id.toString()))
    }

    fun setProgress(id: Long, progress: Int) = synchronized(lock) {
        val values = ContentValues().apply {
            put("progress", progress.coerceIn(0, 100))
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(
            TABLE,
            values,
            "id = ? AND status = ?",
            arrayOf(id.toString(), DownloadStatus.DOWNLOADING.name)
        )
    }

    fun complete(id: Long, folderPath: String, warning: String?) = synchronized(lock) {
        val values = ContentValues().apply {
            put("status", DownloadStatus.COMPLETED.name)
            put("progress", 100)
            put("folder_path", folderPath)
            put("updated_at", System.currentTimeMillis())
            if (warning.isNullOrBlank()) putNull("warning") else put("warning", warning)
        }
        helper.writableDatabase.update(TABLE, values, "id = ?", arrayOf(id.toString()))
    }

    fun fail(id: Long, error: String) = synchronized(lock) {
        val values = ContentValues().apply {
            put("status", DownloadStatus.FAILED.name)
            put("error", error)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(TABLE, values, "id = ?", arrayOf(id.toString()))
    }

    fun cancel(id: Long) = synchronized(lock) {
        val values = ContentValues().apply {
            put("status", DownloadStatus.CANCELED.name)
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(
            TABLE,
            values,
            "id = ? AND status != ?",
            arrayOf(id.toString(), DownloadStatus.COMPLETED.name)
        )
    }

    fun retry(id: Long) = synchronized(lock) {
        val values = ContentValues().apply {
            put("status", DownloadStatus.QUEUED.name)
            put("progress", 0)
            putNull("error")
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(
            TABLE,
            values,
            "id = ? AND status IN (?, ?)",
            arrayOf(id.toString(), DownloadStatus.FAILED.name, DownloadStatus.CANCELED.name)
        )
    }

    fun remove(id: Long) = synchronized(lock) {
        helper.writableDatabase.delete(TABLE, "id = ?", arrayOf(id.toString()))
    }

    fun deleteByFolderPath(folderPath: String): Int = synchronized(lock) {
        helper.writableDatabase.delete(TABLE, "folder_path = ?", arrayOf(folderPath))
    }

    fun clearFinished(): Int = synchronized(lock) {
        helper.writableDatabase.delete(
            TABLE,
            "status IN (?, ?, ?)",
            arrayOf(
                DownloadStatus.COMPLETED.name,
                DownloadStatus.FAILED.name,
                DownloadStatus.CANCELED.name
            )
        )
    }

    fun listAll(): List<DownloadRecord> = synchronized(lock) {
        helper.readableDatabase.query(
            TABLE,
            null,
            null,
            null,
            null,
            null,
            "created_at DESC"
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toRecord())
            }
        }
    }

    fun activeCount(): Int = synchronized(lock) {
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE WHERE status IN (?, ?, ?)",
            arrayOf(
                DownloadStatus.QUEUED.name,
                DownloadStatus.PROBING.name,
                DownloadStatus.DOWNLOADING.name
            )
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun resetInterrupted(): Int = synchronized(lock) {
        val values = ContentValues().apply {
            put("status", DownloadStatus.QUEUED.name)
            put("progress", 0)
            putNull("error")
            put("updated_at", System.currentTimeMillis())
        }
        helper.writableDatabase.update(
            TABLE,
            values,
            "status IN (?, ?)",
            arrayOf(DownloadStatus.PROBING.name, DownloadStatus.DOWNLOADING.name)
        )
    }

    private fun android.database.Cursor.toRecord(): DownloadRecord {
        val platform = runCatching {
            Platform.valueOf(getString(getColumnIndexOrThrow("platform")))
        }.getOrDefault(Platform.YOUTUBE)
        val mediaType = runCatching {
            MediaType.valueOf(getString(getColumnIndexOrThrow("media_type")))
        }.getOrDefault(MediaType.VIDEO)
        val status = runCatching {
            DownloadStatus.valueOf(getString(getColumnIndexOrThrow("status")))
        }.getOrDefault(DownloadStatus.FAILED)
        return DownloadRecord(
            id = getLong(getColumnIndexOrThrow("id")),
            url = getString(getColumnIndexOrThrow("url")),
            platform = platform,
            title = getString(getColumnIndexOrThrow("title")),
            thumbnail = getStringOrNull("thumbnail"),
            mediaType = mediaType,
            quality = getIntOrNull("quality"),
            captionsWanted = getInt(getColumnIndexOrThrow("captions_wanted")) == 1,
            captionLang = getStringOrNull("caption_lang"),
            captionKey = getStringOrNull("caption_key"),
            captionAuto = getInt(getColumnIndexOrThrow("caption_auto")) == 1,
            status = status,
            progress = getInt(getColumnIndexOrThrow("progress")),
            folderPath = getStringOrNull("folder_path"),
            error = getStringOrNull("error"),
            warning = getStringOrNull("warning"),
            createdAt = getLong(getColumnIndexOrThrow("created_at")),
            updatedAt = getLong(getColumnIndexOrThrow("updated_at"))
        )
    }

    private fun android.database.Cursor.getStringOrNull(name: String): String? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getString(index)
    }

    private fun android.database.Cursor.getIntOrNull(name: String): Int? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getInt(index)
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    url TEXT NOT NULL,
                    platform TEXT NOT NULL,
                    title TEXT NOT NULL,
                    thumbnail TEXT,
                    media_type TEXT NOT NULL,
                    quality INTEGER,
                    captions_wanted INTEGER NOT NULL DEFAULT 0,
                    caption_lang TEXT,
                    caption_key TEXT,
                    caption_auto INTEGER NOT NULL DEFAULT 0,
                    status TEXT NOT NULL,
                    progress INTEGER NOT NULL DEFAULT 0,
                    folder_path TEXT,
                    error TEXT,
                    warning TEXT,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_downloads_status ON $TABLE(status)")
            db.execSQL("CREATE INDEX idx_downloads_created ON $TABLE(created_at)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS $TABLE")
            onCreate(db)
        }
    }
}
