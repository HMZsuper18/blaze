package com.hamzah.blaze.data

import android.content.ContentUris
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import com.hamzah.blaze.compress.VideoProbe
import org.json.JSONObject
import java.io.File

/**
 * Imports watched positions saved by other Android players.
 *
 * - The standard MediaStore video bookmark is read automatically. Gallery apps
 *   and players that honor it write to this column already.
 * - Exported VLC databases (`vlc_media.db`, from VLC > Settings > Advanced >
 *   Dump media database) and Kodi's MyVideos databases are picked up from
 *   shared storage when present. Their private app databases are sandboxed by
 *   Android and cannot be read without root.
 *
 * Each source remembers the last imported value so old external bookmarks do
 * not keep overwriting newer playback progress made inside Blaze.
 */
object ExternalProgressImporter {
    private const val PREFS = "blaze_external_progress"
    private const val KEY_SOURCES = "sources"
    private const val SYNC_INTERVAL_MS = 15_000L
    private val lock = Any()
    private var lastRunAt = 0L
    private var lastItemSignature = ""

    private data class Candidate(
        val source: String,
        val path: String?,
        val displayName: String?,
        val size: Long,
        val positionMs: Long,
        val durationMs: Long,
        val updatedAt: Long = 0L
    )

    private data class ImportedPosition(
        val source: String,
        val positionMs: Long,
        val durationMs: Long,
        val updatedAt: Long
    )

    fun sync(context: Context, items: List<DownloadedMedia>): List<DownloadedMedia> = synchronized(lock) {
        val videos = items.filter {
            it.mediaType == MediaType.VIDEO && it.folder.isDirectory && it.mainFile.isFile
        }
        if (videos.isEmpty()) return items
        val signature = videos.joinToString("|") {
            "${it.folder.absolutePath}:${it.mainFile.length()}:${it.mainFile.lastModified()}"
        }
        val now = SystemClock.elapsedRealtime()
        if (signature == lastItemSignature && now - lastRunAt in 0 until SYNC_INTERVAL_MS) {
            return items
        }
        lastItemSignature = signature
        lastRunAt = now
        return runCatching {
            val updated = applyCandidates(context, videos)
            if (updated.isEmpty()) items else items.map { item ->
                updated[item.folder.absolutePath]?.let { item.copy(progress = it) } ?: item
            }
        }.getOrDefault(items)
    }

