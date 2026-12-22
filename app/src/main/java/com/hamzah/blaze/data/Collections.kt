package com.hamzah.blaze.data

import androidx.compose.runtime.Immutable

import android.content.Context
import com.hamzah.blaze.transfer.TRANSFERRED_COLLECTION_ID
import com.hamzah.blaze.transfer.TRANSFERRED_DEFAULT_NAME
import com.hamzah.blaze.util.Platform
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class CollectionKind {
    SNAPTUBE,
    VIDEOS,
    PHOTOS,
    MUSIC,
    CUSTOM,
    UNCOMPLETED,
    UNWATCHED,
    TRANSFERRED
}

@Immutable
data class MediaCollection(
    val id: String,
    val name: String,
    val kind: CollectionKind
)

object CollectionsStore {
    private const val PREFS = "blaze_collections"
    private const val KEY_COLLECTIONS = "collections"
    private const val KEY_ASSIGNMENTS = "assignments"
    private const val KEY_DELETED = "deleted_defaults"

    private val lock = Any()

    fun seed(context: Context, includeSnaptube: Boolean): List<MediaCollection> = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = loadLocked(prefs).toMutableList()
        val deleted = prefs.getStringSet(KEY_DELETED, emptySet()).orEmpty()
        var changed = false

        val legacyShorts = current.filter { it.id == "saved-shorts" }
        if (legacyShorts.isNotEmpty()) {
            current.removeAll(legacyShorts)
            saveAssignments(
                prefs,
                loadAssignments(prefs).filterValues { it != "saved-shorts" }
            )
            changed = true
        }

