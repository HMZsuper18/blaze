package com.hamzah.blaze.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeEngineTest {
    private val userAgent = "test-agent"

    @Test
    fun parsesAllCommonYouTubeUrlForms() {
        assertEquals("dQw4w9WgXcQ", YouTubeEngine.parseVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeEngine.parseVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", YouTubeEngine.parseVideoId("https://m.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeEngine.parseVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RD"))
        assertEquals("dQw4w9WgXcQ", YouTubeEngine.parseVideoId("https://www.youtube.com/live/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeEngine.parseVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertNull(YouTubeEngine.parseVideoId("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertNull(YouTubeEngine.parseVideoId("https://www.youtube.com/watch?v=bad"))
    }

    @Test
    fun buildsFastProbeAndYtDlpCompatibleInfoFromInnerTubeResponse() {
        val response = JSONObject(
            """
            {
              "playabilityStatus": {"status": "OK"},
              "videoDetails": {
                "videoId": "abcDEF12345",
                "title": "Vertical clip",
                "lengthSeconds": "45",
                "thumbnail": {"thumbnails": [
                  {"url": "https://i.ytimg.com/vi/abcDEF12345/default.jpg"},
                  {"url": "https://i.ytimg.com/vi/abcDEF12345/maxresdefault.jpg"}
                ]}
              },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "url": "https://googlevideo.example/muxed",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "bitrate": 444226,
                    "width": 360,
                    "height": 640,
                    "fps": 30,
                    "qualityLabel": "360p",
                    "approxDurationMs": "45000"
                  }
                ],
                "adaptiveFormats": [
                  {
                    "itag": 160,
                    "url": "https://googlevideo.example/video",
                    "mimeType": "video/mp4; codecs=\"avc1.4D400C\"",
                    "bitrate": 110000,
                    "width": 256,
                    "height": 144,
                    "contentLength": "2058142"
                  },
                  {
                    "itag": 140,
                    "url": "https://googlevideo.example/audio",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 131000,
                    "contentLength": "3449447",
                    "audioSampleRate": "44100"
                  }
                ]
              },
              "captions": {
                "playerCaptionsTracklistRenderer": {
                  "captionTracks": [
                    {
                      "baseUrl": "https://www.youtube.com/api/timedtext?v=abcDEF12345&lang=en&fmt=srv3",
                      "languageCode": "en-US",
                      "name": {"runs": [{"text": "English"}]}
                    },
                    {
                      "baseUrl": "https://www.youtube.com/api/timedtext?v=abcDEF12345&lang=en&fmt=srv3",
                      "languageCode": "en",
                      "kind": "asr",
                      "name": {"runs": [{"text": "English (auto-generated)"}]}
                    },
                    {
                      "baseUrl": "https://www.youtube.com/api/timedtext?v=abcDEF12345&lang=ar&fmt=srv3",
                      "languageCode": "ar",
                      "name": {"runs": [{"text": "Arabic"}]}
                    },
                    {
                      "baseUrl": "https://www.youtube.com/api/timedtext?v=abcDEF12345&lang=fr&fmt=srv3",
                      "languageCode": "fr"
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        val url = "https://www.youtube.com/watch?v=abcDEF12345"
        val built = YouTubeEngine.buildNativeProbe(response, url, userAgent)
        assertNotNull(built)
        val probe = built!!.probe
        assertEquals("Vertical clip", probe.title)
        assertEquals(45L, probe.durationSeconds)
        assertEquals("https://i.ytimg.com/vi/abcDEF12345/maxresdefault.jpg", probe.thumbnail)
        assertEquals(listOf(360, 144), probe.videoHeights)
        assertEquals(listOf(131), probe.audioBitrates)
        assertEquals(setOf("en", "ar"), probe.manualSubtitles)
        assertEquals(setOf("en"), probe.automaticCaptions)
        assertEquals(listOf("ar", "en"), probe.captionLanguages)

        val info = JSONObject(built.infoJson)
        assertEquals("abcDEF12345", info.getString("id"))
        assertEquals("Youtube", info.getString("extractor_key"))
        val formats = info.getJSONArray("formats")
        assertEquals(3, formats.length())
        val muxed = formats.getJSONObject(0)
        assertEquals("avc1.42001E", muxed.getString("vcodec"))
        assertEquals("mp4a.40.2", muxed.getString("acodec"))
        assertEquals("mp4", muxed.getString("ext"))
        assertEquals("test-agent", muxed.getJSONObject("http_headers").getString("User-Agent"))
        assertTrue(muxed.getDouble("filesize_approx") > 0.0)
        val audio = formats.getJSONObject(2)
        assertEquals("none", audio.getString("vcodec"))
        assertEquals("mp4a.40.2", audio.getString("acodec"))
        assertEquals(131.0, audio.getDouble("abr"), 0.01)
        assertEquals(3449447L, audio.getLong("filesize"))

        val captions = info.getJSONObject("subtitles")
        val captionUrl = captions.getJSONArray("en").getJSONObject(0).getString("url")
        assertTrue(captionUrl.endsWith("fmt=srt"))
        assertTrue(info.getJSONObject("automatic_captions").has("en"))
        assertTrue(!captions.has("fr"))
    }

    @Test
    fun unavailableVideoFailsImmediatelyInsteadOfAskingForCookies() {
        val error = YouTubeEngine.unavailableError("ERROR", "هذا الفيديو غير متوفّر.")
        assertNotNull(error)
        assertEquals("This video is unavailable.", error!!.message)

        val region = YouTubeEngine.unavailableError(
            "UNPLAYABLE",
            "The uploader has not made this video available in your country"
        )
        assertNotNull(region)
        assertEquals("This video is not available in your region.", region!!.message)

        // Bot checks and transient player errors are not treated as final;
        // the engine may try the next client or the yt-dlp fallback.
        assertNull(YouTubeEngine.unavailableError("LOGIN_REQUIRED", "Sign in to confirm you're not a bot"))
        assertNull(YouTubeEngine.unavailableError("UNPLAYABLE", "Please reload the page."))
    }
}
