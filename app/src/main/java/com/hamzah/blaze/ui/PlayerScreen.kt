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
import android.provider.Settings
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
    var captionSettingsOpen by remember { mutableStateOf(false) }
    var volume by remember { mutableFloatStateOf(systemPercent().toFloat()) }
    var dragPosition by remember { mutableStateOf<Long?>(null) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var playerSize by remember { mutableStateOf(IntSize.Zero) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var speedBoost by remember { mutableStateOf(false) }
    var suppressSystemObserver by remember { mutableStateOf(false) }
    var captionSize by remember { mutableFloatStateOf(CaptionPrefs.size(context)) }
    var captionPosition by remember { mutableFloatStateOf(CaptionPrefs.position(context)) }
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

    LaunchedEffect(captionSize, captionPosition) {
        delay(80)
        CaptionPrefs.save(context, captionSize, captionPosition)
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            captionSettingsOpen = false
        }
    }

    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(700)
            seekFeedback = null
        }
    }

    LaunchedEffect(showControls, isPlaying, volumeOpen, captionSettingsOpen, dragPosition) {
        if (
            showControls &&
            isPlaying &&
            !volumeOpen &&
            !captionSettingsOpen &&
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
    val seekAction = rememberUpdatedState<(Boolean) -> Unit> { forward ->
        val active = controller
        if (active != null) {
            val delta = if (forward) 10_000L else -10_000L
            val max = active.duration.coerceAtLeast(0L)
            val target = (position + delta).coerceIn(0L, max)
            active.seekTo(target)
            position = target
            seekFeedback = if (forward) "+10s" else "-10s"
            showControls = true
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

    val touchListener = remember {
        object : android.view.View.OnTouchListener {
            private val handler = Handler(Looper.getMainLooper())
            private var downX = 0f
            private var downY = 0f
            private var downTime = 0L
            private var longPress = false
            private var moved = false
            private var lastTapTime = 0L
            private var lastTapX = 0f
            private val longPressRunnable = Runnable {
                longPress = true
                boostStart.value()
            }

            override fun onTouch(v: android.view.View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        downTime = event.eventTime
                        longPress = false
                        moved = false
                        handler.postDelayed(longPressRunnable, 450L)
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (
                            kotlin.math.abs(event.x - downX) > touchSlop ||
                            kotlin.math.abs(event.y - downY) > touchSlop
                        ) {
                            moved = true
                            handler.removeCallbacks(longPressRunnable)
                        }
                    }

                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(longPressRunnable)
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (longPress) {
                            boostEnd.value()
                            longPress = false
                            return true
                        }
                        if (
                            dy > swipeThreshold &&
                            kotlin.math.abs(dy) > kotlin.math.abs(dx)
                        ) {
                            backAction.value()
                            return true
                        }
                        if (!moved && event.eventTime - downTime < 350L) {
                            val now = event.eventTime
                            if (now - lastTapTime < 300L && kotlin.math.abs(event.x - lastTapX) < touchSlop * 2) {
                                seekAction.value(event.x > v.width / 2f)
                                lastTapTime = 0L
                            } else {
                                tapAction.value()
                                lastTapTime = now
                                lastTapX = event.x
                            }
                        }
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longPressRunnable)
                        if (longPress) {
                            boostEnd.value()
                            longPress = false
                        }
                    }
                }
                return true
            }
        }
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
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
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                                setKeepContentOnPlayerReset(false)
                                setShutterBackgroundColor(AndroidColor.TRANSPARENT)
                                setBackgroundColor(AndroidColor.TRANSPARENT)
                                setPlayer(controller)
                                isClickable = true
                                isFocusable = true
                                setOnTouchListener(touchListener)
                                subtitleView?.visibility = View.GONE
                                playerView = view
                            }
                        },
                        update = { view ->
                            view.player = controller
                            view.isClickable = true
                            view.setOnTouchListener(touchListener)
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

        if (!isInPip && mediaType == MediaType.AUDIO) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .background(Color.Transparent)
                    .onSizeChanged { playerSize = it }
                    .pointerInput(volumeOpen, captionSettingsOpen) {
                        detectVerticalDragGestures(
                            onDragStart = { dragDistance = 0f },
                            onDragEnd = {
                                if (
                                    !volumeOpen &&
                                    !captionSettingsOpen &&
                                    dragDistance > 140.dp.toPx()
                                ) {
                                    onBack()
                                }
                                dragDistance = 0f
                            },
                            onVerticalDrag = { change, amount ->
                                if (!volumeOpen && !captionSettingsOpen) {
                                    dragDistance += amount
                                    change.consume()
                                }
                            }
                        )
                    }
                    .pointerInput(controller, playerSize, duration, volumeOpen, captionSettingsOpen) {
                        detectTapGestures(
                            onPress = {
                                val active = controller
                                if (active != null) {
                                    val releasedEarly = withTimeoutOrNull(450L) {
                                        awaitRelease()
                                    }
                                    if (releasedEarly == null) {
                                        speedBoost = true
                                        runCatching { active.setPlaybackSpeed(2f) }
                                        try {
                                            awaitRelease()
                                        } finally {
                                            runCatching { active.setPlaybackSpeed(1f) }
                                            speedBoost = false
                                        }
                                    }
                                }
                            },
                            onTap = { showControls = !showControls },
                            onDoubleTap = { offset ->
                                val active = controller
                                if (active != null) {
                                    val forward = playerSize.width > 0 &&
                                        offset.x > playerSize.width / 2f
                                    val delta = if (forward) 10_000L else -10_000L
                                    val max = active.duration.coerceAtLeast(0L)
                                    val target = (position + delta).coerceIn(0L, max)
                                    active.seekTo(target)
                                    position = target
                                    seekFeedback = if (forward) "+10s" else "-10s"
                                    showControls = true
                                }
                            }
                        )
                    }
            )
        }

        if (controller == null) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (captionsOn && currentCue != null) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                CaptionBubble(
                    text = currentCue.text,
                    fontSize = captionSize,
                    bottomPadding = 56.dp + (maxHeight * 0.78f * captionPosition)
                )
            }
        }

        if (speedBoost || seekFeedback != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(top = 18.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    if (speedBoost) "2x speed" else seekFeedback.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        AnimatedVisibility(
            modifier = Modifier.zIndex(3f),
            visible = showControls && !isInPip,
            enter = fadeIn(animationSpec = tween(180)),
            exit = fadeOut(animationSpec = tween(180))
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
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    if (mediaType == MediaType.VIDEO) {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Video",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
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
                            contentDescription = if (isPlaying) "Pause" else "Play",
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
                        visible = captionSettingsOpen,
                        enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
                    ) {
                        Column {
                            CaptionPanel(
                                size = captionSize,
                                position = captionPosition,
                                onSize = { captionSize = it.coerceIn(14f, 40f) },
                                onPosition = { captionPosition = it.coerceIn(0f, 1f) },
                                onClose = { captionSettingsOpen = false }
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    AnimatedVisibility(
                        visible = volumeOpen,
                        enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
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

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Formatters.duration(sliderValue / 1000L),
                            color = Color.White,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            Formatters.duration(duration / 1000L),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.weight(1f))
                        if (captionsFile != null) {
                            TextButton(
                                onClick = {
                                    captionSettingsOpen = !captionSettingsOpen
                                    if (captionSettingsOpen) volumeOpen = false
                                    showControls = true
                                }
                            ) {
                                Text(
                                    "Aa",
                                    color = if (captionSettingsOpen) MaterialTheme.colorScheme.primary else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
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
                                    contentDescription = "Picture in picture",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        TextButton(
                            onClick = {
                                volumeOpen = !volumeOpen
                                if (volumeOpen) captionSettingsOpen = false
                            }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_volume),
                                contentDescription = "Volume",
                                tint = if (volumeOpen) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "${volume.toInt()}%",
                                color = if (volume > 100f) MaterialTheme.colorScheme.primary else Color.White,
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
private fun CaptionBubble(text: String, fontSize: Float, bottomPadding: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(12.dp)
    Text(
        text = text,
        color = Color.White,
        fontSize = fontSize.sp,
        lineHeight = (fontSize * 1.28f).sp,
        textAlign = TextAlign.Center,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .padding(bottom = bottomPadding)
            .widthIn(max = 760.dp)
            .shadow(8.dp, shape)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.80f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
private fun CaptionPanel(
    size: Float,
    position: Float,
    onSize: (Float) -> Unit,
    onPosition: (Float) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Captions",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClose) {
                Text("Done", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text("Size ${size.toInt()}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        PlayerSlider(
            value = size,
            onValueChange = onSize,
            onValueChangeFinished = {},
            valueRange = 14f..40f,
            enabled = true
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "Placement ${(position * 100).toInt()}%",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        PlayerSlider(
            value = position,
            onValueChange = onPosition,
            onValueChangeFinished = {},
            valueRange = 0f..1f,
            enabled = true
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
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Volume",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${volume.toInt()}%",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onClose) {
                Text("Done", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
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
            "0–100% follows the system volume. 100–500% uses the app loudness boost and may distort.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp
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
