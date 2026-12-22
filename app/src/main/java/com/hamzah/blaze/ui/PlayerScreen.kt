@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.hamzah.blaze.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.media.MediaMetadataRetriever
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.TextureView
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.provider.Settings
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.hamzah.blaze.R
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.i18n.trf
import com.hamzah.blaze.playback.CaptionPrefs
import com.hamzah.blaze.playback.PlaybackBridge
import com.hamzah.blaze.util.AmbientBackdrop
import com.hamzah.blaze.util.AmbientFrameSampler
import com.hamzah.blaze.util.AmbientImages
import com.hamzah.blaze.util.AmbientMode
import com.hamzah.blaze.util.AmbientSnapshot
import com.hamzah.blaze.util.Formatters
import com.hamzah.blaze.util.SubtitleCue
import com.hamzah.blaze.util.SubtitleParser
import com.hamzah.blaze.util.sampleAsync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class SeekFeedback(
    val id: Long,
    val forward: Boolean,
    val seconds: Int,
    val x: Float,
    val y: Float
)

@Composable
fun PlayerScreen(
    controller: MediaController?,
    mediaFile: File,
    captionsFile: File?,
    title: String,
    mediaType: MediaType,
    thumbnailFile: File?,
    thumbnailUrl: String?,
    isInPip: Boolean,
    onBack: () -> Unit,
    onEnterPip: () -> Unit
) {
    if (mediaType == MediaType.AUDIO) {
        AudioPlayerScreen(
            controller = controller,
            mediaFile = mediaFile,
            captionsFile = captionsFile,
            title = title,
            thumbnailModel = thumbnailFile ?: thumbnailUrl,
            thumbnailFile = thumbnailFile,
            isInPip = isInPip,
            onBack = onBack,
            onEnterPip = onEnterPip
        )
        return
    }

    val context = LocalContext.current
    val ambientEnabled = AmbientMode.isEnabled(context)
    val audioManager = remember { context.getSystemService(AudioManager::class.java) }
    val systemMax = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    fun systemPercent(): Int {
        if (systemMax <= 0) return 0
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current * 100f / systemMax).roundToInt().coerceIn(0, 100)
    }

    var isPlaying by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var captionsOn by remember(captionsFile) { mutableStateOf(captionsFile != null) }
    var volumeOpen by remember { mutableStateOf(false) }
    var volume by remember { mutableFloatStateOf(systemPercent().toFloat()) }
    var dragPosition by remember { mutableStateOf<Long?>(null) }
    var playerSize by remember { mutableStateOf(IntSize.Zero) }
    var captionContainerSize by remember { mutableStateOf(IntSize.Zero) }
    var seekFeedback by remember { mutableStateOf<SeekFeedback?>(null) }
    var seekRunForward by remember { mutableStateOf<Boolean?>(null) }
    var seekRunTarget by remember { mutableLongStateOf(-1L) }
    var seekRunAt by remember { mutableLongStateOf(0L) }
    var seekRunSeconds by remember { mutableIntStateOf(0) }
    var seekEventId by remember { mutableLongStateOf(0L) }
    var speedBoost by remember { mutableStateOf(false) }
    var suppressSystemObserver by remember { mutableStateOf(false) }
    var captionSize by remember { mutableFloatStateOf(CaptionPrefs.size(context)) }
    var captionX by remember { mutableFloatStateOf(CaptionPrefs.x(context)) }
    var captionY by remember { mutableFloatStateOf(CaptionPrefs.y(context)) }
    var videoScale by remember { mutableFloatStateOf(1f) }
    var videoOffset by remember { mutableStateOf(Offset.Zero) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var ambientSnapshot by remember(mediaFile.absolutePath) { mutableStateOf<AmbientSnapshot?>(null) }

    LaunchedEffect(controller, mediaFile.absolutePath, ambientEnabled, isInPip) {
        if (!ambientEnabled || isInPip) return@LaunchedEffect
        withContext(Dispatchers.IO) { AmbientImages.load(thumbnailFile) }?.let { initial ->
            if (ambientSnapshot == null) ambientSnapshot = initial
        }
        val sampler = AmbientFrameSampler(mediaFile)
        try {
            var lastSampledMs = -1L
            var lastFailedMs = -1L
            while (isActive) {
                val active = controller
                val positionMs = active?.currentPosition?.coerceAtLeast(0L) ?: 0L
                val playing = active?.isPlaying == true
                val gap = if (playing) 1800L else 1200L
                val due = lastSampledMs < 0L || abs(positionMs - lastSampledMs) >= gap
                if (due && abs(positionMs - lastFailedMs) > 800L) {
                    val sampled = sampler.sampleAsync(positionMs)
                    if (sampled != null) {
                        ambientSnapshot = sampled
                        lastSampledMs = positionMs
                    } else {
                        lastFailedMs = positionMs
                    }
                }
                delay(if (playing) 250 else 450)
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { sampler.close() }
        }
    }

    val cues by produceState<List<SubtitleCue>>(
        initialValue = emptyList(),
        captionsFile?.absolutePath,
        captionsFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) { SubtitleParser.parse(captionsFile) }
    }
    val currentCue = remember(position, cues) {
        cues.lastOrNull { position >= it.startMs && position < it.endMs }
    }

    LaunchedEffect(controller) {
        val active = controller ?: return@LaunchedEffect
        while (true) {
            isPlaying = active.isPlaying
            position = active.currentPosition.coerceAtLeast(0L)
            val currentDuration = active.duration
            duration = if (currentDuration > 0L) currentDuration else 0L
            delay(250)
        }
    }

    DisposableEffect(audioManager) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (!suppressSystemObserver && volume <= 100f) {
                    val current = systemPercent()
                    if (abs(current - volume) >= 1f) {
                        volume = current.toFloat()
                    }
                }
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI,
                true,
                observer
            )
        }
        onDispose {
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
    }

    LaunchedEffect(volume) {
        suppressSystemObserver = true
        try {
            val percent = volume.roundToInt().coerceIn(0, 500)
            if (systemMax > 0) {
                val target = if (percent <= 100) {
                    (percent / 100f * systemMax).roundToInt().coerceIn(0, systemMax)
                } else {
                    systemMax
                }
                if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) != target) {
                    runCatching {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    }
                }
            }
            PlaybackBridge.setVolumePercent(context, percent)
            delay(180)
        } finally {
            suppressSystemObserver = false
        }
    }

    LaunchedEffect(captionSize, captionX, captionY) {
        delay(120)
        CaptionPrefs.save(context, captionSize, captionX, captionY)
    }

    LaunchedEffect(mediaFile.absolutePath) {
        videoScale = 1f
        videoOffset = Offset.Zero
        playerView?.apply {
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
        }
    }

    LaunchedEffect(playerSize) {
        if (playerSize.width > 0 && playerSize.height > 0) {
            val maxX = (videoScale - 1f) * playerSize.width / 2f
            val maxY = (videoScale - 1f) * playerSize.height / 2f
            val clamped = Offset(
                videoOffset.x.coerceIn(-maxX, maxX),
                videoOffset.y.coerceIn(-maxY, maxY)
            )
            if (clamped != videoOffset) {
                videoOffset = clamped
                playerView?.apply {
                    translationX = clamped.x
                    translationY = clamped.y
                }
            }
        }
    }

    LaunchedEffect(seekFeedback?.id) {
        val activeFeedback = seekFeedback ?: return@LaunchedEffect
        delay(900)
        if (seekFeedback?.id == activeFeedback.id) {
            seekFeedback = null
        }
    }

    LaunchedEffect(showControls, isPlaying, volumeOpen, dragPosition) {
        if (
            showControls &&
            isPlaying &&
            !volumeOpen &&
            dragPosition == null
        ) {
            delay(4500)
            showControls = false
        }
    }

    val thumbnailModel = thumbnailFile ?: thumbnailUrl
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 120.dp.toPx() }

    val tapAction = rememberUpdatedState<() -> Unit> {
        showControls = !showControls
    }
    val seekAction = rememberUpdatedState<(Boolean, Float, Float) -> Unit> { forward, x, y ->
        val active = controller
        if (active != null) {
            val now = SystemClock.uptimeMillis()
            val max = active.duration.coerceAtLeast(0L)
            val recent = seekRunAt > 0L && now - seekRunAt <= 1_100L && seekRunTarget >= 0L
            val base = if (recent) seekRunTarget else active.currentPosition.coerceAtLeast(0L)
            val sameDirection = recent && seekRunForward == forward
            val seconds = if (sameDirection) seekRunSeconds + 10 else 10
            val delta = if (forward) 10_000L else -10_000L
            val target = (base + delta).coerceIn(0L, max)
            seekRunForward = forward
            seekRunTarget = target
            seekRunAt = now
            seekRunSeconds = seconds
            active.seekTo(target)
            position = target
            seekEventId += 1L
            seekFeedback = SeekFeedback(
                id = seekEventId,
                forward = forward,
                seconds = seconds,
                x = x,
                y = y
            )
        }
    }
    val boostStart = rememberUpdatedState<() -> Unit> {
        val active = controller
        if (active != null) {
            speedBoost = true
            runCatching { active.setPlaybackSpeed(2f) }
        }
    }
    val boostEnd = rememberUpdatedState<() -> Unit> {
        val active = controller
        if (active != null) {
            runCatching { active.setPlaybackSpeed(1f) }
        }
        speedBoost = false
    }
    val backAction = rememberUpdatedState<() -> Unit> { onBack() }

    val touchSlop = remember {
        android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    }
    val doubleTapTimeout = android.view.ViewConfiguration.getDoubleTapTimeout().toLong()
    val doubleTapSlop = android.view.ViewConfiguration.get(context).scaledDoubleTapSlop.toFloat()
    val gestureHandler = remember { Handler(Looper.getMainLooper()) }

    val touchListener = remember {
        object : android.view.View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var downTime = 0L
            private var longPress = false
            private var moved = false
            private var lastTapTime = 0L
            private var lastTapX = 0f
            private var lastTapY = 0f
            private var secondTapCandidate = false
            private var activeView: View? = null
            private var pinching = false
            private var hadPinch = false
            private var pinchStartDistance = 1f
            private var pinchStartScale = 1f
            private var pinchStartOffset = Offset.Zero
            private var pinchStartMid = Offset.Zero
            private var pinchStartCenter = Offset.Zero

            private fun screenPoint(v: View, localX: Float, localY: Float): Offset {
                val cx = v.width / 2f
                val cy = v.height / 2f
                return Offset(
                    cx + (localX - cx) * v.scaleX + v.translationX,
                    cy + (localY - cy) * v.scaleY + v.translationY
                )
            }

            private fun pointerScreenPoints(v: View, event: MotionEvent): Pair<Offset, Offset> {
                return Pair(
                    screenPoint(v, event.getX(0), event.getY(0)),
                    screenPoint(v, event.getX(1), event.getY(1))
                )
            }

            private fun pointerDistance(v: View, event: MotionEvent): Float {
                if (event.pointerCount < 2) return 1f
                val (first, second) = pointerScreenPoints(v, event)
                return hypot(
                    (second.x - first.x).toDouble(),
                    (second.y - first.y).toDouble()
                ).toFloat().coerceAtLeast(1f)
            }

            private fun pointerMidpoint(v: View, event: MotionEvent): Offset {
                val (first, second) = pointerScreenPoints(v, event)
                return (first + second) / 2f
            }

            private fun beginPinch(v: View, event: MotionEvent) {
                gestureHandler.removeCallbacks(longPressRunnable)
                gestureHandler.removeCallbacks(singleTapRunnable)
                if (longPress) {
                    boostEnd.value()
                    longPress = false
                }
                secondTapCandidate = false
                lastTapTime = 0L
                moved = true
                pinching = true
                hadPinch = true
                pinchStartDistance = pointerDistance(v, event)
                pinchStartScale = videoScale
                pinchStartOffset = videoOffset
                pinchStartMid = pointerMidpoint(v, event)
                pinchStartCenter = Offset(v.width / 2f, v.height / 2f)
            }

            private fun updatePinch(v: View, event: MotionEvent) {
                val ratio = (pointerDistance(v, event) / pinchStartDistance).coerceIn(0.2f, 5f)
                val newScale = (pinchStartScale * ratio).coerceIn(1f, 3f)
                val startFocus = pinchStartMid - pinchStartCenter - pinchStartOffset
                val currentMid = pointerMidpoint(v, event)
                val rawOffset = currentMid - pinchStartCenter -
                    startFocus * (newScale / pinchStartScale)
                val maxX = (newScale - 1f) * v.width / 2f
                val maxY = (newScale - 1f) * v.height / 2f
                val newOffset = Offset(
                    rawOffset.x.coerceIn(-maxX, maxX),
                    rawOffset.y.coerceIn(-maxY, maxY)
                )
                videoScale = newScale
                videoOffset = newOffset
                v.scaleX = newScale
                v.scaleY = newScale
                v.translationX = newOffset.x
                v.translationY = newOffset.y
            }

            private val singleTapRunnable = Runnable {
                secondTapCandidate = false
                lastTapTime = 0L
                tapAction.value()
            }

            private val longPressRunnable = Runnable {
                if (moved || longPress) return@Runnable
                longPress = true
                secondTapCandidate = false
                lastTapTime = 0L
                gestureHandler.removeCallbacks(singleTapRunnable)
                activeView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                boostStart.value()
            }

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                activeView = v
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        downTime = event.eventTime
                        longPress = false
                        moved = false
                        pinching = false
                        hadPinch = false
                        val now = event.eventTime
                        val isSecondTap = lastTapTime != 0L &&
                            now - lastTapTime in 0..doubleTapTimeout &&
                            abs(event.x - lastTapX) <= doubleTapSlop &&
                            abs(event.y - lastTapY) <= doubleTapSlop
                        if (isSecondTap) {
                            gestureHandler.removeCallbacks(singleTapRunnable)
                            secondTapCandidate = true
                        } else {
                            secondTapCandidate = false
                        }
                        gestureHandler.postDelayed(longPressRunnable, 420L)
                    }

                    MotionEvent.ACTION_POINTER_DOWN -> {
                        if (event.pointerCount >= 2) {
                            beginPinch(v, event)
                        }
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (pinching) {
                            if (event.pointerCount >= 2) {
                                updatePinch(v, event)
                            }
                        } else if (!hadPinch && (abs(event.x - downX) > touchSlop ||
                                abs(event.y - downY) > touchSlop)
                        ) {
                            moved = true
                            gestureHandler.removeCallbacks(longPressRunnable)
                            if (secondTapCandidate) {
                                secondTapCandidate = false
                                lastTapTime = 0L
                            }
                        }
                    }

                    MotionEvent.ACTION_POINTER_UP -> {
                        if (pinching) {
                            pinching = false
                        }
                    }

                    MotionEvent.ACTION_UP -> {
                        gestureHandler.removeCallbacks(longPressRunnable)
                        if (hadPinch) {
                            hadPinch = false
                            pinching = false
                            longPress = false
                            secondTapCandidate = false
                            lastTapTime = 0L
                            moved = false
                        } else if (longPress) {
                            boostEnd.value()
                            longPress = false
                            secondTapCandidate = false
                            lastTapTime = 0L
                        } else {
                            val dx = event.x - downX
                            val dy = event.y - downY
                            if (
                                dy > swipeThreshold &&
                                abs(dy) > abs(dx)
                            ) {
                                gestureHandler.removeCallbacks(singleTapRunnable)
                                secondTapCandidate = false
                                lastTapTime = 0L
                                backAction.value()
                            } else if (!moved && event.eventTime - downTime < 350L) {
                                if (secondTapCandidate) {
                                    secondTapCandidate = false
                                    lastTapTime = 0L
                                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    val tapPoint = screenPoint(v, event.x, event.y)
                                    seekAction.value(
                                        tapPoint.x > v.width / 2f,
                                        tapPoint.x,
                                        tapPoint.y
                                    )
                                } else {
                                    lastTapTime = event.eventTime
                                    lastTapX = event.x
                                    lastTapY = event.y
                                    gestureHandler.removeCallbacks(singleTapRunnable)
                                    val elapsed = SystemClock.uptimeMillis() - event.eventTime
                                    gestureHandler.postDelayed(
                                        singleTapRunnable,
                                        (doubleTapTimeout - elapsed).coerceAtLeast(0L)
                                    )
                                }
                            } else {
                                secondTapCandidate = false
                                lastTapTime = 0L
                            }
                        }
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        gestureHandler.removeCallbacks(longPressRunnable)
                        if (longPress) {
                            boostEnd.value()
                            longPress = false
                        }
                        pinching = false
                        hadPinch = false
                        secondTapCandidate = false
                        lastTapTime = 0L
                    }
                }
                return true
            }
        }
    }

    DisposableEffect(controller) {
        onDispose {
            runCatching { controller?.setPlaybackSpeed(1f) }
            speedBoost = false
        }
    }
    DisposableEffect(touchListener) {
        onDispose {
            gestureHandler.removeCallbacksAndMessages(null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { playerSize = it }
    ) {
        AmbientBackdrop(
            snapshot = ambientSnapshot,
            palette = ambientSnapshot?.palette
                ?: listOf(Color(0xFF3A3A3D), Color(0xFF232327)),
            enabled = ambientEnabled,
            modifier = Modifier.fillMaxSize()
        )
        when (mediaType) {
            MediaType.VIDEO -> {
                if (controller != null) {
                    AndroidView(
                        factory = { viewContext ->
                            val view = LayoutInflater.from(viewContext)
                                .inflate(R.layout.view_player, null) as PlayerView
                            view.apply {
                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                setKeepContentOnPlayerReset(false)
                                setShutterBackgroundColor(AndroidColor.TRANSPARENT)
                                setBackgroundColor(AndroidColor.TRANSPARENT)
                                setPlayer(controller)
                                isClickable = true
                                isFocusable = true
                                setOnTouchListener(touchListener)
                                scaleX = videoScale
                                scaleY = videoScale
                                translationX = videoOffset.x
                                translationY = videoOffset.y
                                subtitleView?.visibility = View.GONE
                                playerView = view
                            }
                        },
                        update = { view ->
                            view.player = controller
                            view.isClickable = true
                            view.setOnTouchListener(touchListener)
                            view.scaleX = videoScale
                            view.scaleY = videoScale
                            view.translationX = videoOffset.x
                            view.translationY = videoOffset.y
                            view.subtitleView?.visibility = View.GONE
                            playerView = view
                        },
                        onRelease = {
                            it.player = null
                            if (playerView === it) playerView = null
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            MediaType.AUDIO, MediaType.IMAGE -> Unit
        }

        if (controller == null) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (captionsOn && currentCue != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .onSizeChanged { captionContainerSize = it }
            ) {
                InteractiveCaption(
                    text = currentCue.text,
                    fontSize = captionSize,
                    x = captionX,
                    y = captionY,
                    containerSize = if (
                        captionContainerSize.width > 0 && captionContainerSize.height > 0
                    ) {
                        captionContainerSize
                    } else {
                        playerSize
                    },
                    onTransform = { newSize, newX, newY ->
                        captionSize = newSize
                        captionX = newX
                        captionY = newY
                    },
                    onTap = { showControls = !showControls }
                )
            }
        }

        val activeSeek = seekFeedback
        if (!isInPip && activeSeek != null) {
            key(activeSeek.id) {
                SeekRippleOverlay(
                    seek = activeSeek,
                    playerSize = playerSize,
                    modifier = Modifier.zIndex(2.5f)
                )
            }
        }

        SpeedBoostOverlay(
            visible = speedBoost && !isInPip,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(3.5f)
        )

        AnimatedVisibility(
            modifier = Modifier.zIndex(3f),
            visible = showControls && !isInPip,
            enter = fadeIn(animationSpec = tween(240, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(200))
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = tr("Back"),
                            tint = Color.White
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (mediaType == MediaType.VIDEO) {
                            Text(
                                tr("Video"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Spacer(Modifier.width(48.dp))
                }

                if (controller != null) {
                    IconButton(
                        onClick = {
                            if (controller.isPlaying) controller.pause() else controller.play()
                            showControls = true
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(74.dp)
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                            ),
                            contentDescription = if (isPlaying) tr("Pause") else tr("Play"),
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    AnimatedVisibility(
                        visible = volumeOpen,
                        enter = fadeIn(tween(200, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(160, easing = FastOutSlowInEasing))
                    ) {
                        Column {
                            VolumePanel(
                                volume = volume,
                                onVolume = { volume = it.coerceIn(0f, 500f) },
                                onClose = { volumeOpen = false }
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    val max = duration.coerceAtLeast(1L)
                    val sliderValue = (dragPosition ?: position).coerceIn(0L, max)
                    PlayerSlider(
                        value = sliderValue.toFloat(),
                        onValueChange = { dragPosition = it.toLong() },
                        onValueChangeFinished = {
                            dragPosition?.let { controller?.seekTo(it) }
                            dragPosition = null
                            showControls = true
                        },
                        valueRange = 0f..max.toFloat(),
                        enabled = controller != null && duration > 0
                    )

                    Text(
                        "${Formatters.duration(sliderValue / 1000L)} / ${Formatters.duration(duration / 1000L)}",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (captionsFile != null) {
                            TextButton(
                                onClick = {
                                    captionsOn = !captionsOn
                                    showControls = true
                                }
                            ) {
                                Text(
                                    "CC",
                                    color = if (captionsOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        if (mediaType == MediaType.VIDEO) {
                            TextButton(onClick = onEnterPip) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_pip),
                                    contentDescription = tr("Picture in picture"),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                volumeOpen = !volumeOpen
                            }
                        ) {
                            Text(
                                "${volume.toInt()}%",
                                color = if (volumeOpen || volume > 100f) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White
                                },
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekRippleOverlay(
    seek: SeekFeedback,
    playerSize: IntSize,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val boxSize = with(density) { 124.dp.toPx() }
    val half = boxSize / 2f
    val cx = seek.x.coerceIn(half, (playerSize.width - half).coerceAtLeast(half))
    val cy = seek.y.coerceIn(half, (playerSize.height - half).coerceAtLeast(half))

    val pop = remember { Animatable(0f) }
    val fade = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        fade.animateTo(1f, tween(90))
        pop.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 520f))
    }
    LaunchedEffect(Unit) {
        ripple.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .offset { IntOffset((cx - half).roundToInt(), (cy - half).roundToInt()) }
                .size(124.dp)
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val t = ripple.value
                val startRadius = size.minDimension * 0.34f
                val maxRadius = size.minDimension * 0.50f
                val radius = startRadius + (maxRadius - startRadius) * t
                drawCircle(
                    color = Color.White.copy(alpha = 0.30f * (1f - t)),
                    radius = radius,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                val second = ((t - 0.16f) / 0.84f).coerceIn(0f, 1f)
                if (t > 0.16f) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.18f * (1f - second)),
                        radius = startRadius + (maxRadius - startRadius) * second,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val scale = 0.74f + 0.26f * pop.value
                        scaleX = scale
                        scaleY = scale
                        alpha = fade.value
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.20f))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.size(width = 30.dp, height = 24.dp)) {
                        val direction = if (seek.forward) 1f else -1f
                        val width = size.width
                        val height = size.height
                        val stroke = 3.2.dp.toPx()
                        val halfChevronWidth = width * 0.11f
                        val halfChevronHeight = height * 0.26f
                        val spacing = width * 0.28f
                        val shift = width * 0.08f * (1f - pop.value)
                        withTransform({
                            scale(scaleX = direction, scaleY = 1f, pivot = center)
                        }) {
                            fun chevron(centerX: Float) {
                                val path = Path()
                                path.moveTo(centerX - halfChevronWidth, height / 2f - halfChevronHeight)
                                path.lineTo(centerX + halfChevronWidth, height / 2f)
                                path.lineTo(centerX - halfChevronWidth, height / 2f + halfChevronHeight)
                                drawPath(
                                    path = path,
                                    color = Color.White,
                                    style = Stroke(
                                        width = stroke,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                            chevron(width * 0.5f - spacing / 2f + shift)
                            chevron(width * 0.5f + spacing / 2f + shift)
                        }
                    }
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    text = trf("%d seconds", seek.seconds),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.72f),
                            offset = Offset(0f, 1f),
                            blurRadius = 7f
                        )
                    )
                )
            }
        }
    }
}

@Composable
private fun SpeedBoostOverlay(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(180, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(150, easing = FastOutSlowInEasing))
    ) {
        Box(
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
                .padding(top = 14.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.66f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Canvas(Modifier.size(width = 14.dp, height = 11.dp)) {
                    val width = size.width
                    val height = size.height
                    val triangleWidth = width * 0.42f
                    fun triangle(startX: Float) {
                        val path = Path()
                        path.moveTo(startX, 0f)
                        path.lineTo(startX + triangleWidth, height / 2f)
                        path.lineTo(startX, height)
                        path.close()
                        drawPath(path, Color.White)
                    }
                    triangle(0f)
                    triangle(width * 0.52f)
                }
                Text(
                    "2x",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private data class CaptionTransformSnapshot(
    val fontSize: Float,
    val x: Float,
    val y: Float,
    val containerSize: IntSize,
    val bubbleSize: IntSize
)

@Composable
private fun InteractiveCaption(
    text: String,
    fontSize: Float,
    x: Float,
    y: Float,
    containerSize: IntSize,
    onTransform: (Float, Float, Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
    var previewZoom by remember { mutableFloatStateOf(1f) }
    var previewPan by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val shape = RoundedCornerShape(16.dp)
    val dragSlop = with(density) { 6.dp.toPx() }
    val maxWidth = with(density) {
        if (containerSize.width > 0) {
            (containerSize.width - 32.dp.toPx()).coerceAtLeast(80.dp.toPx()).toDp()
        } else {
            760.dp
        }
    }.coerceAtMost(760.dp)
    val margin = with(density) { 8.dp.toPx() }
    val placed = if (
        bubbleSize.width > 0 &&
        bubbleSize.height > 0 &&
        containerSize.width > 0 &&
        containerSize.height > 0
    ) {
        val bw = bubbleSize.width.toFloat()
        val bh = bubbleSize.height.toFloat()
        val cw = containerSize.width.toFloat()
        val ch = containerSize.height.toFloat()
        val minCx = (bw / 2f + margin).coerceAtMost(cw / 2f)
        val maxCx = (cw - bw / 2f - margin).coerceAtLeast(cw / 2f)
        val minCy = (bh / 2f + margin).coerceAtMost(ch / 2f)
        val maxCy = (ch - bh / 2f - margin).coerceAtLeast(ch / 2f)
        val cx = (x * cw).coerceIn(minCx, maxCx)
        val cy = (y * ch).coerceIn(minCy, maxCy)
        Offset(cx - bw / 2f, cy - bh / 2f)
    } else {
        Offset.Zero
    }

    val latest = rememberUpdatedState(
        CaptionTransformSnapshot(
            fontSize = fontSize,
            x = x,
            y = y,
            containerSize = containerSize,
            bubbleSize = bubbleSize
        )
    )
    val transformCallback = rememberUpdatedState(onTransform)
    val tapCallback = rememberUpdatedState(onTap)

    Box(modifier = modifier.fillMaxSize()) {
        Text(
            text = text,
            color = Color.White,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.28f).sp,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .onSizeChanged { bubbleSize = it }
                .offset { IntOffset(placed.x.roundToInt(), placed.y.roundToInt()) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var previousPositions = mapOf(down.id.value to down.position)
                        var gestureStart: CaptionTransformSnapshot? = latest.value
                        var totalZoom = 1f
                        var totalPan = Offset.Zero
                        var moved = false
                        var pinchStarted = false
                        var finished = false

                        fun updatePreview() {
                            val startSize = gestureStart?.fontSize ?: return
                            previewZoom = (
                                (startSize * totalZoom).coerceIn(
                                    CaptionPrefs.MIN_SIZE,
                                    CaptionPrefs.MAX_SIZE
                                ) / startSize
                            )
                            previewPan = totalPan
                        }

                        fun finishGesture() {
                            if (finished) return
                            finished = true
                            val start = gestureStart
                            if (start == null) return
                            if (!moved && !pinchStarted) {
                                previewZoom = 1f
                                previewPan = Offset.Zero
                                tapCallback.value()
                                return
                            }
                            val snap = latest.value
                            val cw = snap.containerSize.width.coerceAtLeast(1).toFloat()
                            val ch = snap.containerSize.height.coerceAtLeast(1).toFloat()
                            val bw = snap.bubbleSize.width.coerceAtLeast(1).toFloat()
                            val bh = snap.bubbleSize.height.coerceAtLeast(1).toFloat()
                            val newSize = (start.fontSize * totalZoom).coerceIn(
                                CaptionPrefs.MIN_SIZE,
                                CaptionPrefs.MAX_SIZE
                            )
                            val appliedZoom = newSize / start.fontSize
                            val startMinCx = (bw / 2f + margin).coerceAtMost(cw / 2f)
                            val startMaxCx = (cw - bw / 2f - margin).coerceAtLeast(cw / 2f)
                            val startMinCy = (bh / 2f + margin).coerceAtMost(ch / 2f)
                            val startMaxCy = (ch - bh / 2f - margin).coerceAtLeast(ch / 2f)
                            val startCx = (start.x * cw).coerceIn(startMinCx, startMaxCx)
                            val startCy = (start.y * ch).coerceIn(startMinCy, startMaxCy)
                            val targetCx = startCx + totalPan.x
                            val targetCy = startCy + totalPan.y
                            val estimatedW = (bw * appliedZoom).coerceAtMost(cw)
                            val estimatedH = (bh * appliedZoom).coerceAtMost(ch)
                            val minNx = ((estimatedW / 2f + margin) / cw).coerceAtMost(0.5f)
                            val maxNx = 1f - minNx
                            val minNy = ((estimatedH / 2f + margin) / ch).coerceAtMost(0.5f)
                            val maxNy = 1f - minNy
                            val newX = (targetCx / cw).coerceIn(minNx, maxNx)
                            val newY = (targetCy / ch).coerceIn(minNy, maxNy)
                            transformCallback.value(newSize, newX, newY)
                            previewZoom = 1f
                            previewPan = Offset.Zero
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                finishGesture()
                                break
                            }
                            val currentPositions = pressed.associate { it.id.value to it.position }
                            if (!finished) {
                                if (pressed.size >= 2) {
                                    pinchStarted = true
                                    moved = true
                                    if (currentPositions.keys == previousPositions.keys) {
                                        val ids = currentPositions.keys.toList()
                                        val prevFirst = previousPositions[ids[0]] ?: Offset.Zero
                                        val prevSecond = previousPositions[ids[1]] ?: Offset.Zero
                                        val currFirst = currentPositions[ids[0]] ?: Offset.Zero
                                        val currSecond = currentPositions[ids[1]] ?: Offset.Zero
                                        val prevVector = prevSecond - prevFirst
                                        val currVector = currSecond - currFirst
                                        val prevDistance = hypot(
                                            prevVector.x.toDouble(),
                                            prevVector.y.toDouble()
                                        ).toFloat()
                                        val currDistance = hypot(
                                            currVector.x.toDouble(),
                                            currVector.y.toDouble()
                                        ).toFloat()
                                        val zoomDelta = if (
                                            prevDistance > 1f && currDistance > 1f
                                        ) {
                                            (currDistance / prevDistance).coerceIn(0.5f, 2f)
                                        } else {
                                            1f
                                        }
                                        totalZoom = (totalZoom * zoomDelta).coerceIn(0.2f, 4f)
                                        totalPan += ((currFirst - prevFirst) +
                                            (currSecond - prevSecond)) / 2f
                                        updatePreview()
                                    }
                                } else {
                                    val only = pressed.first()
                                    val previous = previousPositions[only.id.value]
                                    if (previous != null) {
                                        totalPan += only.position - previous
                                        if (pinchStarted || totalPan.getDistance() > dragSlop) {
                                            moved = true
                                            updatePreview()
                                        }
                                    }
                                }
                            }
                            previousPositions = currentPositions
                        }
                    }
                }
                .graphicsLayer {
                    scaleX = previewZoom
                    scaleY = previewZoom
                    translationX = previewPan.x
                    translationY = previewPan.y
                    transformOrigin = TransformOrigin.Center
                }
                .widthIn(max = maxWidth)
                .shadow(8.dp, shape)
                .clip(shape)
                .background(Color.Black.copy(alpha = 0.80f))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun VolumePanel(
    volume: Float,
    onVolume: (Float) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                tr("Volume"),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 44.dp)
            )
            TextButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                Text(tr("Done"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            "${volume.toInt()}%",
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { onVolume(volume - 1f) }) {
                Text("-1", color = MaterialTheme.colorScheme.primary)
            }
            PlayerSlider(
                value = volume,
                onValueChange = onVolume,
                onValueChangeFinished = {},
                valueRange = 0f..500f,
                enabled = true,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { onVolume(volume + 1f) }) {
                Text("+1", color = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            tr("0–100% follows the system volume. 100–500% uses the app loudness boost and may distort."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PlayerSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val sliderState = remember(valueRange) {
        androidx.compose.material3.SliderState(value, 0, valueRange)
    }
    sliderState.value = value
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        modifier = modifier,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            activeTickColor = MaterialTheme.colorScheme.onPrimary,
            inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
            inactiveTrackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
        )
    )
}
