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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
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
import com.hamzah.blaze.util.AmbientMode
import com.hamzah.blaze.util.ArtColors
import com.hamzah.blaze.util.ArtPalette
import com.hamzah.blaze.util.AudioWaveform
import com.hamzah.blaze.util.Formatters
import com.hamzah.blaze.util.SubtitleCue
import com.hamzah.blaze.util.SubtitleParser
import com.hamzah.blaze.util.rememberTrimmedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
        VideoAmbientBackground(
            controller = controller,
            playerView = playerView,
            thumbnailModel = thumbnailModel,
            isInPip = isInPip,
            enabled = ambientEnabled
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
                    .statusBarsPadding()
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
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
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
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    if (captionSettingsOpen) {
                        CaptionPanel(
                            size = captionSize,
                            position = captionPosition,
                            onSize = { captionSize = it.coerceIn(14f, 40f) },
                            onPosition = { captionPosition = it.coerceIn(0f, 1f) },
                            onClose = { captionSettingsOpen = false }
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    if (volumeOpen) {
                        VolumePanel(
                            volume = volume,
                            onVolume = { volume = it.coerceIn(0f, 500f) },
                            onClose = { volumeOpen = false }
                        )
                        Spacer(Modifier.height(8.dp))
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
private fun AudioPlayerScreen(
    controller: MediaController?,
    mediaFile: File,
    captionsFile: File?,
    title: String,
    thumbnailModel: Any?,
    isInPip: Boolean,
    onBack: () -> Unit,
    onEnterPip: () -> Unit
) {
    val context = LocalContext.current
    val ambientEnabled = AmbientMode.isEnabled(context)
    val audioManager = remember { context.getSystemService(AudioManager::class.java) }
    val systemMax = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    fun systemPercent(): Int {
        if (systemMax <= 0) return 0
        return (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / systemMax)
            .roundToInt()
            .coerceIn(0, 100)
    }

    var isPlaying by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var volume by remember { mutableFloatStateOf(systemPercent().toFloat()) }
    var volumeOpen by remember { mutableStateOf(false) }
    var favorite by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(0) }
    var dragPosition by remember { mutableStateOf<Long?>(null) }
    var speedBoost by remember { mutableStateOf(false) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var suppressSystemObserver by remember { mutableStateOf(false) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var lyricsTab by remember { mutableStateOf(false) }
    var mediaIndex by remember { mutableIntStateOf(0) }
    var mediaCount by remember { mutableIntStateOf(0) }
    var artFailed by remember(thumbnailModel) { mutableStateOf(false) }

    val artFile = thumbnailModel as? File
    val artColors by produceState(
        initialValue = ArtColors.Default,
        artFile?.absolutePath,
        artFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) { ArtPalette.from(artFile) }
    }
    val hasArt = thumbnailModel != null && !artFailed

    val cues by produceState<List<SubtitleCue>>(
        initialValue = emptyList(),
        captionsFile?.absolutePath,
        captionsFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) { SubtitleParser.parse(captionsFile) }
    }
    val previewPosition = dragPosition ?: position
    val dancePhase = (previewPosition / 1000f) * 2.18f

    val fallback = remember(mediaFile.absolutePath) {
        AudioWaveform.placeholder(mediaFile, 72)
    }
    val amplitudes by produceState(
        initialValue = fallback,
        mediaFile.absolutePath,
        mediaFile.lastModified()
    ) {
        value = AudioWaveform.get(mediaFile, 72)
    }
    val artist by produceState(initialValue = "Blaze", mediaFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(mediaFile.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Blaze"
        }
    }

    LaunchedEffect(controller) {
        val active = controller ?: return@LaunchedEffect
        while (true) {
            isPlaying = active.isPlaying
            position = active.currentPosition.coerceAtLeast(0L)
            val currentDuration = active.duration
            duration = if (currentDuration > 0L) currentDuration else 0L
            shuffleOn = active.shuffleModeEnabled
            repeatMode = active.repeatMode
            mediaIndex = active.currentMediaItemIndex
            mediaCount = active.mediaItemCount
            delay(50)
        }
    }

    DisposableEffect(audioManager) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                if (!suppressSystemObserver && volume <= 100f) {
                    val current = systemPercent()
                    if (abs(current - volume) >= 1f) volume = current.toFloat()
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

    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(700)
            seekFeedback = null
        }
    }

    fun seekBy(forward: Boolean) {
        val active = controller ?: return
        val delta = if (forward) 10_000L else -10_000L
        val max = active.duration.coerceAtLeast(0L)
        val target = (position + delta).coerceIn(0L, max)
        active.seekTo(target)
        position = target
        seekFeedback = if (forward) "+10s" else "-10s"
    }

    if (isInPip) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AlbumArt(
                model = thumbnailModel,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                amplitudes = amplitudes,
                phase = dancePhase,
                colors = artColors,
                imageFailed = artFailed,
                onImageError = { artFailed = true }
            )
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070912))
    ) {
        if (ambientEnabled) {
            AudioAmbientBackground(
                model = thumbnailModel,
                amplitudes = amplitudes,
                phase = dancePhase,
                colors = artColors,
                hasArt = hasArt
            )
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF070912)))
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 26.dp)
        ) {
            val artSize = minOf(maxWidth * 0.62f, maxHeight * 0.44f, 400.dp)
                .coerceAtLeast(210.dp)

            Column(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .pointerInput(volumeOpen) {
                            detectVerticalDragGestures(
                                onDragStart = { dragDistance = 0f },
                                onDragEnd = {
                                    if (!volumeOpen && dragDistance > 80.dp.toPx()) onBack()
                                    dragDistance = 0f
                                },
                                onVerticalDrag = { change, amount ->
                                    if (!volumeOpen) {
                                        dragDistance += amount
                                        change.consume()
                                    }
                                }
                            )
                        }
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_down),
                            contentDescription = "Minimize player",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Music",
                            color = if (!lyricsTab) Color.White else Color.White.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { lyricsTab = false }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        Text(
                            "|",
                            color = Color.White.copy(alpha = 0.25f),
                            fontSize = 14.sp
                        )
                        Text(
                            "Lyrics",
                            color = if (lyricsTab) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { lyricsTab = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { volumeOpen = !volumeOpen }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_volume),
                                contentDescription = "Volume",
                                tint = if (volumeOpen) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(
                                painter = painterResource(R.drawable.ic_pip),
                                contentDescription = "Picture in picture",
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (lyricsTab) {
                        LyricsView(
                            cues = cues,
                            position = previewPosition,
                            onSeek = { target ->
                                controller?.seekTo(target)
                                position = target
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                    Box(
                        modifier = Modifier
                            .size(artSize)
                            .pointerInput(controller, duration) {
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
                                    onDoubleTap = { offset ->
                                        seekBy(offset.x > size.width / 2f)
                                    }
                                )
                            }
                            .pointerInput(volumeOpen) {
                                detectVerticalDragGestures(
                                    onDragStart = { dragDistance = 0f },
                                    onDragEnd = {
                                        if (!volumeOpen && dragDistance > 140.dp.toPx()) onBack()
                                        dragDistance = 0f
                                    },
                                    onVerticalDrag = { change, amount ->
                                        if (!volumeOpen) {
                                            dragDistance += amount
                                            change.consume()
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (hasArt && ambientEnabled) {
                            DiscBars(
                                amplitudes = amplitudes,
                                phase = dancePhase,
                                colors = artColors,
                                glow = true,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .blur(18.dp)
                                    .alpha(0.62f)
                            )
                            DiscBars(
                                amplitudes = amplitudes,
                                phase = dancePhase,
                                colors = artColors,
                                glow = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        AlbumArt(
                            model = thumbnailModel,
                            modifier = Modifier.fillMaxSize(if (hasArt) 0.70f else 0.78f),
                            amplitudes = amplitudes,
                            phase = dancePhase,
                            colors = artColors,
                            imageFailed = artFailed,
                            onImageError = { artFailed = true }
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(52.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        AudioRailButton(
                            painter = rememberVectorPainter(
                                if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder
                            ),
                            description = if (favorite) "Unlike" else "Like",
                            tint = if (favorite) MaterialTheme.colorScheme.error else Color.White,
                            onClick = { favorite = !favorite }
                        )
                        AudioRailButton(
                            painter = rememberVectorPainter(Icons.Default.Share),
                            description = "Share song",
                            tint = Color.White,
                            onClick = {
                                runCatching {
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        mediaFile
                                    )
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "audio/*"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(send, "Share song")
                                    )
                                }
                            }
                        )
                        AudioRailButton(
                            painter = painterResource(R.drawable.ic_repeat),
                            description = "Repeat",
                            tint = if (repeatMode != 0) MaterialTheme.colorScheme.primary else Color.White,
                            onClick = {
                                val active = controller ?: return@AudioRailButton
                                val next = when (active.repeatMode) {
                                    0 -> 1
                                    1 -> 2
                                    else -> 0
                                }
                                active.repeatMode = next
                                repeatMode = next
                            }
                        )
                    }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    title,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    artist,
                    color = Color.White.copy(alpha = 0.58f),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(14.dp))
                val max = duration.coerceAtLeast(1L)
                val sliderValue = (dragPosition ?: position).coerceIn(0L, max)
                PlayerSlider(
                    value = sliderValue.toFloat(),
                    onValueChange = { value ->
                        val target = value.toLong().coerceIn(0L, max)
                        dragPosition = target
                        position = target
                        controller?.seekTo(target)
                    },
                    onValueChangeFinished = { dragPosition = null },
                    valueRange = 0f..max.toFloat(),
                    enabled = controller != null && duration > 0
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        Formatters.duration(sliderValue / 1000L),
                        color = Color.White.copy(alpha = 0.64f),
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        Formatters.duration(duration / 1000L),
                        color = Color.White.copy(alpha = 0.64f),
                        fontSize = 12.sp
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AudioTransportButton(
                        painter = painterResource(R.drawable.ic_shuffle),
                        description = "Shuffle",
                        tint = if (shuffleOn) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.82f),
                        enabled = mediaCount > 1,
                        onClick = {
                            val active = controller ?: return@AudioTransportButton
                            active.shuffleModeEnabled = !active.shuffleModeEnabled
                            shuffleOn = active.shuffleModeEnabled
                        }
                    )
                    AudioTransportButton(
                        painter = painterResource(R.drawable.ic_skip_previous),
                        description = "Previous",
                        tint = Color.White,
                        enabled = controller != null && mediaIndex > 0,
                        onClick = {
                            val active = controller ?: return@AudioTransportButton
                            if (mediaIndex > 0) active.seekToPreviousMediaItem()
                        }
                    )
                    IconButton(
                        onClick = {
                            val active = controller ?: return@IconButton
                            if (active.isPlaying) active.pause() else active.play()
                        },
                        modifier = Modifier
                            .size(68.dp)
                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                            ),
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    AudioTransportButton(
                        painter = painterResource(R.drawable.ic_skip_next),
                        description = "Next",
                        tint = Color.White,
                        enabled = controller != null && mediaIndex < mediaCount - 1,
                        onClick = {
                            val active = controller ?: return@AudioTransportButton
                            if (mediaIndex < mediaCount - 1) active.seekToNextMediaItem()
                        }
                    )
                    AudioTransportButton(
                        painter = painterResource(R.drawable.ic_repeat),
                        description = "Repeat",
                        tint = if (repeatMode != 0) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.82f),
                        onClick = {
                            val active = controller ?: return@AudioTransportButton
                            val next = when (active.repeatMode) {
                                0 -> 1
                                1 -> 2
                                else -> 0
                            }
                            active.repeatMode = next
                            repeatMode = next
                        }
                    )
                }
            }
        }

        if (volumeOpen) {
            VolumeOverlay(
                volume = volume,
                onVolume = { volume = it.coerceIn(0f, 500f) },
                onClose = { volumeOpen = false }
            )
        }

        if (speedBoost || seekFeedback != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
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

        if (controller == null) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun VolumeOverlay(
    volume: Float,
    onVolume: (Float) -> Unit,
    onClose: () -> Unit
) {
    val dismissInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(5f)
            .background(Color.Black.copy(alpha = 0.38f))
            .clickable(
                interactionSource = dismissInteraction,
                indication = null,
                onClick = onClose
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 26.dp, vertical = 18.dp)
                .clickable(
                    interactionSource = panelInteraction,
                    indication = null,
                    onClick = {}
                )
        ) {
            VolumePanel(
                volume = volume,
                onVolume = onVolume,
                onClose = onClose
            )
        }
    }
}

@Composable
private fun AudioRailButton(
    painter: androidx.compose.ui.graphics.painter.Painter,
    description: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painter,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(23.dp)
        )
    }
}

@Composable
private fun AudioTransportButton(
    painter: androidx.compose.ui.graphics.painter.Painter,
    description: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            painter = painter,
            contentDescription = description,
            tint = if (enabled) tint else tint.copy(alpha = 0.30f),
            modifier = Modifier.size(27.dp)
        )
    }
}

@Composable
private fun LyricsView(
    cues: List<SubtitleCue>,
    position: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (cues.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "No lyrics available",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Download captions with this song to see lyrics here.",
                    color = Color.White.copy(alpha = 0.50f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    val currentIndex = cues.indexOfLast { position >= it.startMs }
    val listState = rememberLazyListState()
    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0) {
            listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(top = 30.dp, bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        itemsIndexed(cues) { index, cue ->
            val active = index == currentIndex
            Text(
                cue.text,
                color = if (active) Color.White else Color.White.copy(alpha = 0.42f),
                fontSize = if (active) 21.sp else 17.sp,
                lineHeight = if (active) 29.sp else 24.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSeek(cue.startMs) }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun AudioAmbientBackground(
    model: Any?,
    amplitudes: List<Float>,
    phase: Float,
    colors: ArtColors,
    hasArt: Boolean
) {
    val energy = if (amplitudes.isEmpty()) {
        0.24f
    } else {
        amplitudes.average().toFloat().coerceIn(0.10f, 1f)
    }
    val imageModel = rememberTrimmedImage(model)
    Box(Modifier.fillMaxSize().background(Color(0xFF070912))) {
        if (model != null && hasArt) {
            AsyncImage(
                model = imageModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.50f)
                    .blur(90.dp)
            )
        }

        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color(0xFF05060B))
            drawRect(
                Brush.verticalGradient(
                    0f to colors.primary.copy(alpha = 0.26f),
                    0.42f to Color(0xFF090B18).copy(alpha = 0.92f),
                    1f to Color(0xFF04050A)
                )
            )
            colors.colors.forEachIndexed { index, color ->
                val sample = if (amplitudes.isEmpty()) {
                    0.28f
                } else {
                    amplitudes[(index * 17 + amplitudes.size / 5) % amplitudes.size]
                        .coerceIn(0.08f, 1f)
                }
                val drift = phase * (0.10f + index * 0.018f) + index * 1.73f
                val x = center.x + cos(drift) * size.width * (0.20f + index * 0.035f)
                val y = center.y + sin(drift * 0.83f + index) * size.height * 0.23f
                val radius = size.minDimension * (0.30f + sample * 0.38f)
                val strength = 0.12f + sample * 0.30f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = strength),
                            color.copy(alpha = strength * 0.28f),
                            Color.Transparent
                        ),
                        center = Offset(x, y),
                        radius = radius
                    ),
                    radius = radius,
                    center = Offset(x, y),
                    blendMode = BlendMode.Screen
                )
            }
            drawRect(
                Brush.radialGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.30f + (1f - energy) * 0.22f)
                    ),
                    center = center,
                    radius = size.maxDimension * 0.72f
                )
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to Color.Black.copy(alpha = 0.18f),
                        1f to Color.Black.copy(alpha = 0.72f)
                    )
                )
        )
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
            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
        ),
        track = { state ->
            androidx.compose.material3.SliderDefaults.Track(
                sliderState = state,
                modifier = Modifier.height(6.dp),
                enabled = enabled,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                drawStopIndicator = { _ -> }
            )
        }
    )
}