        if (current.none { it.kind == CollectionKind.VIDEOS } && "videos" !in deleted) {
            current += MediaCollection("videos", "Videos", CollectionKind.VIDEOS)
            changed = true
        }
        if (current.none { it.kind == CollectionKind.PHOTOS } && "photos" !in deleted) {
            current += MediaCollection("photos", "Photos", CollectionKind.PHOTOS)
            changed = true
        }
        if (current.none { it.kind == CollectionKind.MUSIC } && "music" !in deleted) {
            current += MediaCollection("music", "Music", CollectionKind.MUSIC)
            changed = true
        }
        if (
            includeSnaptube &&
            current.none { it.kind == CollectionKind.SNAPTUBE } &&
            "snaptube" !in deleted
        ) {
            current += MediaCollection("snaptube", "Snaptube", CollectionKind.SNAPTUBE)
            changed = true
        }
        if (
            current.none { it.kind == CollectionKind.UNCOMPLETED } &&
            "uncompleted" !in deleted
        ) {
            current += MediaCollection("uncompleted", "Uncompleted", CollectionKind.UNCOMPLETED)
            changed = true
        }
        if (
            current.none { it.kind == CollectionKind.UNWATCHED } &&
            "unwatched" !in deleted
        ) {
            current += MediaCollection("unwatched", "Unwatched", CollectionKind.UNWATCHED)
            changed = true
        }
        if (current.none { it.id == TRANSFERRED_COLLECTION_ID || it.kind == CollectionKind.TRANSFERRED }) {
            current += MediaCollection(
                TRANSFERRED_COLLECTION_ID,
                TRANSFERRED_DEFAULT_NAME,
                CollectionKind.TRANSFERRED
            )
            changed = true
        }
        if (changed) saveLocked(prefs, current)
        current
    }

    fun assignments(context: Context): Map<String, String> = synchronized(lock) {
        loadAssignments(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }

    fun collectionFor(
        item: DownloadedMedia,
        collections: List<MediaCollection>,
        assignments: Map<String, String>
    ): String? {
        val assigned = assignments[item.folder.absolutePath]
        if (assigned != null && collections.any { it.id == assigned }) return assigned
        val preferred = when {
            item.platform == Platform.TRANSFERRED -> CollectionKind.TRANSFERRED
            item.mediaType == MediaType.IMAGE -> CollectionKind.PHOTOS
            item.mediaType == MediaType.AUDIO -> CollectionKind.MUSIC
            item.platform == Platform.SNAPTUBE -> CollectionKind.SNAPTUBE
            else -> CollectionKind.VIDEOS
        }
        collections.firstOrNull { it.kind == preferred }?.let { return it.id }
        val fallbacks = when (preferred) {
            CollectionKind.SNAPTUBE -> listOf(
                CollectionKind.VIDEOS,
                CollectionKind.PHOTOS,
                CollectionKind.MUSIC
            )
            CollectionKind.MUSIC -> listOf(
                CollectionKind.VIDEOS,
                CollectionKind.SNAPTUBE,
                CollectionKind.PHOTOS
            )
            CollectionKind.VIDEOS -> listOf(
                CollectionKind.SNAPTUBE,
                CollectionKind.PHOTOS,
                CollectionKind.MUSIC
            )
            CollectionKind.PHOTOS -> listOf(
                CollectionKind.VIDEOS,
                CollectionKind.SNAPTUBE,
                CollectionKind.MUSIC
            )
            CollectionKind.CUSTOM -> emptyList()
            CollectionKind.UNCOMPLETED -> emptyList()
            CollectionKind.UNWATCHED -> emptyList()
            CollectionKind.TRANSFERRED -> emptyList()
        }
        return fallbacks.firstNotNullOfOrNull { kind ->
            collections.firstOrNull { it.kind == kind }?.id
        }
    }

    fun itemCount(
        collection: MediaCollection,
        downloaded: List<DownloadedMedia>,
        collections: List<MediaCollection>,
        assignments: Map<String, String>
    ): Int {
        if (collection.kind == CollectionKind.UNCOMPLETED) {
            return downloaded.count {
                it.mediaType == MediaType.VIDEO && it.progress?.isResumable == true
            }
        }
        if (collection.kind == CollectionKind.UNWATCHED) {
            return downloaded.count {
                it.mediaType == MediaType.VIDEO && it.progress?.hasProgress != true
            }
        }
        return downloaded.count {
            collectionFor(it, collections, assignments) == collection.id
        }
    }

    fun create(context: Context, name: String, existing: List<MediaCollection>): MediaCollection? = synchronized(lock) {
        val clean = name.trim()
        if (clean.isBlank() || existing.any { it.name.equals(clean, ignoreCase = true) }) return null
        val item = MediaCollection(
            id = "custom-${UUID.randomUUID()}",
            name = clean,
            kind = CollectionKind.CUSTOM
        )
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updated = loadLocked(prefs) + item
        saveLocked(prefs, updated)
        item
    }

    fun rename(
        context: Context,
        id: String,
        name: String,
        existing: List<MediaCollection>
    ): List<MediaCollection>? = synchronized(lock) {
        val clean = name.trim()
        val target = existing.firstOrNull { it.id == id } ?: return null
        if (clean.isBlank()) return null
        if (clean.equals(target.name, ignoreCase = true)) return existing
        if (existing.any { it.id != id && it.name.equals(clean, ignoreCase = true) }) {
            return null
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updated = loadLocked(prefs).map {
            if (it.id == id) it.copy(name = clean) else it
        }
        saveLocked(prefs, updated)
        updated
    }

    fun delete(context: Context, id: String): List<MediaCollection> = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val updated = loadLocked(prefs).filterNot { it.id == id }
        saveLocked(prefs, updated)
        val assignments = loadAssignments(prefs).filterValues { it != id }
        saveAssignments(prefs, assignments)
        if (id in setOf("videos", "music", "photos", "snaptube", "uncompleted", "unwatched")) {
            val deleted = prefs.getStringSet(KEY_DELETED, emptySet()).orEmpty() + id
            prefs.edit().putStringSet(KEY_DELETED, deleted).apply()
        }
        updated
    }

    fun assign(context: Context, folderPath: String, collectionId: String?) = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val assignments = loadAssignments(prefs).toMutableMap()
        if (collectionId == null) {
            assignments.remove(folderPath)
        } else {
            assignments[folderPath] = collectionId
        }
        saveAssignments(prefs, assignments)
    }

    private fun loadLocked(prefs: android.content.SharedPreferences): List<MediaCollection> {
        val raw = prefs.getString(KEY_COLLECTIONS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.getJSONObject(index)
                    add(
                        MediaCollection(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            kind = runCatching {
                                CollectionKind.valueOf(obj.getString("kind"))
                            }.getOrDefault(CollectionKind.CUSTOM)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveLocked(prefs: android.content.SharedPreferences, items: List<MediaCollection>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("kind", item.kind.name)
                }
            )
        }
        prefs.edit().putString(KEY_COLLECTIONS, array.toString()).apply()
    }

    private fun loadAssignments(prefs: android.content.SharedPreferences): Map<String, String> {
        val raw = prefs.getString(KEY_ASSIGNMENTS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.getString(key)
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun saveAssignments(prefs: android.content.SharedPreferences, map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (key, value) -> obj.put(key, value) }
        prefs.edit().putString(KEY_ASSIGNMENTS, obj.toString()).apply()
    }
}
