package com.hamzah.blaze.engine

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/** The video itself is private, removed or blocked for this network. Retrying will not help. */
class YouTubeUnavailableException(message: String) : IllegalStateException(message)

/**
 * Fast YouTube link reader. It talks to the same InnerTube player endpoint the
 * YouTube apps use and asks for the Android VR / VisionOS clients, which return
 * direct media URLs in one small request without cookies or a browser.
 */
object YouTubeEngine {
    private const val TAG = "BlazeYouTube"
    private const val PLAYER_URL =
        "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private data class PlayerClient(
        val clientName: String,
        val clientId: Int,
        val clientVersion: String,
        val userAgent: String,
        val device: JSONObject
    )

    private val clients = listOf(
        PlayerClient(
            clientName = "VISIONOS",
            clientId = 101,
            clientVersion = "1.02",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
            device = JSONObject()
                .put("deviceMake", "Apple")
                .put("deviceModel", "RealityDevice17,1")
                .put("osName", "visionOS")
                .put("osVersion", "26.5.23O471")
        ),
        PlayerClient(
            clientName = "ANDROID_VR",
            clientId = 28,
            clientVersion = "1.60.19",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 " +
                "(Linux; U; Android 12; en_US; Quest 3 Build/SQ3A.220605.009.A1) gzip",
            device = JSONObject()
                .put("deviceMake", "Oculus")
                .put("deviceModel", "Quest 3")
                .put("androidSdkVersion", 32)
                .put("osName", "Android")
                .put("osVersion", "12")
        )
    )

    // Try IPv4 first: some mobile networks have a broken IPv6 route and would
    // otherwise stall the first connection until the timeout expires.
    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1_200, TimeUnit.MILLISECONDS)
            .readTimeout(1_800, TimeUnit.MILLISECONDS)
            .writeTimeout(1_200, TimeUnit.MILLISECONDS)
            .callTimeout(2_200, TimeUnit.MILLISECONDS)
            .dns(ipv4FirstDns)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val warmUpLatch = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch?>(null)

    /** Opens the HTTPS connection ahead of time so the first link is read faster. */
    fun warmUp() {
        val latch = java.util.concurrent.CountDownLatch(1)
        if (!warmUpLatch.compareAndSet(null, latch)) {
            runCatching { warmUpLatch.get()?.await(1_500, TimeUnit.MILLISECONDS) }
            return
        }
        try {
            runCatching {
                val request = Request.Builder()
                    .url("https://www.youtube.com/generate_204")
                    .header("User-Agent", clients.first().userAgent)
                    .get()
                    .build()
                client.newCall(request).execute().use { it.body?.bytes() }
            }.onFailure { Log.d(TAG, "Warm-up skipped: ${it.message}") }
        } finally {
            latch.countDown()
            warmUpLatch.compareAndSet(latch, null)
        }
    }

    private fun awaitWarmUp() {
        val latch = warmUpLatch.get() ?: return
        runCatching { latch.await(1_200, TimeUnit.MILLISECONDS) }
    }

    internal fun isYouTubeUrl(url: String): Boolean = parseVideoId(url) != null

    suspend fun probe(url: String): NativeProbe? = withContext(Dispatchers.IO) {
        val videoId = parseVideoId(url) ?: return@withContext null
        awaitWarmUp()
        var lastError: Throwable? = null
        for (config in clients) {
            try {
                val response = fetchPlayer(videoId, config)
                val status = response.optJSONObject("playabilityStatus")
                val state = status?.optString("status").orEmpty()
                val reason = status?.optString("reason").orEmpty()
                val directFormats = countDirectFormats(response.optJSONObject("streamingData"))
                if (directFormats > 0) {
                    val built = buildNativeProbe(response, url, config.userAgent)
                    if (built != null) {
                        Log.d(
                            TAG,
                            "Probe via ${config.clientName}: ${built.probe.videoHeights.size} qualities"
                        )
                        return@withContext built
                    }
                }
                unavailableError(state, reason)?.let { throw it }
                lastError = IllegalStateException(
                    reason.trim().ifBlank {
                        "YouTube could not play this video (${state.ifBlank { "no formats" }})."
                    }
                )
                Log.w(TAG, "${config.clientName} returned no formats: $state $reason")
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (unavailable: YouTubeUnavailableException) {
                throw unavailable
            } catch (error: Throwable) {
                lastError = error
                Log.w(TAG, "${config.clientName} probe failed: ${error.message}")
            }
        }
        throw lastError ?: IllegalStateException("Could not reach YouTube.")
    }

    private fun fetchPlayer(videoId: String, config: PlayerClient): JSONObject {
        val clientContext = JSONObject()
            .put("clientName", config.clientName)
            .put("clientVersion", config.clientVersion)
            .put("hl", "en")
        val keys = config.device.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            clientContext.put(key, config.device.get(key))
        }
        val body = JSONObject()
            .put("context", JSONObject().put("client", clientContext))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
            .toString()
            .toRequestBody(JSON_MEDIA)
        val request = Request.Builder()
            .url(PLAYER_URL)
            .header("User-Agent", config.userAgent)
            .header("X-YouTube-Client-Name", config.clientId.toString())
            .header("X-YouTube-Client-Version", config.clientVersion)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("YouTube HTTP ${response.code}")
            val text = response.body?.string().orEmpty()
            if (text.isBlank()) throw IOException("YouTube returned an empty response")
            return JSONObject(text)
        }
    }

    internal fun parseVideoId(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        var host = uri.host?.lowercase() ?: return null
        host = host.removePrefix("www.").removePrefix("m.").removePrefix("music.")
        val path = uri.path.orEmpty()
        val query = uri.rawQuery.orEmpty()
            .split('&')
            .mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null else part.substring(0, index) to part.substring(index + 1)
            }
            .toMap()
        return when {
            host == "youtu.be" -> cleanVideoId(path.trim('/').substringBefore('/'))
            host == "youtube.com" || host.endsWith(".youtube.com") -> {
                query["v"]?.let { return cleanVideoId(it) }
                val segments = path.trim('/').split('/')
                when (segments.firstOrNull()?.lowercase()) {
                    "shorts", "embed", "live", "v" ->
                        cleanVideoId(segments.getOrNull(1).orEmpty())
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun cleanVideoId(raw: String): String? {
        val id = raw.substringBefore('&').trim()
        return id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) }
    }

    private fun countDirectFormats(streaming: JSONObject?): Int {
        if (streaming == null) return 0
        var count = 0
        val arrays = listOf(
            streaming.optJSONArray("formats"),
            streaming.optJSONArray("adaptiveFormats")
        )
        for (array in arrays) {
            if (array == null) continue
            for (index in 0 until array.length()) {
                val format = array.optJSONObject(index) ?: continue
                if (format.optString("url").isNotBlank()) count++
            }
        }
        return count
    }

    internal fun buildNativeProbe(
        response: JSONObject,
        url: String,
        userAgent: String
    ): NativeProbe? {
        val streaming = response.optJSONObject("streamingData") ?: return null
        val formats = buildFormats(streaming, userAgent)
        if (formats.length() == 0) return null

        val details = response.optJSONObject("videoDetails")
        val title = details?.optString("title")?.takeIf { it.isNotBlank() } ?: "Untitled video"
        val duration = details?.optLong("lengthSeconds", 0L) ?: 0L
        val thumbnails = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumbnail = thumbnails?.let { array ->
            if (array.length() == 0) null
            else array.optJSONObject(array.length() - 1)?.optString("url")?.takeIf { it.isNotBlank() }
        }
        val (manual, automatic) = buildCaptions(response)
        val manualKeys = keys(manual)
        val autoKeys = keys(automatic)
        val languages = SubtitleSelector.availableLanguages(manualKeys, autoKeys)

        val heights = sortedSetOf<Int>()
        val bitrates = sortedSetOf<Int>()
        for (index in 0 until formats.length()) {
            val format = formats.optJSONObject(index) ?: continue
            val vcodec = format.optString("vcodec", "none")
            val acodec = format.optString("acodec", "none")
            if (vcodec != "none") {
                val height = format.optInt("height", 0)
                if (height > 0) heights.add(VideoQuality.levelFor(format.optInt("width", 0), height))
            } else if (acodec != "none") {
                val abr = format.optDouble("abr", 0.0).toInt()
                if (abr > 0) bitrates.add(abr)
            }
        }

        val infoJson = JSONObject().apply {
            put("id", details?.optString("videoId")?.takeIf { it.isNotBlank() } ?: parseVideoId(url).orEmpty())
            put("title", title)
            put("webpage_url", url)
            put("original_url", url)
            put("extractor", "youtube")
            put("extractor_key", "Youtube")
            put("duration", duration)
            put("formats", formats)
            if (manual.length() > 0) put("subtitles", manual)
            if (automatic.length() > 0) put("automatic_captions", automatic)
            if (thumbnail != null) {
                put("thumbnail", thumbnail)
                put("thumbnails", thumbnails)
            }
            put("_type", "video")
        }

        val probe = MediaProbe(
            title = title,
            thumbnail = thumbnail,
            durationSeconds = duration,
            language = null,
            videoHeights = VideoQuality.qualityLevels(heights.toList()),
            audioBitrates = bitrates.sortedDescending(),
            manualSubtitles = manualKeys,
            automaticCaptions = autoKeys,
            captionLanguages = languages,
            defaultCaptionLanguage = SubtitleSelector.defaultLanguage(null, languages),
            webpageUrl = url
        )
        return NativeProbe(probe, infoJson.toString())
    }

    private fun buildFormats(streaming: JSONObject, userAgent: String): JSONArray {
        val result = JSONArray()
        val headers = JSONObject().put("User-Agent", userAgent)
        val arrays = listOf(
            streaming.optJSONArray("formats"),
            streaming.optJSONArray("adaptiveFormats")
        )
        var index = 0
        for (array in arrays) {
            if (array == null) continue
            for (position in 0 until array.length()) {
                index++
                val source = array.optJSONObject(position) ?: continue
                val directUrl = source.optString("url").takeIf { it.isNotBlank() } ?: continue
                val mime = source.optString("mimeType")
                val codecs = parseMime(mime)
                val format = JSONObject()
                    .put("format_id", source.optString("itag").ifBlank { "fmt-$index" })
                    .put("url", directUrl)
                    .put("ext", codecs.ext)
                    .put("vcodec", codecs.vcodec)
                    .put("acodec", codecs.acodec)
                    .put("protocol", "https")
                    .put("http_headers", headers)

                val width = source.optInt("width", 0)
                val height = source.optInt("height", 0)
                if (width > 0) format.put("width", width)
                if (height > 0) format.put("height", height)
                val fps = source.optInt("fps", 0)
                if (fps > 0) format.put("fps", fps)

                val bitrate = source.optString("bitrate").toLongOrNull()
                    ?: source.optLong("bitrate", 0L).takeIf { it > 0L }
                    ?: 0L
                if (bitrate > 0L) {
                    if (codecs.vcodec == "none") format.put("abr", bitrate / 1000.0)
                    else format.put("tbr", bitrate / 1000.0)
                }
                val approxDurationMs = source.optString("approxDurationMs").toLongOrNull()
                    ?: source.optLong("approxDurationMs", 0L).takeIf { it > 0L }
                if (approxDurationMs != null && approxDurationMs > 0L) {
                    format.put("approxDurationMs", approxDurationMs)
                }
                if (codecs.vcodec == "none") {
                    val sampleRate = source.optString("audioSampleRate").toIntOrNull()
                        ?: source.optInt("audioSampleRate", 0).takeIf { it > 0 }
                    if (sampleRate != null && sampleRate > 0) format.put("asr", sampleRate)
                }
                val label = source.optString("qualityLabel")
                if (label.isNotBlank()) format.put("format_note", label)

                val contentLength = source.optString("contentLength").toLongOrNull()
                    ?: source.optLong("contentLength", 0L).takeIf { it > 0L }
                if (contentLength != null && contentLength > 0L) {
                    format.put("filesize", contentLength)
                } else if (approxDurationMs != null && approxDurationMs > 0L && bitrate > 0L) {
                    format.put("filesize_approx", approxDurationMs * bitrate / 8000.0)
                }
                result.put(format)
            }
        }
        return result
    }

    private data class CodecInfo(val ext: String, val vcodec: String, val acodec: String)

    private fun parseMime(mime: String): CodecInfo {
        val ext = mime.substringAfter('/', "mp4").substringBefore(';').trim().ifBlank { "mp4" }
        val codecs = Regex("codecs=\"([^\"]+)\"").find(mime)?.groupValues?.getOrNull(1).orEmpty()
        val parts = codecs.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val video = parts.firstOrNull { part ->
            val lower = part.lowercase()
            lower.startsWith("avc") || lower.startsWith("vp") || lower.startsWith("av01") ||
                lower.startsWith("hev") || lower.startsWith("hvc") || lower.startsWith("dvh") ||
                lower.startsWith("mp4v")
        }
        val audio = parts.firstOrNull { part ->
            val lower = part.lowercase()
            lower.startsWith("mp4a") || lower.startsWith("opus") || lower.startsWith("vorbis") ||
                lower.startsWith("ac-3") || lower.startsWith("ec-3")
        }
        val hasVideo = mime.startsWith("video/")
        val hasAudio = mime.startsWith("audio/") || (hasVideo && audio != null)
        return CodecInfo(
            ext = ext,
            vcodec = if (hasVideo) video ?: parts.firstOrNull() ?: "avc1" else "none",
            acodec = if (hasAudio) audio ?: parts.lastOrNull() ?: "mp4a" else "none"
        )
    }

    private fun buildCaptions(response: JSONObject): Pair<JSONObject, JSONObject> {
        val manual = JSONObject()
        val automatic = JSONObject()
        val tracks = response.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks") ?: return manual to automatic
        for (index in 0 until tracks.length()) {
            val track = tracks.optJSONObject(index) ?: continue
            val rawLanguage = track.optString("languageCode").trim().lowercase()
            val language = when {
                rawLanguage.startsWith("ar") -> "ar"
                rawLanguage.startsWith("en") -> "en"
                else -> continue
            }
            val baseUrl = track.optString("baseUrl").takeIf { it.isNotBlank() } ?: continue
            val srtUrl = if (Regex("[?&]fmt=").containsMatchIn(baseUrl)) {
                baseUrl.replace(Regex("([?&])fmt=[^&]*")) { match ->
                    match.groupValues[1] + "fmt=srt"
                }
            } else {
                baseUrl + (if ('?' in baseUrl) "&" else "?") + "fmt=srt"
            }
            val name = track.optJSONObject("name")
                ?.optJSONArray("runs")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.takeIf { it.isNotBlank() } ?: language
            val target = if (track.optString("kind").equals("asr", ignoreCase = true)) {
                automatic
            } else {
                manual
            }
            val list = target.optJSONArray(language) ?: JSONArray().also { target.put(language, it) }
            list.put(
                JSONObject()
                    .put("ext", "srt")
                    .put("url", srtUrl)
                    .put("name", name)
            )
        }
        return manual to automatic
    }

    private fun keys(obj: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = obj.keys()
        while (iterator.hasNext()) result.add(iterator.next())
        return result
    }

    internal fun unavailableError(state: String, reason: String): YouTubeUnavailableException? {
        if ((state == "ERROR" || state == "UNPLAYABLE") && isUnavailableReason(reason)) {
            return YouTubeUnavailableException(unavailableMessage(reason))
        }
        return null
    }

    private fun isUnavailableReason(reason: String): Boolean {
        val lower = reason.lowercase()
        val english = listOf(
            "unavailable",
            "not available",
            "private video",
            "video is private",
            "has been removed",
            "was removed",
            "does not exist",
            "no longer available",
            "copyright",
            "not made this video available",
            "not available in your country",
            "not available in your region",
            "members-only",
            "members only"
        )
        if (english.any { lower.contains(it) }) return true
        val arabic = listOf(
            "غير متوفّر",
            "غير متوفر",
            "غير متاح",
            "هذا الفيديو غير",
            "تم حذف",
            "خاص"
        )
        return arabic.any { reason.contains(it) }
    }

    private fun unavailableMessage(reason: String): String {
        val lower = reason.lowercase()
        return when {
            lower.contains("country") || lower.contains("region") ||
                reason.contains("بلدك") || reason.contains("منطقتك") ->
                "This video is not available in your region."

            lower.contains("private") || reason.contains("خاص") ->
                "This video is private."

            else -> "This video is unavailable."
        }
    }
}
