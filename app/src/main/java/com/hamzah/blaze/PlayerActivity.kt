package com.hamzah.blaze

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.i18n.BlazeLanguage
import com.hamzah.blaze.i18n.BlazeLocale
import com.hamzah.blaze.data.PlaybackProgressStore
import com.hamzah.blaze.playback.PlaybackService
import com.hamzah.blaze.ui.PlayerScreen
import com.hamzah.blaze.ui.theme.BlazeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.lang.ref.WeakReference

class PlayerActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val controllerState = MutableStateFlow<MediaController?>(null)
    private val currentItemState = MutableStateFlow<PlaybackItem?>(null)
    private val pipMode = MutableStateFlow(false)
    private var queueIds: Set<String> = emptySet()
    private val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()

        activePlayer?.get()?.takeIf { it !== this }?.finishAndRemoveTask()
        activePlayer = WeakReference(this)

        val startData = parseStart(intent)
        if (startData == null) {
            finish()
            return
        }
        applyStartState(startData)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                minimizeToPip()
            }
        })

        BlazeLanguage.init(this)
        setContent {
            BlazeLocale {
            BlazeTheme(darkTheme = true) {
                val activeController by controllerState.collectAsState()
                val inPip by pipMode.collectAsState()
                val item by currentItemState.collectAsState()
                item?.let { current ->
                    PlayerScreen(
                        controller = activeController,
                        mediaFile = current.file,
                        captionsFile = current.captionsFile,
                        title = current.title,
                        mediaType = current.mediaType,
                        thumbnailFile = current.thumbnailFile,
                        thumbnailUrl = current.thumbnailUrl,
                        isInPip = inPip,
                        onBack = { minimizeToPip() },
                        onEnterPip = { minimizeToPip() }
                    )
                }
            }
            }
        }

        connectController(startData.queue, startData.startIndex)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val startData = parseStart(intent) ?: return
        applyStartState(startData)
        val active = controller
        if (active != null) {
            applyQueue(active, startData.queue, startData.startIndex)
        } else {
            connectController(startData.queue, startData.startIndex)
        }
    }

    private data class StartData(
        val queue: List<PlaybackItem>,
        val startIndex: Int
    )

    private fun parseStart(intent: Intent): StartData? {
        val queued = intent.pipedQueue()
        val start = playbackItem(intent.extras) ?: queued.firstOrNull() ?: return null
        val queue = if (queued.any { it.mediaId == start.mediaId }) {
            queued
        } else {
            listOf(start) + queued
        }
        val startIndex = queue.indexOfFirst { it.mediaId == start.mediaId }.coerceAtLeast(0)
        return StartData(queue, startIndex)
    }

    private fun applyStartState(data: StartData) {
        currentItemState.value = data.queue[data.startIndex]
        queueIds = data.queue.mapTo(mutableSetOf()) { it.mediaId }
    }

    private fun connectController(queue: List<PlaybackItem>, startIndex: Int) {
        val token = SessionToken(
            this,
            ComponentName(this, PlaybackService::class.java)
        )
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val mediaController = future.get()
                controller = mediaController
                mediaController.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val id = mediaItem?.mediaId ?: return
                        if (id !in queueIds) {
                            finish()
                            return
                        }
                        val next = playbackItem(mediaItem.mediaMetadata.extras) ?: return
                        currentItemState.value = next
                        updatePipParams()
                    }
                })
                applyQueue(mediaController, queue, startIndex)
                controllerState.value = mediaController
            }.onFailure {
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun applyQueue(
        mediaController: MediaController,
        queue: List<PlaybackItem>,
        startIndex: Int
    ) {
        val items = queue.map(::buildMediaItem)
        val start = queue[startIndex]
        val resumeMs = PlaybackProgressStore.read(start.progressFolder)
            ?.resumePositionMs
            ?: 0L
        val currentIds = (0 until mediaController.mediaItemCount).map { index ->
            mediaController.getMediaItemAt(index).mediaId
        }
        if (currentIds == items.map { it.mediaId }) {
            val targetIndex = items.indexOfFirst {
                it.mediaId == start.mediaId
            }.coerceAtLeast(0)
            if (mediaController.currentMediaItem?.mediaId != start.mediaId) {
                mediaController.seekTo(targetIndex, resumeMs)
            } else if (mediaController.currentPosition <= 0L && resumeMs > 0L) {
                mediaController.seekTo(resumeMs)
            }
        } else {
            mediaController.setMediaItems(items, startIndex, resumeMs)
            mediaController.prepare()
        }
        updatePipParams()
        mediaController.play()
    }

    private fun buildMediaItem(item: PlaybackItem): MediaItem {
        val mediaUri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            item.file
        )
        val artworkUri = when {
            item.thumbnailFile != null -> FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                item.thumbnailFile
            )

            !item.thumbnailUrl.isNullOrBlank() -> Uri.parse(item.thumbnailUrl)
            else -> null
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist("Blaze")
            .setExtras(item.toExtras())
            .apply { if (artworkUri != null) setArtworkUri(artworkUri) }
            .build()

        return MediaItem.Builder()
            .setMediaId(item.mediaId)
            .setUri(mediaUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun pipParams(): PictureInPictureParams {
        val ratio = if (
            currentItemState.value?.mediaType == MediaType.AUDIO
        ) {
            Rational(1, 1)
        } else {
            Rational(16, 9)
        }
        val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { setPictureInPictureParams(pipParams()) }
    }

    private fun minimizeToPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isInPictureInPictureMode) {
            val entered = runCatching { enterPictureInPictureMode(pipParams()) }.getOrDefault(false)
            if (entered) return
        }
        returnToApp()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            minimizeToPip()
        }
    }

    override fun onStart() {
        super.onStart()
        progressJob?.cancel()
        progressJob = progressScope.launch {
            while (isActive) {
                delay(5_000)
                saveCurrentProgress()
            }
        }
    }

    override fun onPause() {
        saveCurrentProgress(blocking = true)
        super.onPause()
    }

    override fun onStop() {
        saveCurrentProgress(blocking = true)
        progressJob?.cancel()
        progressJob = null
        super.onStop()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode.value = isInPictureInPictureMode
    }

    private fun saveCurrentProgress(blocking: Boolean = false) {
        val active = controller ?: return
        val item = currentItemState.value ?: return
        val position = active.currentPosition
        val duration = active.duration
        if (position <= 0L || duration <= 0L) return
        val folder = item.progressFolder
        if (blocking) {
            PlaybackProgressStore.save(folder, position, duration)
        } else {
            progressScope.launch(Dispatchers.IO) {
                PlaybackProgressStore.save(folder, position, duration)
            }
        }
    }

    private fun returnToApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onDestroy() {
        saveCurrentProgress(blocking = true)
        progressScope.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        if (activePlayer?.get() === this) activePlayer = null
        super.onDestroy()
    }

    private data class PlaybackItem(
        val file: File,
        val captionsFile: File?,
        val title: String,
        val mediaType: MediaType,
        val thumbnailFile: File?,
        val thumbnailUrl: String?,
        val progressFolder: File
    ) {
        val mediaId: String get() = file.absolutePath

        fun toExtras(): Bundle = Bundle().apply {
            putString(EXTRA_FILE, file.absolutePath)
            putString(EXTRA_PROGRESS_FOLDER, progressFolder.absolutePath)
            putString(EXTRA_CAPTIONS, captionsFile?.absolutePath)
            putString(EXTRA_TITLE, title)
            putString(EXTRA_MEDIA_TYPE, mediaType.name)
            putString(EXTRA_THUMBNAIL_FILE, thumbnailFile?.absolutePath)
            putString(EXTRA_THUMBNAIL_URL, thumbnailUrl)
        }
    }

    private fun playbackItem(extras: Bundle?): PlaybackItem? {
        val path = extras?.getString(EXTRA_FILE)?.takeIf { it.isNotBlank() } ?: return null
        val file = File(path)
        if (!file.exists()) return null
        val mediaType = runCatching {
            MediaType.valueOf(extras.getString(EXTRA_MEDIA_TYPE) ?: "VIDEO")
        }.getOrDefault(MediaType.VIDEO)
        return PlaybackItem(
            file = file,
            progressFolder = extras.getString(EXTRA_PROGRESS_FOLDER)
                ?.let(::File)
                ?: file.parentFile
                ?: file,
            captionsFile = extras.getString(EXTRA_CAPTIONS)
                ?.let(::File)
                ?.takeIf { it.exists() },
            title = extras.getString(EXTRA_TITLE) ?: file.nameWithoutExtension,
            mediaType = mediaType,
            thumbnailFile = extras.getString(EXTRA_THUMBNAIL_FILE)
                ?.let(::File)
                ?.takeIf { it.exists() },
            thumbnailUrl = extras.getString(EXTRA_THUMBNAIL_URL)
        )
    }

    @Suppress("DEPRECATION")
    private fun Intent.pipedQueue(): List<PlaybackItem> {
        val bundles: ArrayList<Bundle> = getParcelableArrayListExtra(EXTRA_QUEUE)
            ?: return emptyList()
        return bundles.mapNotNull(::playbackItem)
    }

    companion object {
        private const val EXTRA_FILE = "media_file"
        private const val EXTRA_PROGRESS_FOLDER = "progress_folder"
        private const val EXTRA_CAPTIONS = "captions_file"
        private const val EXTRA_TITLE = "media_title"
        private const val EXTRA_MEDIA_TYPE = "media_type"
        private const val EXTRA_THUMBNAIL_FILE = "thumbnail_file"
        private const val EXTRA_THUMBNAIL_URL = "thumbnail_url"
        private const val EXTRA_QUEUE = "media_queue"
        private var activePlayer: WeakReference<PlayerActivity>? = null

        fun startFromController(context: Context, controller: MediaController?) {
            val item = controller?.currentMediaItem ?: return
            val intent = Intent(context, PlayerActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            item.mediaMetadata.extras?.let { intent.putExtras(it) }
            val queued = ArrayList<Bundle>()
            for (index in 0 until (controller.mediaItemCount)) {
                controller.getMediaItemAt(index).mediaMetadata.extras?.let {
                    queued.add(Bundle(it))
                }
            }
            if (queued.isNotEmpty()) {
                intent.putParcelableArrayListExtra(EXTRA_QUEUE, queued)
            }
            context.startActivity(intent)
        }

        fun start(
            context: Context,
            item: DownloadedMedia,
            playlist: List<DownloadedMedia> = listOf(item)
        ) {
            val source = playlist.ifEmpty { listOf(item) }
            val queue = if (source.any { it.mainFile.absolutePath == item.mainFile.absolutePath }) {
                source
            } else {
                listOf(item) + source
            }
            val intent = Intent(context, PlayerActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtras(item.toPlaybackExtras())
                putParcelableArrayListExtra(
                    EXTRA_QUEUE,
                    ArrayList(queue.map { it.toPlaybackExtras() })
                )
            }
            context.startActivity(intent)
        }

        private fun DownloadedMedia.toPlaybackExtras(): Bundle = Bundle().apply {
            putString(EXTRA_FILE, mainFile.absolutePath)
            putString(EXTRA_PROGRESS_FOLDER, folder.absolutePath)
            putString(EXTRA_CAPTIONS, captionsFile?.absolutePath)
            putString(EXTRA_TITLE, title)
            putString(EXTRA_MEDIA_TYPE, mediaType.name)
            putString(EXTRA_THUMBNAIL_FILE, thumbnailFile?.absolutePath)
            putString(EXTRA_THUMBNAIL_URL, thumbnailUrl)
        }
    }
}
