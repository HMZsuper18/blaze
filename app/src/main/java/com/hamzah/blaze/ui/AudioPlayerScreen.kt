@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.hamzah.blaze.ui

import android.content.Intent
import android.database.ContentObserver
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.hamzah.blaze.R
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.playback.PlaybackBridge
import com.hamzah.blaze.util.AmbientBackdrop
import com.hamzah.blaze.util.AmbientImages
import com.hamzah.blaze.util.AmbientMode
import com.hamzah.blaze.util.AmbientSnapshot
import com.hamzah.blaze.util.ArtColors
import com.hamzah.blaze.util.ArtPalette
import com.hamzah.blaze.util.Formatters
import com.hamzah.blaze.util.SubtitleCue
import com.hamzah.blaze.util.SubtitleParser
import com.hamzah.blaze.util.rememberTrimmedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Material 3 music player: TopAppBar, PrimaryTabRow (Music / Lyrics), a standard
 * M3 artwork surface, Slider, IconToggleButton and FilledIconButton controls and
 * a ModalBottomSheet volume control. All colours come from the Blaze yellow
 * Material 3 colour scheme; no hard-coded white-on-navy controls remain.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioPlayerScreen(
    controller: MediaController?,
    mediaFile: File,
    captionsFile: File?,
    title: String,
    thumbnailModel: Any?,
    thumbnailFile: File?,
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
    var volume by remember { mutableStateOf(systemPercent().toFloat()) }
    var volumeOpen by remember { mutableStateOf(false) }
    var favorite by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(0) }
    var dragPosition by remember { mutableStateOf<Long?>(null) }
    var suppressSystemObserver by remember { mutableStateOf(false) }
    var lyricsTab by remember { mutableStateOf(false) }
    var mediaIndex by remember { mutableIntStateOf(0) }
    var mediaCount by remember { mutableIntStateOf(0) }
    var artFailed by remember(thumbnailModel) { mutableStateOf(false) }

    val artFile = thumbnailFile
    val artColors by produceState(
        initialValue = ArtColors.Default,
        artFile?.absolutePath,
        artFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) { ArtPalette.from(artFile) }
    }
    val artSnapshot by produceState<AmbientSnapshot?>(
        initialValue = null,
        artFile?.absolutePath,
        artFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) { AmbientImages.load(artFile) }
    }

    val cues by produceState<List<SubtitleCue>>(
        initialValue = emptyList(),
        captionsFile?.absolutePath,
        captionsFile?.lastModified()
    ) {
        value = withContext(Dispatchers.IO) { SubtitleParser.parse(captionsFile) }
    }
    val previewPosition = dragPosition ?: position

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
            delay(100)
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

    if (isInPip) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            AudioArtwork(
                model = thumbnailModel,
                artFailed = artFailed,
                onImageError = { artFailed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            )
        }
        return
    }

    val shareSong: () -> Unit = {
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
            context.startActivity(Intent.createChooser(send, t(context, "Share song")))
        }
        Unit
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AmbientBackdrop(
            snapshot = artSnapshot,
            palette = artColors.colors,
            enabled = ambientEnabled,
            modifier = Modifier.fillMaxSize()
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val landscape = maxWidth > maxHeight
            val artSize = minOf(
                maxWidth * 0.66f,
                (maxHeight - 340.dp).coerceAtLeast(150.dp),
                380.dp
            )

            Column(Modifier.fillMaxSize()) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            tr("Now playing"),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_down),
                                contentDescription = tr("Minimize player"),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { volumeOpen = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_volume),
                                contentDescription = tr("Volume"),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(
                                painter = painterResource(R.drawable.ic_pip),
                                contentDescription = tr("Picture in picture"),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    ),
                    windowInsets = WindowInsets(0, 0, 0, 0)
                )

                PrimaryTabRow(
                    selectedTabIndex = if (lyricsTab) 1 else 0,
                    containerColor = Color.Transparent
                ) {
                    Tab(
                        selected = !lyricsTab,
                        onClick = { lyricsTab = false },
                        text = { Text(tr("Music")) }
                    )
                    Tab(
                        selected = lyricsTab,
                        onClick = { lyricsTab = true },
                        text = { Text(tr("Lyrics")) }
                    )
                }

                if (landscape) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(vertical = 8.dp),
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
                                val size = minOf(maxWidth * 0.86f, maxHeight * 0.94f)
                                AudioArtwork(
                                    model = thumbnailModel,
                                    artFailed = artFailed,
                                    onImageError = { artFailed = true },
                                    modifier = Modifier.size(size)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier
                                .weight(1.12f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(start = 20.dp, top = 6.dp, bottom = 12.dp)
                        ) {
                            AudioPlayerControls(
                                title = title,
                                artist = artist,
                                favorite = favorite,
                                onFavoriteChange = { favorite = it },
                                onShare = shareSong,
                                position = position,
                                duration = duration,
                                dragPosition = dragPosition,
                                onSeekDrag = { target ->
                                    dragPosition = target
                                    position = target
                                    controller?.seekTo(target)
                                },
                                onSeekFinished = { dragPosition = null },
                                seekEnabled = controller != null && duration > 0,
                                isPlaying = isPlaying,
                                onPlayPause = {
                                    val active = controller ?: return@AudioPlayerControls
                                    if (active.isPlaying) active.pause() else active.play()
                                },
                                shuffleOn = shuffleOn,
                                shuffleEnabled = mediaCount > 1,
                                onShuffleChange = { checked ->
                                    val active = controller
                                    if (active != null) {
                                        active.shuffleModeEnabled = checked
                                        shuffleOn = active.shuffleModeEnabled
                                    }
                                },
                                repeatMode = repeatMode,
                                onRepeatClick = {
                                    val active = controller ?: return@AudioPlayerControls
                                    active.repeatMode = when (active.repeatMode) {
                                        0 -> 1
                                        1 -> 2
                                        else -> 0
                                    }
                                    repeatMode = active.repeatMode
                                },
                                previousEnabled = controller != null && mediaIndex > 0,
                                onPrevious = {
                                    val active = controller ?: return@AudioPlayerControls
                                    if (mediaIndex > 0) active.seekToPreviousMediaItem()
                                },
                                nextEnabled = controller != null && mediaIndex < mediaCount - 1,
                                onNext = {
                                    val active = controller ?: return@AudioPlayerControls
                                    if (mediaIndex < mediaCount - 1) active.seekToNextMediaItem()
                                }
                            )
                        }
                    }
                } else {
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
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 20.dp)
                            )
                        } else {
                            AudioArtwork(
                                model = thumbnailModel,
                                artFailed = artFailed,
                                onImageError = { artFailed = true },
                                modifier = Modifier.size(artSize)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .padding(bottom = 12.dp)
                    ) {
                        AudioPlayerControls(
                            title = title,
                            artist = artist,
                            favorite = favorite,
                            onFavoriteChange = { favorite = it },
                            onShare = shareSong,
                            position = position,
                            duration = duration,
                            dragPosition = dragPosition,
                            onSeekDrag = { target ->
                                dragPosition = target
                                position = target
                                controller?.seekTo(target)
                            },
                            onSeekFinished = { dragPosition = null },
                            seekEnabled = controller != null && duration > 0,
                            isPlaying = isPlaying,
                            onPlayPause = {
                                val active = controller ?: return@AudioPlayerControls
                                if (active.isPlaying) active.pause() else active.play()
                            },
                            shuffleOn = shuffleOn,
                            shuffleEnabled = mediaCount > 1,
                            onShuffleChange = { checked ->
                                val active = controller
                                if (active != null) {
                                    active.shuffleModeEnabled = checked
                                    shuffleOn = active.shuffleModeEnabled
                                }
                            },
                            repeatMode = repeatMode,
                            onRepeatClick = {
                                val active = controller ?: return@AudioPlayerControls
                                active.repeatMode = when (active.repeatMode) {
                                    0 -> 1
                                    1 -> 2
                                    else -> 0
                                }
                                repeatMode = active.repeatMode
                            },
                            previousEnabled = controller != null && mediaIndex > 0,
                            onPrevious = {
                                val active = controller ?: return@AudioPlayerControls
                                if (mediaIndex > 0) active.seekToPreviousMediaItem()
                            },
                            nextEnabled = controller != null && mediaIndex < mediaCount - 1,
                            onNext = {
                                val active = controller ?: return@AudioPlayerControls
                                if (mediaIndex < mediaCount - 1) active.seekToNextMediaItem()
                            }
                        )
                    }
                }
            }
        }

        if (controller == null) {
            BlazeLinearProgress(
                progress = null,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 16.dp),
                height = 4.dp
            )
        }
    }
    }

    if (volumeOpen) {
        VolumeSheet(
            volume = volume,
            onVolume = { volume = it.coerceIn(0f, 500f) },
            onClose = { volumeOpen = false }
        )
    }
}

