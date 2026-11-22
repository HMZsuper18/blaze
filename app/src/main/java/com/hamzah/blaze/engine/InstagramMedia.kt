package com.hamzah.blaze.engine

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class InstagramPost(
    val title: String,
    val author: String?,
    val images: List<String>,
    val videos: List<String>
)

data class InstagramImageSet(
    val files: List<File>,
    val expectedCount: Int
)

object InstagramMedia {
    private const val TAG = "BlazeInstagram"
    private const val GOOGLEBOT =
        "Googlebot/2.1 (+http://www.google.com/bot.html)"
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    private val scriptRegex = Regex(
        """<script[^>]*type="application/json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val shortcodeRegex = Regex(
        """instagram\.com/(?:[^/]+/)?(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""",
        RegexOption.IGNORE_CASE
    )

    private val cache = ConcurrentHashMap<String, InstagramPost>()
    private val oembedCache = ConcurrentHashMap<String, InstagramPost>()

    suspend fun probe(url: String): InstagramPost? = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it }
        val shortcode = shortcode(url) ?: return@withContext null
        val html = fetch(url, GOOGLEBOT) ?: return@withContext null
        val post = parse(html, shortcode)
        if (post != null && post.images.isNotEmpty()) {
            cache[url] = post
            Log.d(TAG, "Found ${post.images.size} image(s) for $shortcode")
            post
        } else {
            Log.d(TAG, "No images found for $shortcode")
            null
        }
    }

    suspend fun probeOembed(url: String): InstagramPost? = withContext(Dispatchers.IO) {
        oembedCache[url]?.let { return@withContext it }
        val endpoint = "https://www.instagram.com/api/v1/oembed/?url=" +
            java.net.URLEncoder.encode(url, "UTF-8")
        val body = fetch(endpoint, BROWSER_UA) ?: return@withContext null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext null
        val thumbnail = json.optString("thumbnail_url")
            .takeIf { it.isNotBlank() }
            ?: return@withContext null
        val title = json.optString("title")
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(120)
            ?.trim()
            .orEmpty()
            .ifBlank { "Instagram photo" }
        val author = json.optString("author_name").takeIf { it.isNotBlank() }
        InstagramPost(title = title, author = author, images = listOf(thumbnail), videos = emptyList())
            .also { oembedCache[url] = it }
    }

    suspend fun downloadImages(
        url: String,
        folder: File,
        onProgress: (Int) -> Unit
    ): InstagramImageSet = withContext(Dispatchers.IO) {
        val post = cache[url] ?: oembedCache[url] ?: probe(url)
            ?: throw IllegalStateException("Could not read this Instagram post")
        if (post.images.isEmpty()) {
            throw IllegalStateException("This Instagram post has no photos")
        }

        folder.mkdirs()
        val files = mutableListOf<File>()
        post.images.forEachIndexed { index, imageUrl ->
            val file = downloadImage(imageUrl, folder, index + 1)
            if (file != null) files.add(file)
            onProgress(((index + 1) * 100 / post.images.size).coerceIn(1, 100))
        }
        if (files.isEmpty()) {
            throw IllegalStateException("Instagram did not return any downloadable photos")
        }
        InstagramImageSet(files = files, expectedCount = post.images.size)
    }

    private fun parse(html: String, shortcode: String): InstagramPost? {
        for (match in scriptRegex.findAll(html)) {
            val body = match.groupValues[1]
            if (!body.contains("image_versions2") && !body.contains("carousel_media")) {
                continue
            }
            val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val media = findMedia(root, shortcode) ?: findAnyMedia(root) ?: continue
            val post = buildPost(media)
            if (post.images.isNotEmpty()) return post
        }
        return null
    }

    private fun findMedia(node: Any?, shortcode: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                val code = node.optString("code")
                    .ifBlank { node.optString("shortcode") }
                if (
                    code == shortcode &&
                    (node.has("image_versions2") || node.has("carousel_media"))
                ) {
                    return node
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findMedia(node.opt(keys.next()), shortcode)?.let { return it }
                }
            }

            is JSONArray -> {
                for (index in 0 until node.length()) {
                    findMedia(node.opt(index), shortcode)?.let { return it }
                }
            }
        }
        return null
    }

    private fun findAnyMedia(node: Any?): JSONObject? {
        when (node) {
            is JSONObject -> {
                if (node.has("image_versions2") || node.has("carousel_media")) {
                    return node
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findAnyMedia(node.opt(keys.next()))?.let { return it }
                }
            }

            is JSONArray -> {
                for (index in 0 until node.length()) {
                    findAnyMedia(node.opt(index))?.let { return it }
                }
            }
        }
        return null
    }

    private fun buildPost(media: JSONObject): InstagramPost {
        val items = mutableListOf<JSONObject>()
        val carousel = media.optJSONArray("carousel_media")
        if (carousel != null) {
            for (index in 0 until carousel.length()) {
                carousel.optJSONObject(index)?.let { items.add(it) }
            }
        } else {
            items.add(media)
        }

        val images = items.mapNotNull { item ->
            if (item.optInt("media_type", 1) == 2) null else bestImage(item)
        }
        val videos = items.mapNotNull { item ->
            if (item.optInt("media_type", 0) == 2) {
                item.optJSONArray("video_versions")
                    ?.optJSONObject(0)
                    ?.optString("url")
                    ?.takeIf { it.isNotBlank() }
            } else {
                null
            }
        }
        val caption = media.optJSONObject("caption")?.optString("text")
            .orEmpty()
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
        val title = caption.take(120).ifBlank {
            media.optString("accessibility_caption")
                .take(120)
                .ifBlank { "Instagram post" }
        }
        val author = media.optJSONObject("user")?.optString("username")
            ?.takeIf { it.isNotBlank() }
        return InstagramPost(title = title, author = author, images = images, videos = videos)
    }

    private fun bestImage(item: JSONObject): String? {
        val candidates = item.optJSONObject("image_versions2")
            ?.optJSONArray("candidates")
            ?: return null
        var best: String? = null
        var bestWidth = -1
        for (index in 0 until candidates.length()) {
            val candidate = candidates.optJSONObject(index) ?: continue
            val url = candidate.optString("url").takeIf { it.isNotBlank() } ?: continue
            val width = candidate.optInt("width", 0)
            if (best == null || width > bestWidth) {
                best = url
                bestWidth = width
            }
        }
        return best
    }

    private fun downloadImage(url: String, folder: File, index: Int): File? {
        return runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", BROWSER_UA)
            connection.setRequestProperty("Referer", "https://www.instagram.com/")
            try {
                if (connection.responseCode !in 200..299) return null
                val contentType = connection.contentType.orEmpty().lowercase()
                val path = url.substringBefore('?').lowercase()
                val extension = when {
                    contentType.contains("webp") || path.endsWith(".webp") -> "webp"
                    contentType.contains("png") || path.endsWith(".png") -> "png"
                    else -> "jpg"
                }
                val target = File(folder, "image-%02d.%s".format(index, extension))
                val part = File(folder, target.name + ".part")
                connection.inputStream.use { input ->
                    part.outputStream().use { output -> input.copyTo(output) }
                }
                if (part.length() <= 1000L) {
                    part.delete()
                    return null
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                target.takeIf { it.length() > 0L }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun fetch(url: String, userAgent: String): String? {
        return runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            try {
                if (connection.responseCode !in 200..299) return null
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun shortcode(url: String): String? =
        shortcodeRegex.find(url)?.groupValues?.getOrNull(1)
}