    private fun applyCandidates(
        context: Context,
        videos: List<DownloadedMedia>
    ): Map<String, PlaybackProgress> {
        val candidates = buildList {
            addAll(readMediaStore(context))
            addAll(readVlcExport(videos))
            addAll(readKodi())
        }
        if (candidates.isEmpty()) return emptyMap()

        val byPath = HashMap<String, MutableList<DownloadedMedia>>()
        val byName = HashMap<String, MutableList<DownloadedMedia>>()
        for (item in videos) {
            val path = runCatching { item.mainFile.canonicalPath }.getOrDefault(item.mainFile.absolutePath)
            byPath.getOrPut(path) { mutableListOf() } += item
            byName.getOrPut(item.mainFile.name.lowercase()) { mutableListOf() } += item
        }

        val matched = mutableListOf<Pair<DownloadedMedia, Candidate>>()
        for (candidate in candidates) {
            var targets: List<DownloadedMedia> = emptyList()
            val rawPath = candidate.path
            if (!rawPath.isNullOrBlank()) {
                val normalized = normalizePath(rawPath)
                targets = byPath[normalized].orEmpty()
            }
            if (targets.isEmpty() && !candidate.displayName.isNullOrBlank()) {
                val named = byName[candidate.displayName.lowercase()].orEmpty()
                val sized = if (candidate.size > 0L) {
                    named.filter { it.mainFile.length() == candidate.size }
                } else {
                    named
                }
                if (sized.size == 1) targets = sized
            }
            for (item in targets) {
                matched += item to candidate
            }
        }
        if (matched.isEmpty()) return emptyMap()

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sources = runCatching {
            JSONObject(prefs.getString(KEY_SOURCES, "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        val applied = LinkedHashMap<String, ImportedPosition>()
        for ((item, candidate) in matched) {
            val key = "${candidate.source}|${item.folder.absolutePath}"
            val lastApplied = sources.optLong(key, -1L)
            if (lastApplied == candidate.positionMs) continue
            if (candidate.updatedAt > 0L &&
                item.progress != null &&
                item.progress.updatedAt > candidate.updatedAt
            ) {
                continue
            }
            val existing = applied[item.folder.absolutePath]
            val reachable = candidate.durationMs > 0L &&
                candidate.positionMs > 0L &&
                candidate.positionMs <= candidate.durationMs + 5_000L
            if (!reachable) continue
            if (existing == null || candidate.updatedAt >= existing.updatedAt) {
                applied[item.folder.absolutePath] = ImportedPosition(
                    source = candidate.source,
                    positionMs = candidate.positionMs.coerceAtMost(candidate.durationMs),
                    durationMs = candidate.durationMs,
                    updatedAt = candidate.updatedAt
                )
            }
            sources.put(key, candidate.positionMs)
        }
        if (applied.isEmpty()) return emptyMap()

        val now = System.currentTimeMillis()
        val result = LinkedHashMap<String, PlaybackProgress>()
        for (item in videos) {
            val imported = applied[item.folder.absolutePath] ?: continue
            PlaybackProgressStore.save(item.folder, imported.positionMs, imported.durationMs)
            result[item.folder.absolutePath] = PlaybackProgress(
                positionMs = imported.positionMs,
                durationMs = imported.durationMs,
                updatedAt = if (imported.updatedAt > 0L) imported.updatedAt else now
            )
        }
        prefs.edit().putString(KEY_SOURCES, sources.toString()).apply()
        return result
    }

    private fun normalizePath(raw: String): String {
        val trimmed = raw.trim()
        val path = when {
            trimmed.startsWith("file://") -> runCatching { Uri.parse(trimmed).path }.getOrNull() ?: trimmed
            else -> trimmed
        }
        return runCatching { File(path).canonicalPath }.getOrDefault(path)
    }

    private fun readMediaStore(context: Context): List<Candidate> {
        return runCatching {
            val bookmarkColumn = MediaStore.Video.VideoColumns.BOOKMARK
            val projection = arrayOf(
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE,
                bookmarkColumn,
                MediaStore.Video.Media.DURATION
            )
            val uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val result = mutableListOf<Candidate>()
            context.contentResolver.query(
                uri,
                projection,
                "$bookmarkColumn IS NOT NULL AND $bookmarkColumn > 0",
                null,
                null
            )?.use { cursor ->
                val dataIndex = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val nameIndex = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val bookmarkIndex = cursor.getColumnIndex(bookmarkColumn)
                val durationIndex = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                while (cursor.moveToNext()) {
                    val position = if (bookmarkIndex >= 0) cursor.getLong(bookmarkIndex) else 0L
                    val duration = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L
                    if (position <= 0L || duration <= 0L) continue
                    result += Candidate(
                        source = "mediastore",
                        path = if (dataIndex >= 0) cursor.getString(dataIndex) else null,
                        displayName = if (nameIndex >= 0) cursor.getString(nameIndex) else null,
                        size = if (sizeIndex >= 0) cursor.getLong(sizeIndex) else 0L,
                        positionMs = position,
                        durationMs = duration
                    )
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun readVlcExport(videos: List<DownloadedMedia>): List<Candidate> {
        val root = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: return emptyList()
        val candidates = linkedSetOf<File>()
        listOf(
            File(root, "vlc_media.db"),
            File(root, "Download/vlc_media.db"),
            File(root, "Documents/vlc_media.db"),
            File(root, "Android/data/org.videolan.vlc/files/vlc_media.db"),
            File(root, "Android/data/org.videolan.vlc/files/medialibrary/vlc_media.db"),
            File(root, "Android/data/org.videolan.vlc/files/app_db/vlc_media.db")
        ).forEach { if (it.isFile) candidates += it }
        val vlcData = File(root, "Android/data/org.videolan.vlc")
        if (vlcData.isDirectory) {
            vlcData.walkTopDown().maxDepth(4).forEach { file ->
                if (file.isFile && file.name.equals("vlc_media.db", ignoreCase = true)) {
                    candidates += file
                }
            }
        }
        val result = mutableListOf<Candidate>()
        val byPath = HashMap<String, DownloadedMedia>()
        for (item in videos) {
            val path = runCatching { item.mainFile.canonicalPath }
                .getOrDefault(item.mainFile.absolutePath)
            byPath[path] = item
        }
        for (dbFile in candidates.take(3)) {
            result += runCatching {
                readVlcDatabase(dbFile, byPath)
            }.getOrDefault(emptyList())
        }
        return result
    }

    private fun readVlcDatabase(
        file: File,
        videosByPath: Map<String, DownloadedMedia>
    ): List<Candidate> {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val tables = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table'",
                null
            ).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            val mediaTable = tables.firstOrNull { it.equals("media", ignoreCase = true) }
                ?: tables.firstOrNull { it.contains("media", ignoreCase = true) && !it.contains("playlist", true) }
                ?: return emptyList()
            val mediaColumns = columnsOf(db, mediaTable)
            fun col(vararg names: String): String? {
                for (name in names) {
                    mediaColumns.firstOrNull { it.equals(name, ignoreCase = true) }?.let { return it }
                }
                return null
            }
            val pathCol = col("mrl", "path", "filename", "file_path", "uri")
            val progressCol = col("progress", "last_position", "playback_position", "position", "time", "last_time")
            val durationCol = col("duration", "length", "total_duration")
            if (pathCol == null || progressCol == null || durationCol == null) return emptyList()
            val idCol = col("id_media", "id", "_id", "media_id")
            val timeCol = col("last_played_date", "updated_at", "last_time", "time")
            val table = mediaTable
            val query = buildString {
                append("SELECT ")
                append('"').append(pathCol).append('"')
                if (idCol != null) append(", \"").append(idCol).append('"')
                append(", \"").append(progressCol).append('"')
                append(", \"").append(durationCol).append('"')
                if (timeCol != null && !timeCol.equals(progressCol, true)) {
                    append(", \"").append(timeCol).append('"')
                }
                append(" FROM \"").append(table).append("\" WHERE \"")
                append(progressCol).append("\" IS NOT NULL")
            }
            val filePaths = if (idCol != null) readVlcFilePaths(db, tables) else emptyMap()
            val result = mutableListOf<Candidate>()
            db.rawQuery(query, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val rawPath = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    var index = 1
                    val mediaId = if (idCol != null) cursor.getLong(index++) else -1L
                    val rawProgress = cursor.getDouble(index++)
                    val rawDuration = cursor.getDouble(index++)
                    val updatedRaw = if (timeCol != null && !timeCol.equals(progressCol, true) &&
                        cursor.columnCount > index
                    ) cursor.getLong(index) else 0L
                    val path = filePaths[mediaId] ?: rawPath
                    val normalizedPath = normalizePath(path)
                    val matched = videosByPath[normalizedPath] ?: continue
                    val actualDurationMs = matched.progress?.durationMs?.takeIf { it > 0L }
                        ?: VideoProbe.videoInfo(matched.mainFile)?.durationMs
                        ?: 0L
                    if (rawDuration <= 0.0 || rawProgress <= 0.0) continue
                    val durationMs = resolveVlcDurationMs(rawDuration, actualDurationMs)
                    val positionMs = resolveVlcPositionMs(rawProgress, rawDuration, durationMs)
                    if (positionMs <= 0L || durationMs <= 0L) continue
                    result += Candidate(
                        source = "vlc",
                        path = normalizedPath,
                        displayName = path.substringAfterLast('/').substringAfterLast('\\'),
                        size = 0L,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        updatedAt = normalizeTimestampMs(updatedRaw)
                    )
                }
            }
            return result
        } finally {
            db.close()
        }
    }

    private fun readVlcFilePaths(db: SQLiteDatabase, tables: List<String>): Map<Long, String> {
        val fileTable = tables.firstOrNull { it.equals("file", ignoreCase = true) } ?: return emptyMap()
        val cols = columnsOf(db, fileTable)
        fun col(vararg names: String): String? {
            for (name in names) cols.firstOrNull { it.equals(name, ignoreCase = true) }?.let { return it }
            return null
        }
        val mediaIdCol = col("media_id", "mediaId", "id_media") ?: return emptyMap()
        val pathCol = col("path", "mrl", "uri") ?: return emptyMap()
        val result = mutableMapOf<Long, String>()
        db.rawQuery(
            "SELECT \"$mediaIdCol\", \"$pathCol\" FROM \"$fileTable\"",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val path = cursor.getString(1)
                if (path != null) result[id] = path
            }
        }
        return result
    }

    private fun readKodi(): List<Candidate> {
        val root = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: return emptyList()
        val dirs = listOf(
            File(root, "Android/data/org.xbmc.kodi/files/.kodi/userdata/Database"),
            File(root, ".kodi/userdata/Database")
        )
        val result = mutableListOf<Candidate>()
        for (dir in dirs) {
            if (!dir.isDirectory) continue
            dir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("MyVideos", ignoreCase = true) && it.extension == "db" }
                ?.sortedByDescending { it.lastModified() }
                ?.take(1)
                ?.forEach { file ->
                    result += runCatching { readKodiDatabase(file) }.getOrDefault(emptyList())
                }
        }
        return result
    }

    private fun readKodiDatabase(file: File): List<Candidate> {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val result = mutableListOf<Candidate>()
            val query = """
                SELECT f.strFileName, p.strPath, b.timeInSeconds, b.totalTimeInSeconds
                FROM bookmark b
                JOIN files f ON f.idFile = b.idFile
                JOIN path p ON p.idPath = f.idPath
                WHERE b.timeInSeconds > 0 AND b.totalTimeInSeconds > 0
            """.trimIndent()
            db.rawQuery(query, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: continue
                    val dir = cursor.getString(1) ?: continue
                    val positionSec = cursor.getLong(2)
                    val durationSec = cursor.getLong(3)
                    if (positionSec <= 0L || durationSec <= 0L) continue
                    val path = if (dir.endsWith("/")) dir + name else "$dir/$name"
                    result += Candidate(
                        source = "kodi",
                        path = path,
                        displayName = name,
                        size = 0L,
                        positionMs = positionSec * 1000L,
                        durationMs = durationSec * 1000L
                    )
                }
            }
            return result
        } finally {
            db.close()
        }
    }