@Composable
private fun AudioPlayerControls(
    title: String,
    artist: String,
    favorite: Boolean,
    onFavoriteChange: (Boolean) -> Unit,
    onShare: () -> Unit,
    position: Long,
    duration: Long,
    dragPosition: Long?,
    onSeekDrag: (Long) -> Unit,
    onSeekFinished: () -> Unit,
    seekEnabled: Boolean,
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    shuffleOn: Boolean,
    shuffleEnabled: Boolean,
    onShuffleChange: (Boolean) -> Unit,
    repeatMode: Int,
    onRepeatClick: () -> Unit,
    previousEnabled: Boolean,
    onPrevious: () -> Unit,
    nextEnabled: Boolean,
    onNext: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            artist,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconToggleButton(
                checked = favorite,
                onCheckedChange = onFavoriteChange
            ) {
                Icon(
                    painter = painterResource(if (favorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border),
                    contentDescription = if (favorite) tr("Unlike") else tr("Like")
                )
            }
            IconButton(onClick = onShare) {
                Icon(
                    painter = painterResource(R.drawable.ic_share),
                    contentDescription = tr("Share song"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    val max = duration.coerceAtLeast(1L)
    val sliderValue = (dragPosition ?: position).coerceIn(0L, max)
    Slider(
        value = sliderValue.toFloat(),
        onValueChange = { value ->
            val target = value.toLong().coerceIn(0L, max)
            onSeekDrag(target)
        },
        onValueChangeFinished = onSeekFinished,
        valueRange = 0f..max.toFloat(),
        enabled = seekEnabled,
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            activeTickColor = MaterialTheme.colorScheme.onPrimary,
            inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
            inactiveTrackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
        )
    )
    Text(
        "${Formatters.duration(sliderValue / 1000L)} / ${Formatters.duration(duration / 1000L)}",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconToggleButton(
            checked = shuffleOn,
            onCheckedChange = onShuffleChange,
            enabled = shuffleEnabled
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_shuffle),
                contentDescription = if (shuffleOn) tr("Shuffle on") else tr("Shuffle off"),
                modifier = Modifier.size(24.dp)
            )
        }
        IconButton(
            onClick = onPrevious,
            enabled = previousEnabled
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_skip_previous),
                contentDescription = tr("Previous"),
                modifier = Modifier.size(32.dp)
            )
        }
        FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Icon(
                painter = painterResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                ),
                contentDescription = if (isPlaying) tr("Pause") else tr("Play"),
                modifier = Modifier.size(36.dp)
            )
        }
        IconButton(
            onClick = onNext,
            enabled = nextEnabled
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_skip_next),
                contentDescription = tr("Next"),
                modifier = Modifier.size(32.dp)
            )
        }
        IconToggleButton(
            checked = repeatMode != 0,
            onCheckedChange = { onRepeatClick() }
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_repeat),
                contentDescription = when (repeatMode) {
                    1 -> tr("Repeat one")
                    2 -> tr("Repeat all")
                    else -> tr("Repeat off")
                },
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun AudioArtwork(
    model: Any?,
    artFailed: Boolean,
    onImageError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val imageModel = rememberTrimmedImage(model)
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 2.dp
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_music_note),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(72.dp)
            )
            if (model != null && !artFailed) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = tr("Album art"),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = { onImageError() }
                )
            }
        }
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    tr("No lyrics available"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("Download captions with this song to see lyrics here."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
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
        contentPadding = PaddingValues(top = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(cues) { index, cue ->
            val active = index == currentIndex
            Text(
                cue.text,
                style = if (active) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                color = if (active) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                },
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onSeek(cue.startMs) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeSheet(
    volume: Float,
    onVolume: (Float) -> Unit,
    onClose: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        contentWindowInsets = { WindowInsets.safeDrawing }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                tr("Volume"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "${volume.roundToInt()}%",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_volume),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = volume,
                    onValueChange = onVolume,
                    valueRange = 0f..500f,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        activeTickColor = MaterialTheme.colorScheme.onPrimary,
                        inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        inactiveTrackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                    )
                )
            }
            Text(
                tr("0–100% follows the system volume. 100–500% uses the app loudness boost and may distort."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