@Composable
private fun VideoAmbientBackground(
    controller: MediaController?,
    playerView: PlayerView?,
    thumbnailModel: Any?,
    isInPip: Boolean,
    enabled: Boolean
) {
    if (!enabled) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    var ambientFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    val thumbnailImage = rememberTrimmedImage(thumbnailModel)
    LaunchedEffect(controller, playerView, isInPip) {
        val active = controller ?: return@LaunchedEffect
        while (true) {
            if (!isInPip) {
                captureVideoFrame(playerView)?.let { ambientFrame = it }
                delay(if (active.isPlaying) 50 else 400)
            } else {
                delay(400)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val frame = ambientFrame
        if (frame != null) {
            Image(
                bitmap = frame,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.62f)
                    .blur(65.dp)
            )
        } else if (thumbnailImage != null) {
            AsyncImage(
                model = thumbnailImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.46f)
                    .blur(65.dp)
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0f to Color.Transparent,
                        0.58f to Color.Black.copy(alpha = 0.25f),
                        1f to Color.Black.copy(alpha = 0.82f)
                    )
                )
        )
    }
}

private fun captureVideoFrame(playerView: PlayerView?): ImageBitmap? {
    val texture = playerView?.videoSurfaceView as? TextureView ?: return null
    if (!texture.isAvailable) return null
    return runCatching {
        texture.getBitmap(24, 24)?.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun AlbumArt(
    model: Any?,
    modifier: Modifier,
    amplitudes: List<Float> = emptyList(),
    phase: Float = 0f,
    colors: ArtColors = ArtColors.Default,
    imageFailed: Boolean = false,
    onImageError: () -> Unit = {}
) {
    val shape = CircleShape
    val imageModel = rememberTrimmedImage(model)
    Box(
        modifier = modifier
            .shadow(20.dp, shape)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        colors.secondary.copy(alpha = 0.70f),
                        colors.primary.copy(alpha = 0.50f)
                    )
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (model != null && !imageFailed) {
            AsyncImage(
                model = imageModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { onImageError() }
            )
        } else {
            WaveDisc(
                amplitudes = amplitudes,
                phase = phase,
                colors = colors,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun WaveDisc(
    amplitudes: List<Float>,
    phase: Float,
    colors: ArtColors,
    modifier: Modifier
) {
    Canvas(modifier) {
        val center = this.center
        val baseRadius = size.minDimension * 0.16f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF2A1B22),
                    Color(0xFF130E13),
                    Color(0xFF08070A)
                ),
                center = center,
                radius = size.minDimension * 0.52f
            ),
            radius = size.minDimension * 0.49f
        )
        val bars = 68
        for (index in 0 until bars) {
            val progress = index / bars.toFloat()
            val angle = progress * 2f * PI.toFloat() - PI.toFloat() / 2f
            val sample = if (amplitudes.isEmpty()) {
                0.3f
            } else {
                amplitudes[(progress * amplitudes.size).toInt().coerceIn(0, amplitudes.lastIndex)]
            }
            val dance = 0.58f + 0.42f * abs(
                sin(phase * 1.9f + progress * PI.toFloat() * 7f)
            )
            val strength = (sample * dance).coerceIn(0.08f, 1f)
            val inner = baseRadius + size.minDimension * 0.03f
            val outer = baseRadius + size.minDimension * (0.10f + 0.22f * strength)
            val color = lerp(colors.accent, colors.primary, strength)
            drawLine(
                color = color,
                start = Offset(
                    center.x + cos(angle) * inner,
                    center.y + sin(angle) * inner
                ),
                end = Offset(
                    center.x + cos(angle) * outer,
                    center.y + sin(angle) * outer
                ),
                strokeWidth = 3.2f * density,
                cap = StrokeCap.Round
            )
        }
        drawCircle(
            color = Color.White.copy(alpha = 0.10f),
            radius = size.minDimension * 0.10f
        )
    }
}

@Composable
private fun DiscBars(
    amplitudes: List<Float>,
    phase: Float,
    colors: ArtColors,
    glow: Boolean,
    modifier: Modifier
) {
    Canvas(modifier) {
        if (amplitudes.isEmpty()) return@Canvas
        val barCount = 96
        val center = this.center
        val innerRadius = size.minDimension * 0.385f
        val barScale = size.minDimension * 0.075f
        val width = (if (glow) 7f else 3.6f) * density
        val palette = colors.colors
        for (index in 0 until barCount) {
            val progress = index / barCount.toFloat()
            val angle = progress * 2f * PI.toFloat() - PI.toFloat() / 2f
            val sample = amplitudes[
                (progress * amplitudes.size).toInt().coerceIn(0, amplitudes.lastIndex)
            ]
            val dance = 0.55f + 0.45f * abs(
                sin(phase * 1.9f + progress * PI.toFloat() * 9f)
            )
            val strength = (sample * dance).coerceIn(0.04f, 1f)
            val outerRadius = innerRadius + barScale * (0.22f + strength)
            val baseColor = palette[index % palette.size]
            val peakColor = palette[(index + 1) % palette.size]
            val color = lerp(baseColor, peakColor, strength)
            drawLine(
                color = if (glow) color.copy(alpha = 0.62f) else color,
                start = Offset(
                    center.x + cos(angle) * innerRadius,
                    center.y + sin(angle) * innerRadius
                ),
                end = Offset(
                    center.x + cos(angle) * outerRadius,
                    center.y + sin(angle) * outerRadius
                ),
                strokeWidth = width,
                cap = StrokeCap.Round
            )
        }
    }
}
