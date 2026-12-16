@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.hamzah.blaze.playback

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.hamzah.blaze.MainActivity
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlin.math.log10

class PlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    private var enhancer: LoudnessEnhancer? = null
    private var volumePercent = 100

    override fun onCreate() {
        super.onCreate()
        volumePercent = PlaybackBridge.loadVolume(this)

        // Prefer the device's hardware decoder, then fall back to the bundled
        // software FFmpeg/dav1d decoders. Older phones (for example Huawei on
        // Android 9) have no AV1 decoder at all, which used to play only audio
        // over a black screen. Decoder fallback also handles streams a broken
        // hardware decoder refuses.
        val renderersFactory = NextRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        player = exoPlayer
        session = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(sessionActivity)
            .build()
        PlaybackBridge.attach(::setVolumePercent)

        exoPlayer.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                attachEnhancer(audioSessionId)
            }
        })
        attachEnhancer(exoPlayer.audioSessionId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return session
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = player
        if (current == null || !current.playWhenReady || current.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        PlaybackBridge.detach()
        enhancer?.release()
        enhancer = null
        session?.release()
        session = null
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun setVolumePercent(percent: Int) {
        volumePercent = percent.coerceIn(0, 500)
        val current = player ?: return
        current.volume = if (volumePercent == 0) 0f else 1f
        applyBoost()
    }

    private fun attachEnhancer(audioSessionId: Int) {
        enhancer?.release()
        enhancer = null
        if (audioSessionId == 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        runCatching {
            LoudnessEnhancer(audioSessionId).also {
                enhancer = it
                applyBoost()
            }
        }
    }

    private fun applyBoost() {
        val effect = enhancer ?: return
        val gain = if (volumePercent <= 100) {
            0
        } else {
            (2000.0 * log10(volumePercent / 100.0)).toInt().coerceIn(0, 2000)
        }
        runCatching {
            effect.setTargetGain(gain)
            effect.enabled = gain > 0
        }
    }
}