    private fun columnsOf(db: SQLiteDatabase, table: String): List<String> {
        return db.rawQuery("PRAGMA table_info(\"$table\")", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val nameIndex = cursor.getColumnIndex("name")
                    if (nameIndex >= 0) cursor.getString(nameIndex)?.let { add(it) }
                }
            }
        }
    }

    private fun resolveVlcDurationMs(raw: Double, actualDurationMs: Long): Long {
        if (raw <= 0.0) return 0L
        if (actualDurationMs > 0L) {
            val candidates = listOf(raw, raw * 1000.0, raw / 1000.0)
            val best = candidates.minByOrNull { kotlin.math.abs(it - actualDurationMs) } ?: raw
            if (kotlin.math.abs(best - actualDurationMs) <= actualDurationMs * 0.2) {
                return actualDurationMs
            }
            return best.toLong().coerceAtLeast(1L)
        }
        val value = raw.toLong()
        return when {
            raw >= 10_000_000.0 -> (raw / 1000.0).toLong()
            value <= 86_400L -> value * 1000L
            else -> value
        }
    }

    private fun resolveVlcPositionMs(
        rawProgress: Double,
        rawDuration: Double,
        durationMs: Long
    ): Long {
        return if (rawProgress <= 1.0) {
            (rawProgress * durationMs).toLong()
        } else {
            val scale = if (rawDuration > 0.0) durationMs / rawDuration else 1.0
            (rawProgress * scale).toLong()
        }.coerceIn(0L, durationMs)
    }

    private fun normalizeTimestampMs(raw: Long): Long {
        if (raw <= 0L) return 0L
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }
}
