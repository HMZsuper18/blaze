package com.hamzah.blaze

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.data.NewDownload
import com.hamzah.blaze.download.DownloadScheduler
import com.hamzah.blaze.download.Notifications
import com.hamzah.blaze.engine.MediaProbe
import com.hamzah.blaze.engine.SubtitleSelector
import com.hamzah.blaze.engine.YtDlpEngine
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.i18n.trf
import com.hamzah.blaze.ui.PermissionSetupContent
import com.hamzah.blaze.util.Formatters
import com.hamzah.blaze.util.Platform
import com.hamzah.blaze.util.SharedLink
import com.hamzah.blaze.util.CriticalPermissions
import com.hamzah.blaze.util.Storage
import com.hamzah.blaze.util.UrlExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class ShareActivity : ComponentActivity() {
    private var link: SharedLink? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.hamzah.blaze.i18n.BlazeLanguage.init(this)
        link = UrlExtractor.extract(readShareText(intent))
        setContent {
            com.hamzah.blaze.i18n.BlazeLocale {
                com.hamzah.blaze.ui.theme.BlazeTheme {
                    ShareSheet(
                        link = link,
                        onClose = { finish() },
                        onStarted = { finish() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    private fun readShareText(intent: Intent?): String? {
        if (intent == null) return null
        val candidates = listOfNotNull(
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
            intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString(),
            intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        )
        return candidates.joinToString(" ").takeIf { it.isNotBlank() }
    }
}

private sealed interface ShareUiState {
    data object NeedsPermission : ShareUiState
    data object Loading : ShareUiState
    data class Ready(val probe: MediaProbe) : ShareUiState
    data class Error(val message: String) : ShareUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(
    link: SharedLink?,
    onClose: () -> Unit,
    onStarted: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var criticalReady by remember { mutableStateOf(CriticalPermissions.isReady(context)) }
    var state by remember { mutableStateOf<ShareUiState>(ShareUiState.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var loadingTick by remember { mutableIntStateOf(0) }
    var submitting by remember { mutableStateOf(false) }

    var mediaType by remember { mutableStateOf(MediaType.VIDEO) }
    var quality by remember { mutableStateOf<Int?>(null) }
    var wantsCaptions by remember { mutableStateOf(false) }
    var captionLang by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                criticalReady = CriticalPermissions.isReady(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(link, criticalReady, attempt) {
        val shared = link
        if (shared == null) {
            state = ShareUiState.Error(t(context, "No supported YouTube, TikTok or Instagram link was shared."))
            return@LaunchedEffect
        }
        if (!criticalReady) {
            state = ShareUiState.NeedsPermission
            return@LaunchedEffect
        }

        state = ShareUiState.Loading
        try {
            val probe = YtDlpEngine.probe(context, shared.url, shared.platform)
            quality = probe.videoHeights.firstOrNull { it <= 720 }
                ?: probe.videoHeights.firstOrNull { it <= 1080 }
                ?: probe.videoHeights.firstOrNull()
            wantsCaptions = shared.platform == Platform.YOUTUBE && probe.hasCaptions
            captionLang = probe.defaultCaptionLanguage
            mediaType = if (probe.isImagePost) MediaType.IMAGE else {
                if (mediaType == MediaType.IMAGE) MediaType.VIDEO else mediaType
            }
            state = ShareUiState.Ready(probe)
        } catch (canceled: CancellationException) {
            throw canceled
        } catch (error: Throwable) {
            state = ShareUiState.Error(YtDlpEngine.friendlyError(error))
        }
    }

    LaunchedEffect(state) {
        while (state is ShareUiState.Loading) {
            delay(80)
            loadingTick++
        }
    }

    val ready = state as? ShareUiState.Ready

    fun startDownload(probe: MediaProbe) {
        val shared = link ?: return
        if (submitting) return
        submitting = true

        val isYouTube = shared.platform == Platform.YOUTUBE
        val downloadType = if (probe.isImagePost) MediaType.IMAGE else mediaType
        val selection = if (downloadType != MediaType.IMAGE && isYouTube && wantsCaptions) {
            captionLang?.let {
                SubtitleSelector.choose(it, probe.manualSubtitles, probe.automaticCaptions)
            }
        } else {
            null
        }
        val noCaptions = downloadType != MediaType.IMAGE &&
            isYouTube &&
            wantsCaptions &&
            selection == null
        val warning = if (noCaptions) {
            "No Arabic or English captions were available. The download will continue without captions."
        } else {
            null
        }
        val recordId = Downloads.insert(
            NewDownload(
                url = shared.url,
                platform = shared.platform,
                title = probe.title,
                thumbnail = probe.thumbnail,
                mediaType = downloadType,
                quality = if (downloadType == MediaType.VIDEO) quality else null,
                captionsWanted = selection != null,
                captionLang = if (selection != null) captionLang else null,
                captionKey = selection?.key,
                captionAuto = selection?.auto == true,
                warning = warning
            )
        )
        Notifications.queued(context, recordId, probe.title)
        DownloadScheduler.enqueue(context)
        Toast.makeText(context, t(context, "Added to Blaze downloads"), Toast.LENGTH_SHORT).show()
        onStarted()
    }

    fun startQuickDownload() {
        val shared = link ?: return
        if (submitting) return
        submitting = true
        val recordId = Downloads.insert(
            NewDownload(
                url = shared.url,
                platform = shared.platform,
                title = "",
                thumbnail = null,
                mediaType = MediaType.VIDEO,
                quality = 720,
                captionsWanted = shared.platform == Platform.YOUTUBE,
                captionLang = null,
                captionKey = null,
                captionAuto = false,
                warning = null
            )
        )
        Notifications.queued(context, recordId, t(context, "Preparing download…"))
        DownloadScheduler.enqueue(context)
        Toast.makeText(context, t(context, "Added to Blaze downloads"), Toast.LENGTH_SHORT).show()
        onStarted()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClose() }
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { },
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.extraLarge
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = 780.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 4.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_flame),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 20.dp)
                            .size(26.dp)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 56.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Blaze",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (link != null) {
                            Text(
                                link.platform.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Icon(painterResource(R.drawable.ic_cancel), contentDescription = tr("Close"))
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 8.dp)) {
                        when (val current = state) {
                            ShareUiState.NeedsPermission -> PermissionSetupContent(
                                compact = true,
                                onReady = { criticalReady = true }
                            )

                            ShareUiState.Loading -> LoadingState(loadingTick)

                            is ShareUiState.Error -> ErrorState(
                                message = current.message,
                                onRetry = {
                                    if (link != null) attempt++
                                },
                                onClose = onClose,
                                canRetry = link != null
                            )

                            is ShareUiState.Ready -> ReadyState(
                                link = link!!,
                                probe = current.probe,
                                mediaType = mediaType,
                                quality = quality,
                                wantsCaptions = wantsCaptions,
                                captionLang = captionLang,
                                onMediaType = { mediaType = it },
                                onQuality = { quality = it },
                                onCaptions = { wantsCaptions = it },
                                onCaptionLang = { captionLang = it }
                            )
                        }
                    }
                }

                if (ready != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onClose, enabled = !submitting) {
                            Text(tr("Cancel"))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { startDownload(ready.probe) },
                            enabled = !submitting
                        ) {
                            Text(
                                when {
                                    ready.probe.isImagePost -> {
                                        val count = ready.probe.imageCount
                                        if (count == 1) tr("Download photo") else trf("Download %d photos", count)
                                    }
                                    mediaType == MediaType.VIDEO -> tr("Download video")
                                    else -> tr("Download audio")
                                }
                            )
                        }
                    }
                } else if (link != null && state is ShareUiState.Loading) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onClose, enabled = !submitting) {
                            Text(tr("Cancel"))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { startQuickDownload() },
                            enabled = !submitting
                        ) {
                            Text(tr("Download 720p"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingState(tick: Int) {
    val seconds = (tick / 12).coerceAtLeast(0)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .rotate((tick * 11f) % 360f)
        ) {
            CircularProgressIndicator(
                progress = { 0.24f },
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeWidth = 3.dp
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            trf("Reading video… %ds", seconds),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (seconds < 10) tr("Preparing the bundled downloader.") else tr("Still working on the video information."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    canRetry: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Could not read this link"),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 8,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canRetry) {
                Button(onClick = onRetry) {
                    Text(tr("Retry"))
                }
            }
            TextButton(onClick = onClose) {
                Text(tr("Close"))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadyState(
    link: SharedLink,
    probe: MediaProbe,
    mediaType: MediaType,
    quality: Int?,
    wantsCaptions: Boolean,
    captionLang: String?,
    onMediaType: (MediaType) -> Unit,
    onQuality: (Int?) -> Unit,
    onCaptions: (Boolean) -> Unit,
    onCaptionLang: (String?) -> Unit
) {
    val heights = remember(probe) {
        val capped = probe.videoHeights.filter { it <= 1080 }
        if (capped.isNotEmpty()) capped else probe.videoHeights.take(1)
    }
    val isYouTube = link.platform == Platform.YOUTUBE

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!probe.thumbnail.isNullOrBlank()) {
            AsyncImage(
                model = probe.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(178.dp)
                    .clip(MaterialTheme.shapes.large)
            )
            Spacer(Modifier.height(12.dp))
        }

        Text(
            probe.title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (probe.durationSeconds > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                Formatters.duration(probe.durationSeconds),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (probe.isImagePost) {
            Spacer(Modifier.height(16.dp))
            Text(
                if (probe.imageCount == 1) {
                    tr("1 photo will be saved to Blaze.")
                } else {
                    trf("%d photos will be saved to Blaze.", probe.imageCount)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            return@Column
        }

        Spacer(Modifier.height(16.dp))
        Text(
            tr("Download"),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = mediaType == MediaType.VIDEO,
                onClick = { onMediaType(MediaType.VIDEO) },
                label = { Text(tr("Video")) },
                colors = chipColors()
            )
            FilterChip(
                selected = mediaType == MediaType.AUDIO,
                onClick = { onMediaType(MediaType.AUDIO) },
                label = { Text(tr("Audio")) },
                colors = chipColors()
            )
        }

        if (mediaType == MediaType.VIDEO && heights.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                tr("Quality"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            CenteredChipRow {
                heights.forEach { height ->
                    FilterChip(
                        selected = quality == height,
                        onClick = { onQuality(height) },
                        label = { Text("${height}p") },
                        colors = chipColors()
                    )
                }
            }
        }

        if (mediaType == MediaType.AUDIO) {
            Spacer(Modifier.height(14.dp))
            Text(
                tr("Best available audio • M4A"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (isYouTube) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    tr("Captions"),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (!probe.hasCaptions) {
                        tr("Not available for this video")
                    } else if (mediaType == MediaType.AUDIO) {
                        tr("Arabic and English only • used as lyrics")
                    } else {
                        tr("Arabic and English only")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Switch(
                    checked = wantsCaptions && probe.hasCaptions,
                    onCheckedChange = onCaptions,
                    enabled = probe.hasCaptions
                )
            }
            if (wantsCaptions && probe.captionLanguages.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    probe.captionLanguages.forEach { language ->
                        FilterChip(
                            selected = captionLang == language,
                            onClick = { onCaptionLang(language) },
                            label = { Text(if (language == "ar") tr("Arabic") else tr("English")) },
                            colors = chipColors()
                        )
                    }
                }
            }
            if (!probe.hasCaptions) {
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("No Arabic or English captions are available. The download will continue without captions."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

}

@Composable
private fun CenteredChipRow(content: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .widthIn(min = maxWidth),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
)
