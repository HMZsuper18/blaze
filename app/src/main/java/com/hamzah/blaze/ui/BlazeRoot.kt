package com.hamzah.blaze.ui

import android.content.Intent
import android.media.MediaScannerConnection
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.hamzah.blaze.BuildConfig
import com.hamzah.blaze.PlayerActivity
import com.hamzah.blaze.ShareActivity
import com.hamzah.blaze.R
import com.hamzah.blaze.compress.CompressionScheduler
import com.hamzah.blaze.compress.CompressionUiState
import com.hamzah.blaze.compress.DecompressionQueue
import com.hamzah.blaze.compress.DecompressionUiState
import com.hamzah.blaze.compress.MediaCompression
import com.hamzah.blaze.data.CompressionMetadata
import com.hamzah.blaze.data.DownloadRecord
import com.hamzah.blaze.data.ExternalProgressImporter
import com.hamzah.blaze.data.CollectionKind
import com.hamzah.blaze.data.CollectionsStore
import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaCollection
import com.hamzah.blaze.data.DownloadsScanner
import com.hamzah.blaze.data.DownloadStatus
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.data.SnaptubeImporter
import com.hamzah.blaze.download.DownloadScheduler
import com.hamzah.blaze.download.Notifications
import com.hamzah.blaze.engine.YtDlpEngine
import com.hamzah.blaze.i18n.BlazeLanguage
import com.hamzah.blaze.i18n.LocalBlazeArabic
import com.hamzah.blaze.i18n.collectionName
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tf
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.i18n.trf
import com.hamzah.blaze.i18n.trItems
import com.hamzah.blaze.transfer.TRANSFERRED_COLLECTION_ID
import com.hamzah.blaze.transfer.TransferManager
import com.hamzah.blaze.util.CriticalPermissions
import com.hamzah.blaze.util.AudioWaveform
import com.hamzah.blaze.util.FileActions
import com.hamzah.blaze.util.Formatters
import com.hamzah.blaze.util.Storage
import com.hamzah.blaze.util.ThumbnailStore
import com.hamzah.blaze.util.UrlExtractor
import com.hamzah.blaze.util.rememberTrimmedImage
import com.hamzah.blaze.update.UpdateManager
import com.hamzah.blaze.update.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val activeStatuses = setOf(
    DownloadStatus.QUEUED,
    DownloadStatus.PROBING,
    DownloadStatus.DOWNLOADING
)

private enum class BlazeTab(val label: String) {
    Downloads("Media"),
    Collections("Collections")
}

private val PillTabs = listOf(BlazeTab.Downloads, BlazeTab.Collections)

private val MediaSlotWidth = 114.dp
private val MediaSlotHeight = 64.dp

private fun sortedCollections(items: List<MediaCollection>): List<MediaCollection> {
    return items.sortedWith(
        compareBy<MediaCollection>(
            {
                when (it.kind) {
                    CollectionKind.UNCOMPLETED -> 0
                    CollectionKind.UNWATCHED -> 1
                    CollectionKind.SNAPTUBE -> 2
                    CollectionKind.VIDEOS -> 3
                    CollectionKind.PHOTOS -> 4
                    CollectionKind.MUSIC -> 5
                    CollectionKind.TRANSFERRED -> 6
                    CollectionKind.CUSTOM -> 7
                }
            },
            { it.name.lowercase() }
        )
    )
}
private data class UiData(
    val records: List<DownloadRecord>,
    val downloaded: List<DownloadedMedia>,
    val collections: List<MediaCollection>,
    val assignments: Map<String, String>
)

private fun loadUiData(context: android.content.Context): UiData {
    val records = Downloads.listAll()
    val files = DownloadsScanner.scan(context)
    val snaptubeVisible = SnaptubeImporter.isDirectLibraryEnabled(context)
    val seededCollections = CollectionsStore.seed(
        context,
        snaptubeVisible && files.any {
            it.platform == com.hamzah.blaze.util.Platform.SNAPTUBE
        }
    )
    val collections = sortedCollections(
        if (snaptubeVisible) {
            seededCollections
        } else {
            seededCollections.filterNot { it.kind == CollectionKind.SNAPTUBE }
        }
    )
    val merged = ExternalProgressImporter.sync(
        context,
        mergeThumbnails(records, files)
    )
    return UiData(
        records = records,
        downloaded = merged,
        collections = collections,
        assignments = CollectionsStore.assignments(context)
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlazeRoot() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableStateOf(BlazeTab.Downloads) }
    var menuOpen by remember { mutableStateOf(false) }
    var collections by remember { mutableStateOf<List<MediaCollection>>(emptyList()) }
    var assignments by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedCollectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedFolders by remember { mutableStateOf<Set<String>>(emptySet()) }
    var moveTargets by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showNewCollectionForMove by remember { mutableStateOf(false) }
    var showAddLinkDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var showTransfer by rememberSaveable { mutableStateOf(false) }

    fun clearSelection() {
        selectionMode = false
        selectedFolders = emptySet()
        moveTargets = emptySet()
        showMoveDialog = false
        showNewCollectionForMove = false
        showDeleteSelectedDialog = false
    }
    var hasStorage by remember { mutableStateOf(Storage.hasAccess(context)) }
    var criticalReady by remember { mutableStateOf(CriticalPermissions.isReady(context)) }
    var records by remember { mutableStateOf<List<DownloadRecord>>(emptyList()) }
    var downloaded by remember { mutableStateOf<List<DownloadedMedia>>(emptyList()) }
    var uncompressedPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var initialMediaEntranceDone by remember { mutableStateOf(false) }
    var snaptubeVisible by remember { mutableStateOf(SnaptubeImporter.isDirectLibraryEnabled(context)) }
    val compressionState by MediaCompression.state.collectAsState()
    val decompressionState by DecompressionQueue.state.collectAsState()
    val compressedSelectedPaths = remember(downloaded, selectedFolders) {
        if (selectedFolders.isEmpty()) {
            emptyList()
        } else {
            downloaded.filter {
                it.folder.absolutePath in selectedFolders &&
                    CompressionMetadata.isBlazeCompressed(it)
            }.map { it.mainFile.absolutePath }
        }
    }

    fun refresh() {
        scope.launch {
            val data = withContext(Dispatchers.IO) { loadUiData(context) }
            records = data.records
            downloaded = data.downloaded
            collections = data.collections
            assignments = data.assignments
            if (selectedCollectionId != null && collections.none { it.id == selectedCollectionId }) {
                selectedCollectionId = null
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasStorage = Storage.hasAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        TransferManager.completedEvents.collect { refresh() }
    }

    val updateStatus by UpdateManager.status.collectAsState()
    val showUpdateDialog by UpdateManager.showDialog.collectAsState()
    val updateMessage by UpdateManager.message.collectAsState()

    LaunchedEffect(Unit) {
        UpdateManager.checkOnLaunch(context)
    }
    LaunchedEffect(updateMessage) {
        updateMessage?.let {
            Toast.makeText(context, t(context, it), Toast.LENGTH_SHORT).show()
            UpdateManager.consumeMessage()
        }
    }

    LaunchedEffect(criticalReady, hasStorage) {
        if (criticalReady && hasStorage && MediaCompression.hasPending(context)) {
            CompressionScheduler.enqueue(context)
        }
    }

    if (!criticalReady) {
        PermissionsGate(onReady = { criticalReady = true })
        if (showUpdateDialog) {
            UpdateDialog(
                status = updateStatus,
                onDismiss = { UpdateManager.dismissDialog() }
            )
        }
        return
    }

    LaunchedEffect(downloaded.isNotEmpty()) {
        if (downloaded.isNotEmpty() && !initialMediaEntranceDone) {
            delay(900L)
            initialMediaEntranceDone = true
        }
    }

    LaunchedEffect(downloaded, compressionState.active) {
        uncompressedPaths = withContext(Dispatchers.IO) {
            MediaCompression.uncompressedPaths(context, downloaded)
        }
    }

    LaunchedEffect(Unit) {
        delay(1200)
        withContext(Dispatchers.IO) {
            SnaptubeImporter.prepareDirectMode(context)
            ThumbnailStore.migrateLegacy(Storage.root())
            val records = Downloads.listAll()
            val items = DownloadsScanner.scan(context)
            val thumbnails = records.mapNotNull { record ->
                val folder = record.folderPath ?: return@mapNotNull null
                val url = record.thumbnail ?: return@mapNotNull null
                folder to url
            }.toMap()
            items.forEach { item ->
                if (item.thumbnailFile == null) {
                    val url = item.thumbnailUrl ?: thumbnails[item.folder.absolutePath]
                    ThumbnailStore.ensure(
                        item.folder,
                        url,
                        item.sourceUrl,
                        item.mainFile,
                        item.progress?.positionMs
                    )
                }
            }
            items.filter { it.mediaType == MediaType.AUDIO }.forEach { item ->
                runCatching { AudioWaveform.get(item.mainFile) }
            }
        }
        refresh()
    }

    LaunchedEffect(Unit) {
        delay(60_000)
        withContext(Dispatchers.IO) { YtDlpEngine.autoUpdateIfDue(context) }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var tick = 0
            while (true) {
                val refreshAll = tick % 4 == 0
                if (refreshAll) {
                    val data = withContext(Dispatchers.IO) { loadUiData(context) }
                    records = data.records
                    downloaded = data.downloaded
                    collections = data.collections
                    assignments = data.assignments
                    if (selectedCollectionId != null && collections.none { it.id == selectedCollectionId }) {
                        selectedCollectionId = null
                    }
                } else {
                    records = withContext(Dispatchers.IO) { Downloads.listAll() }
                }
                tick++
                delay(1000)
            }
        }
    }

    BackHandler(enabled = !showTransfer && selectionMode) {
        clearSelection()
    }
    BackHandler(enabled = !showTransfer && !selectionMode && selectedCollectionId != null) {
        selectedCollectionId = null
    }
    BackHandler(enabled = !showTransfer && !selectionMode && tab != BlazeTab.Downloads) {
        tab = BlazeTab.Downloads
    }

    if (showTransfer) {
        TransferScreen(
            collections = collections,
            downloaded = downloaded,
            assignments = assignments,
            onClose = {
                showTransfer = false
                refresh()
            },
            onOpenTransferred = {
                showTransfer = false
                selectedCollectionId = TRANSFERRED_COLLECTION_ID
                tab = BlazeTab.Downloads
                refresh()
            }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing
        ) { padding ->
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize()
            ) {
            FadeInOnKey(
                key = tab,
                modifier = Modifier.fillMaxSize(),
                durationMillis = 190
            ) {
            when (tab) {
                BlazeTab.Collections -> {
                    CollectionsScreen(
                        collections = collections,
                        downloaded = downloaded,
                        assignments = assignments,
                        onChanged = { refresh() },
                        onOpenCollection = { id ->
                            selectedCollectionId = id
                            tab = BlazeTab.Downloads
                        }
                    )
                }

                BlazeTab.Downloads -> {
                    DownloadsScreen(
                    records = records,
                    downloaded = downloaded,
                    compressionState = compressionState,
                    decompressionState = decompressionState,
                    collections = collections,
                    assignments = assignments,
                    selectedCollectionId = selectedCollectionId,
                    hasStorage = hasStorage,
                    playInitialEntrance = !initialMediaEntranceDone && downloaded.isNotEmpty(),
                    onSelectCollection = { selectedCollectionId = it },
                    selectionMode = selectionMode,
                    selectedFolders = selectedFolders,
                    onToggleSelected = { item ->
                        val path = item.folder.absolutePath
                        if (!selectionMode) {
                            selectionMode = true
                            selectedFolders = setOf(path)
                        } else {
                            selectedFolders = if (path in selectedFolders) {
                                selectedFolders - path
                            } else {
                                selectedFolders + path
                            }
                            if (selectedFolders.isEmpty()) selectionMode = false
                        }
                    },
                    onAddLink = { showAddLinkDialog = true },
                    onGrantAccess = {
                        runCatching { context.startActivity(Storage.accessSettingsIntent(context)) }
                            .onFailure {
                                Toast.makeText(
                                    context,
                                    t(context, "Open app settings and allow all files access"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                    },
                    onCancel = { record ->
                        Downloads.cancel(record.id)
                        YtDlpEngine.cancel(record.id)
                        runCatching {
                            NotificationManagerCompat.from(context)
                                .cancel(Notifications.PROGRESS_ID)
                        }
                        refresh()
                    },
                    onRetry = { record ->
                        Downloads.retry(record.id)
                        DownloadScheduler.enqueue(context)
                        refresh()
                    },
                    onRemove = { record ->
                        Downloads.remove(record.id)
                        refresh()
                    },
                    onPlay = { record -> FileActions.play(context, record) },
                    onOpenFolder = { record ->
                        record.folderPath?.let { FileActions.openFolder(context, File(it)) }
                            ?: Toast.makeText(context, t(context, "Folder not available"), Toast.LENGTH_SHORT).show()
                    },
                    onPlayDownloaded = { item, playlist ->
                        if (item.mediaType == MediaType.IMAGE) {
                            FileActions.play(context, item)
                        } else {
                            PlayerActivity.start(context, item, playlist)
                        }
                    },
                    onOpenDownloadedFolder = { item -> FileActions.openFolder(context, item.openFolder) },
                    onDeleteDownloaded = { item ->
                        scope.launch {
                            val deleted = deleteDownloadedMedia(context, item)
                            if (deleted) {
                                refresh()
                            } else {
                                Toast.makeText(
                                    context,
                                    t(context, "Could not delete that item"),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                )
            }
            }
            }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            BlazeTopBar(
                selectionMode = selectionMode,
                selectedCount = selectedFolders.size,
                onClearSelection = { clearSelection() },
                tab = tab,
                menuOpen = menuOpen,
                onMenuOpenChange = { menuOpen = it },
                onOpenFolder = { FileActions.openRoot(context) },
                onAddLink = { showAddLinkDialog = true },
                onOpenTransfer = {
                    clearSelection()
                    showTransfer = true
                },
                snaptubeVisible = snaptubeVisible,
                onToggleSnaptube = {
                    val next = !snaptubeVisible
                    SnaptubeImporter.setDirectLibraryEnabled(context, next)
                    snaptubeVisible = next
                    menuOpen = false
                    refresh()
                },
                updateAvailableVersion = UpdateManager.availableVersion(updateStatus),
                onCheckForUpdates = {
                    menuOpen = false
                    UpdateManager.checkManually(context)
                },
                onToggleLanguage = {
                    menuOpen = false
                    BlazeLanguage.toggle(context)
                    Notifications.createChannels(context)
                },
                uncompressedCount = uncompressedPaths.size,
                compressionActive = compressionState.active,
                onCompressAll = {
                    menuOpen = false
                    val added = MediaCompression.enqueueAll(context, uncompressedPaths)
                    val message = when {
                        compressionState.active -> t(context, "Compressing videos in the background")
                        added == 1 -> t(context, "Compressing 1 video in the background")
                        added > 0 -> tf(context, "Compressing %d videos in the background", added)
                        else -> t(context, "Videos are already queued")
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            )
        }

        BottomPill(
            selectedTab = tab,
            onSelectTab = { destination ->
                if (tab != destination) {
                    clearSelection()
                    tab = destination
                }
            },
            selectionCount = if (selectionMode) selectedFolders.size else 0,
            onClearSelection = { clearSelection() },
            onDeleteSelection = { showDeleteSelectedDialog = true },
            onMoveSelection = {
                moveTargets = selectedFolders
                showMoveDialog = true
            },
            decompressCount = compressedSelectedPaths.size,
            decompressEnabled = !compressionState.active && !decompressionState.active,
            onDecompressSelection = {
                val targets = downloaded.filter {
                    it.folder.absolutePath in selectedFolders &&
                        CompressionMetadata.isBlazeCompressed(it)
                }
                if (targets.isNotEmpty()) {
                    val added = DecompressionQueue.enqueue(
                        context,
                        targets.map { it.mainFile.absolutePath }
                    )
                    Toast.makeText(
                        context,
                        when {
                            added == 1 -> t(context, "Making 1 video compatible in the background")
                            added > 0 -> tf(context, "Making %d videos compatible in the background", added)
                            else -> t(context, "Videos are already queued")
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                    clearSelection()
                }
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    if (showAddLinkDialog) {
        AddLinkDialog(
            onDismiss = { showAddLinkDialog = false },
            onContinue = { url ->
                showAddLinkDialog = false
                val intent = Intent(context, ShareActivity::class.java).apply {
                    putExtra(Intent.EXTRA_TEXT, url)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        )
    }

    if (showDeleteSelectedDialog) {
        val selectedItems = downloaded.filter {
            it.folder.absolutePath in selectedFolders
        }
        val directCount = selectedItems.count { it.directSource }
        AlertDialog(
            onDismissRequest = { showDeleteSelectedDialog = false },
            title = {
                Text(
                    if (selectedItems.size == 1) {
                        tr("Delete this item?")
                    } else {
                        trf("Delete %d items?", selectedItems.size)
                    }
                )
            },
            text = {
                Text(
                    if (directCount > 0) {
                        trf(
                            "This permanently deletes the selected media. %d SnapTube item(s) will also delete their original file and captions. This cannot be undone.",
                            directCount
                        )
                    } else {
                        tr("This permanently deletes the selected media and captions. This cannot be undone.")
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteSelectedDialog = false
                        scope.launch {
                            var deleted = 0
                            withContext(Dispatchers.IO) {
                                for (item in selectedItems) {
                                    if (deleteDownloadedMedia(context, item)) deleted++
                                }
                            }
                            clearSelection()
                            refresh()
                            Toast.makeText(
                                context,
                                if (deleted == selectedItems.size) {
                                    tf(context, "Deleted %d item(s)", deleted)
                                } else {
                                    tf(context, "Deleted %d of %d item(s)", deleted, selectedItems.size)
                                },
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(tr("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedDialog = false }) {
                    Text(tr("Cancel"))
                }
            }
        )
    }

    if (showMoveDialog) {
        val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
        ModalBottomSheet(
            onDismissRequest = { showMoveDialog = false },
            sheetState = sheetState
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    trf("Move %d item(s)", moveTargets.size),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                Text(
                    tr("No collection"),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            moveTargets.forEach {
                                CollectionsStore.assign(context, it, null)
                            }
                            showMoveDialog = false
                            clearSelection()
                            refresh()
                        }
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                )
                collections
                    .filter {
                        it.kind != CollectionKind.UNCOMPLETED &&
                            it.kind != CollectionKind.UNWATCHED
                    }
                    .forEach { collection ->
                        Text(
                            collectionName(collection.name, collection.kind.name),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    moveTargets.forEach {
                                        CollectionsStore.assign(context, it, collection.id)
                                    }
                                    showMoveDialog = false
                                    clearSelection()
                                    refresh()
                                }
                                .padding(horizontal = 24.dp, vertical = 16.dp)
                        )
                    }
                Text(
                    tr("New collection…"),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoveDialog = false
                            showNewCollectionForMove = true
                        }
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        }
    }

    if (showUpdateDialog) {
        UpdateDialog(
            status = updateStatus,
            onDismiss = { UpdateManager.dismissDialog() }
        )
    }

    if (showNewCollectionForMove) {
        var newName by remember { mutableStateOf("") }
        var newError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showNewCollectionForMove = false },
            title = { Text(tr("New collection")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = {
                            newName = it
                            newError = null
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        label = { Text(tr("Name")) }
                    )
                    if (newError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            newError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val created = CollectionsStore.create(context, newName, collections)
                        if (created == null) {
                            newError = t(context, "That name is already used.")
                        } else {
                            moveTargets.forEach {
                                CollectionsStore.assign(context, it, created.id)
                            }
                            showNewCollectionForMove = false
                            clearSelection()
                            refresh()
                        }
                    }
                ) {
                    Text(tr("Create and move"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewCollectionForMove = false }) {
                    Text(tr("Cancel"))
                }
            }
        )
    }
}

@Composable
private fun DownloadsScreen(
    records: List<DownloadRecord>,
    downloaded: List<DownloadedMedia>,
    compressionState: CompressionUiState,
    decompressionState: DecompressionUiState,
    collections: List<MediaCollection>,
    assignments: Map<String, String>,
    selectedCollectionId: String?,
    hasStorage: Boolean,
    playInitialEntrance: Boolean,
    onSelectCollection: (String?) -> Unit,
    selectionMode: Boolean,
    selectedFolders: Set<String>,
    onToggleSelected: (DownloadedMedia) -> Unit,
    onAddLink: () -> Unit,
    onGrantAccess: () -> Unit,
    onCancel: (DownloadRecord) -> Unit,
    onRetry: (DownloadRecord) -> Unit,
    onRemove: (DownloadRecord) -> Unit,
    onPlay: (DownloadRecord) -> Unit,
    onOpenFolder: (DownloadRecord) -> Unit,
    onPlayDownloaded: (DownloadedMedia, List<DownloadedMedia>) -> Unit,
    onOpenDownloadedFolder: (DownloadedMedia) -> Unit,
    onDeleteDownloaded: (DownloadedMedia) -> Unit
) {
    val selectedCollection = collections.firstOrNull { it.id == selectedCollectionId }
    val isTransferred = selectedCollection?.kind == CollectionKind.TRANSFERRED
    val active = if (isTransferred) emptyList() else records.filter { it.status in activeStatuses }
    val failed = if (isTransferred) emptyList() else records.filter {
        it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELED
    }
    val visibleDownloaded = when {
        selectedCollectionId == null -> downloaded
        selectedCollection?.kind == CollectionKind.UNCOMPLETED -> downloaded
            .filter { it.mediaType == MediaType.VIDEO && it.progress?.isResumable == true }
            .sortedByDescending { it.progress?.updatedAt ?: 0L }
        selectedCollection?.kind == CollectionKind.UNWATCHED -> downloaded
            .filter { it.mediaType == MediaType.VIDEO && it.progress?.hasProgress != true }
        else -> downloaded.filter {
            CollectionsStore.collectionFor(it, collections, assignments) == selectedCollectionId
        }
    }
    fun playlistFor(item: DownloadedMedia): List<DownloadedMedia> {
        return visibleDownloaded.filter { it.mediaType == item.mediaType }
    }
    fun playItem(item: DownloadedMedia) {
        if (selectionMode) onToggleSelected(item) else onPlayDownloaded(item, playlistFor(item))
    }
    var deleteTarget by remember { mutableStateOf<DownloadedMedia?>(null) }
    var gridMode by rememberSaveable { mutableStateOf(false) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(if (gridMode) 2 else 1),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 72.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!hasStorage) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                StoragePermissionCard(onGrantAccess)
            }
        }

        if (decompressionState.active) {
            item(key = "decompression-banner", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.animateItem()) {
                    DecompressionBanner(decompressionState)
                }
            }
        }

        if (compressionState.active) {
            item(key = "compression-banner", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.animateItem()) {
                    CompressionBanner(compressionState)
                }
            }
        }

        val populatedCollections = collections.filter {
            CollectionsStore.itemCount(it, downloaded, collections, assignments) > 0
        }
        if (populatedCollections.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                CollectionFilterRow(
                    collections = populatedCollections,
                    selected = selectedCollectionId,
                    onSelect = onSelectCollection
                )
            }
        }

        if (active.isEmpty() && failed.isEmpty() && visibleDownloaded.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (selectedCollectionId != null) {
                    Text(
                        tr("No media in this collection."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp)
                    )
                } else {
                    EmptyState(onAddLink = onAddLink)
                }
            }
        }

        if (active.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(tr("Downloading"))
            }
            gridItems(
                active,
                key = { it.id },
                span = { GridItemSpan(maxLineSpan) },
                contentType = { "download" }
            ) { record ->
                DownloadCard(
                    record = record,
                    modifier = Modifier.animateItem(),
                    onCancel = { onCancel(record) },
                    onRetry = { onRetry(record) },
                    onRemove = { onRemove(record) },
                    onPlay = { onPlay(record) },
                    onOpenFolder = { onOpenFolder(record) }
                )
            }
        }

        if (failed.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.height(8.dp))
                SectionHeader(tr("Failed"))
            }
            gridItems(
                failed,
                key = { it.id },
                span = { GridItemSpan(maxLineSpan) },
                contentType = { "download" }
            ) { record ->
                DownloadCard(
                    record = record,
                    modifier = Modifier.animateItem(),
                    onCancel = { onCancel(record) },
                    onRetry = { onRetry(record) },
                    onRemove = { onRemove(record) },
                    onPlay = { onPlay(record) },
                    onOpenFolder = { onOpenFolder(record) }
                )
            }
        }

        if (visibleDownloaded.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.height(8.dp))
                SectionHeader(tr("Downloaded")) {
                    ViewModeSwitch(
                        gridMode = gridMode,
                        onList = { gridMode = false },
                        onGrid = { gridMode = true }
                    )
                }
            }
            val grouped = visibleDownloaded.groupBy { it.mediaType }
            val splitSections = isTransferred && grouped.count { it.value.isNotEmpty() } > 1
            if (splitSections) {
                for (type in listOf(MediaType.IMAGE, MediaType.AUDIO, MediaType.VIDEO)) {
                    val sectionItems = grouped[type].orEmpty()
                    if (sectionItems.isEmpty()) continue
                    item(key = "transferred-section-$type", span = { GridItemSpan(maxLineSpan) }) {
                        TransferredTypeSectionHeader(
                            title = when (type) {
                                MediaType.IMAGE -> tr("Photos")
                                MediaType.AUDIO -> tr("Music")
                                MediaType.VIDEO -> tr("Videos")
                            }
                        )
                    }
                    gridItemsIndexed(
                        sectionItems,
                        key = { _, item -> item.folder.absolutePath },
                        contentType = { _, _ -> "downloaded-$type" }
                    ) { index, item ->
                        DownloadedCardSwitch(
                            item = item,
                            gridMode = gridMode,
                            selected = item.folder.absolutePath in selectedFolders,
                            modifier = Modifier.animateItem(),
                            playEntrance = playInitialEntrance,
                            entranceIndex = index,
                            onPlay = { playItem(item) },
                            onMove = { onToggleSelected(item) },
                            onOpenFolder = { onOpenDownloadedFolder(item) },
                            onDelete = { deleteTarget = item }
                        )
                    }
                }
            } else {
                gridItemsIndexed(
                    visibleDownloaded,
                    key = { _, item -> item.folder.absolutePath },
                    contentType = { _, _ -> "downloaded" }
                ) { index, item ->
                    DownloadedCardSwitch(
                        item = item,
                        gridMode = gridMode,
                        selected = item.folder.absolutePath in selectedFolders,
                        modifier = Modifier.animateItem(),
                        playEntrance = playInitialEntrance,
                        entranceIndex = index,
                        onPlay = { playItem(item) },
                        onMove = { onToggleSelected(item) },
                        onOpenFolder = { onOpenDownloadedFolder(item) },
                        onDelete = { deleteTarget = item }
                    )
                }
            }
        }
    }

    val target = deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(if (target.directSource) tr("Delete this SnapTube item?") else tr("Delete this video?")) },
            text = {
                Text(
                    if (target.directSource) {
                        tr("This permanently deletes the original SnapTube file and its captions. This cannot be undone.")
                    } else {
                        tr("This permanently deletes the video, audio and captions in this item. This cannot be undone.")
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDownloaded(target)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(tr("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(tr("Cancel"))
                }
            }
        )
    }
}

@Composable
private fun DownloadedCardSwitch(
    item: DownloadedMedia,
    gridMode: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    playEntrance: Boolean = false,
    entranceIndex: Int = 0,
    onPlay: () -> Unit,
    onMove: () -> Unit,
    onOpenFolder: () -> Unit,
    onDelete: () -> Unit
) {
    val entrance = remember { Animatable(if (playEntrance) 0f else 1f) }
    LaunchedEffect(playEntrance) {
        if (playEntrance) {
            delay(minOf(entranceIndex, 8) * 45L)
            entrance.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)
            )
        } else if (entrance.value < 1f) {
            entrance.snapTo(1f)
        }
    }
    val density = LocalDensity.current
    val slidePx = with(density) { 18.dp.toPx() }
    Box(
        modifier = modifier.graphicsLayer {
            alpha = entrance.value
            translationY = (1f - entrance.value) * slidePx
        }
    ) {
        FadeInOnKey(
            key = gridMode,
            durationMillis = 180
        ) {
            if (gridMode) {
                DownloadedGridCard(
                    item = item,
                    selected = selected,
                    onPlay = onPlay,
                    onMove = onMove,
                    onOpenFolder = onOpenFolder,
                    onDelete = onDelete
                )
            } else {
                DownloadedCard(
                    item = item,
                    selected = selected,
                    onPlay = onPlay,
                    onMove = onMove,
                    onOpenFolder = onOpenFolder,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun TransferredTypeSectionHeader(title: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun CollectionFilterRow(
    collections: List<MediaCollection>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val chipColors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(tr("All")) },
            shape = CircleShape,
            colors = chipColors
        )
        collections.forEach { collection ->
            FilterChip(
                selected = selected == collection.id,
                onClick = { onSelect(collection.id) },
                label = { Text(collectionName(collection.name, collection.kind.name)) },
                shape = CircleShape,
                colors = chipColors
            )
        }
    }
}

@Composable
private fun StoragePermissionCard(onGrantAccess: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    tr("Storage access needed"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                tr("Blaze writes downloads to its own folder on your storage. Android needs “All files access” for that folder."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onGrantAccess) {
                Text(tr("Grant access"))
            }
        }
    }
}

@Composable
private fun EmptyState(onAddLink: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 90.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(18.dp)
                    .size(40.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            tr("Nothing downloaded yet"),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Share a link to Blaze or add one here.\nPick video or audio, quality and captions, then download."),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAddLink) {
            Text(tr("Add a link"))
        }
    }
}

@Composable
private fun AddLinkDialog(
    onDismiss: () -> Unit,
    onContinue: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = remember {
        context.getSystemService(android.content.ClipboardManager::class.java)
    }
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Add a link")) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        error = null
                    },
                    singleLine = false,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.large,
                    label = { Text(tr("Link")) },
                    placeholder = { Text(tr("Paste a URL")) },
                    isError = error != null
                )
                if (error == null) {
                    Text(
                        tr("Supports YouTube, TikTok and Instagram links."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        clipboard?.primaryClip
                            ?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)
                            ?.text
                            ?.toString()
                            ?.let {
                                value = it
                                error = null
                            }
                    }
                ) {
                    Text(tr("Paste from clipboard"))
                }
                if (error != null) {
                    Text(
                        error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val link = UrlExtractor.extract(value)
                    if (link == null) {
                        error = t(context, "That is not a supported link.")
                    } else {
                        onContinue(link.url)
                    }
                }
            ) {
                Text(tr("Continue"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel"))
            }
        }
    )
}

@Composable
private fun SectionHeader(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

@Composable
private fun ViewModeSwitch(
    gridMode: Boolean,
    onList: () -> Unit,
    onGrid: () -> Unit
) {
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !gridMode,
            onClick = onList,
            shape = CircleShape,
            label = { Text(tr("List")) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_list),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            },
            colors = chipColors
        )
        FilterChip(
            selected = gridMode,
            onClick = onGrid,
            shape = CircleShape,
            label = { Text(tr("Grid")) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_grid),
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                )
            },
            colors = chipColors
        )
    }
}

@Composable
private fun DownloadCard(
    record: DownloadRecord,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onPlay: () -> Unit,
    onOpenFolder: () -> Unit
) {
    val active = record.status in activeStatuses
    val thumbnailModel = rememberTrimmedImage(record.thumbnail)
    Card(
        modifier = modifier
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(MediaSlotWidth)
                        .height(MediaSlotHeight),
                    contentAlignment = Alignment.Center
                ) {
                    if (!record.thumbnail.isNullOrBlank()) {
                        AsyncImage(
                            model = thumbnailModel,
                            contentDescription = null,
                            contentScale = if (record.mediaType == MediaType.AUDIO) {
                                ContentScale.Crop
                            } else {
                                ContentScale.Fit
                            },
                            modifier = if (record.mediaType == MediaType.AUDIO) {
                                Modifier
                                    .size(MediaSlotHeight)
                                    .clip(MaterialTheme.shapes.medium)
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .clip(MaterialTheme.shapes.medium)
                            }
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        record.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        buildString {
                            append(record.platform.label)
                            append(" • ")
                            append(
                                when (record.mediaType) {
                                    MediaType.VIDEO -> tr("Video")
                                    MediaType.AUDIO -> tr("Audio")
                                    MediaType.IMAGE -> tr("Photos")
                                }
                            )
                            if (record.mediaType == MediaType.VIDEO && record.quality != null) {
                                append(" ")
                                append(record.quality)
                                append("p")
                            }
                            if (record.captionsWanted && record.captionLang != null) {
                                append(" • ")
                                append(if (record.captionLang == "ar") tr("Arabic SRT") else tr("English SRT"))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        statusText(record),
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor(record.status)
                    )
                }
            }

            if (active) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlazeProgressBar(
                        progress = record.progress,
                        indeterminate = record.status != DownloadStatus.DOWNLOADING || record.progress <= 0,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(2.dp))
                    IconAction(
                        painter = painterResource(R.drawable.ic_cancel),
                        description = tr("Cancel download"),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = onCancel
                    )
                }
            }

            val message = when {
                record.status == DownloadStatus.FAILED -> record.error
                record.warning != null -> record.warning
                else -> null
            }
            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(message),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (record.status == DownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val file = Notifications.fileFor(record)
            if (record.status == DownloadStatus.COMPLETED && file != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    Formatters.bytes(file.length()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!active) {
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (record.status == DownloadStatus.COMPLETED) {
                        IconAction(
                            painter = painterResource(R.drawable.ic_play),
                            description = tr("Play"),
                            onClick = onPlay
                        )
                        IconAction(
                            painter = painterResource(R.drawable.ic_folder),
                            description = tr("Open folder"),
                            onClick = onOpenFolder
                        )
                    }
                    if (record.status == DownloadStatus.FAILED || record.status == DownloadStatus.CANCELED) {
                        IconAction(
                            painter = painterResource(R.drawable.ic_retry),
                            description = tr("Retry"),
                            onClick = onRetry
                        )
                    }
                    IconAction(
                        painter = painterResource(R.drawable.ic_cancel),
                        description = tr("Remove from list"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onRemove
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadedCard(
    item: DownloadedMedia,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onMove: () -> Unit,
    onOpenFolder: () -> Unit,
    onDelete: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = tween(260),
        label = "cardContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(260),
        label = "cardContent"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = tween(240),
        label = "cardBorder"
    )
    Card(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onMove
            ),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(2.dp, borderColor)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            MediaArt(item)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        buildString {
                            if (item.platform.label.isNotBlank()) {
                                append(item.platform.label)
                                append(" • ")
                            }
                            append(
                                when (item.mediaType) {
                                    MediaType.VIDEO -> tr("Video")
                                    MediaType.AUDIO -> tr("Audio")
                                    MediaType.IMAGE -> tr("Photos")
                                }
                            )
                            append(" • ")
                            append(Formatters.bytes(item.size))
                            if (item.mediaType == MediaType.IMAGE && item.imageCount > 0) {
                                append(" • ")
                                append(item.imageCount)
                                append(tr(" photos"))
                            }
                            if (item.captionsFile != null) append(" • ")
                            if (item.captionsFile != null) append(tr("Captions"))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconAction(
                        painter = painterResource(R.drawable.ic_folder),
                        description = tr("Open folder"),
                        tint = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        onClick = onOpenFolder,
                        size = 32.dp
                    )
                    IconAction(
                        painter = painterResource(R.drawable.ic_delete),
                        description = tr("Delete video"),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = onDelete,
                        size = 32.dp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadedGridCard(
    item: DownloadedMedia,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onMove: () -> Unit,
    onOpenFolder: () -> Unit,
    onDelete: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        animationSpec = tween(260),
        label = "gridCardContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(260),
        label = "gridCardContent"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = tween(240),
        label = "gridCardBorder"
    )
    Card(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onMove
            ),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(2.dp, borderColor)
    ) {
        Column {
            MediaArt(item, wide = true)
            Column(Modifier.padding(10.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        if (item.platform.label.isNotBlank()) {
                            append(item.platform.label)
                            append(" • ")
                        }
                        append(
                            when (item.mediaType) {
                                MediaType.VIDEO -> tr("Video")
                                MediaType.AUDIO -> tr("Audio")
                                MediaType.IMAGE -> tr("Photos")
                            }
                        )
                        append(" • ")
                        append(Formatters.bytes(item.size))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconAction(
                        painter = painterResource(R.drawable.ic_folder),
                        description = tr("Open folder"),
                        tint = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        onClick = onOpenFolder,
                        size = 32.dp
                    )
                    IconAction(
                        painter = painterResource(R.drawable.ic_delete),
                        description = tr("Delete video"),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = onDelete,
                        size = 32.dp
                    )
                }
            }
        }
    }
}

@Composable
internal fun MediaArt(item: DownloadedMedia, wide: Boolean = false) {
    val shape = MaterialTheme.shapes.medium
    var failedModel by remember(item.folder.absolutePath) { mutableStateOf<Any?>(null) }
    val model by produceState<Any?>(
        initialValue = item.thumbnailFile ?: item.thumbnailUrl,
        item.folder.absolutePath,
        item.thumbnailFile,
        item.thumbnailUrl,
        item.progress?.positionMs,
        item.progress?.updatedAt,
        failedModel
    ) {
        val ensured = withContext(Dispatchers.IO) {
            ThumbnailStore.ensure(
                item.folder,
                null,
                item.sourceUrl,
                item.mainFile,
                item.progress?.positionMs
            )
        }
        if (ensured != null) {
            value = ensured
        } else if (value === failedModel) {
            value = null
        }
    }
    val broken = model != null && model === failedModel
    val imageModel = rememberTrimmedImage(model)

    val progress = item.progress
    Box(
        modifier = if (wide) {
            Modifier
                .fillMaxWidth()
                .height(112.dp)
        } else {
            Modifier
                .width(MediaSlotWidth)
                .height(MediaSlotHeight)
        },
        contentAlignment = Alignment.Center
    ) {
        if (model != null && !broken) {
            AsyncImage(
                model = imageModel,
                contentDescription = null,
                contentScale = if (item.mediaType == MediaType.AUDIO) {
                    ContentScale.Crop
                } else {
                    ContentScale.Fit
                },
                modifier = if (item.mediaType == MediaType.AUDIO) {
                    Modifier
                        .size(if (wide) 112.dp else MediaSlotHeight)
                        .clip(shape)
                } else {
                    Modifier
                        .fillMaxSize()
                        .clip(shape)
                },
                onError = { failedModel = model }
            )
        } else if (item.mediaType == MediaType.AUDIO) {
            AudioBars(item, width = if (wide) 112.dp else MediaSlotHeight, height = if (wide) 112.dp else MediaSlotHeight)
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_play),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }

        if (item.mediaType == MediaType.VIDEO && progress != null && progress.hasProgress) {
            val animatedWatched by animateFloatAsState(
                targetValue = progress.fraction,
                animationSpec = tween(450, easing = FastOutSlowInEasing),
                label = "watchedProgress"
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        horizontal = if (wide) 12.dp else 8.dp,
                        vertical = if (wide) 10.dp else 6.dp
                    )
                    .fillMaxWidth()
                    .height(if (wide) 5.dp else 4.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedWatched)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

private fun mergeThumbnails(
    records: List<DownloadRecord>,
    files: List<DownloadedMedia>
): List<DownloadedMedia> {
    val thumbnails = records.mapNotNull { record ->
        val folder = record.folderPath ?: return@mapNotNull null
        val thumbnail = record.thumbnail ?: return@mapNotNull null
        folder to thumbnail
    }.toMap()
    if (thumbnails.isEmpty()) return files
    return files.map { item ->
        if (item.thumbnailUrl == null) {
            val fromDb = thumbnails[item.folder.absolutePath]
            if (fromDb != null) item.copy(thumbnailUrl = fromDb) else item
        } else {
            item
        }
    }
}

@Composable
private fun AudioBars(item: DownloadedMedia, width: Dp = 96.dp, height: Dp = 64.dp) {
    val fallback = remember(item.mainFile.absolutePath) {
        AudioWaveform.placeholder(item.mainFile)
    }
    val amplitudes by produceState(
        initialValue = fallback,
        item.mainFile.absolutePath,
        item.lastModified
    ) {
        value = AudioWaveform.get(item.mainFile)
    }
    Row(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 7.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        amplitudes.forEachIndexed { index, amplitude ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(amplitude.coerceIn(0.08f, 1f))
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(
                        if (index % 4 == 0) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
            )
        }
    }
}

@Composable
private fun BlazeProgressBar(
    progress: Int,
    indeterminate: Boolean,
    modifier: Modifier = Modifier
) {
    BlazeLinearProgress(
        progress = if (indeterminate) null else (progress / 100f).coerceIn(0f, 1f),
        modifier = modifier,
        height = 6.dp
    )
}

@Composable
private fun IconAction(
    painter: Painter,
    description: String,
    tint: Color? = null,
    onClick: () -> Unit,
    size: Dp = 40.dp
) {
    IconButton(onClick = onClick, modifier = Modifier.size(size)) {
        Icon(
            painter = painter,
            contentDescription = description,
            tint = tint ?: MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(size * 0.58f)
        )
    }
}

private suspend fun deleteDownloadedMedia(
    context: android.content.Context,
    item: DownloadedMedia
): Boolean = withContext(Dispatchers.IO) {
    val deleted = if (item.directSource) {
        val mainDeleted = !item.mainFile.exists() ||
            runCatching { item.mainFile.delete() }.getOrDefault(false)
        if (mainDeleted) {
            item.captionsFile?.let { caption ->
                runCatching { caption.delete() }
                runCatching {
                    caption.parentFile
                        ?.takeIf { it.listFiles().isNullOrEmpty() }
                        ?.delete()
                }
            }
            item.folder.deleteRecursively()
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(item.mainFile.absolutePath),
                    null,
                    null
                )
            }
        }
        mainDeleted
    } else {
        item.folder.deleteRecursively()
    }
    if (deleted) {
        ThumbnailStore.delete(item.folder)
        Downloads.deleteByFolderPath(item.folder.absolutePath)
        CollectionsStore.assign(context, item.folder.absolutePath, null)
    }
    deleted
}

@Composable
private fun statusText(record: DownloadRecord): String {
    val preparing = if (record.mediaType == MediaType.IMAGE) tr("Preparing photos…") else tr("Preparing video…")
    return when (record.status) {
        DownloadStatus.QUEUED -> tr("Queued")
        DownloadStatus.PROBING -> preparing
        DownloadStatus.DOWNLOADING -> when {
            record.progress <= 0 -> tr("Connecting…")
            record.progress >= 95 -> tr("Finishing…")
            else -> trf("Downloading… %d%%", record.progress)
        }
        DownloadStatus.COMPLETED -> tr("Completed")
        DownloadStatus.FAILED -> tr("Failed")
        DownloadStatus.CANCELED -> tr("Canceled")
    }
}

@Composable
private fun statusColor(status: DownloadStatus): Color {
    return when (status) {
        DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.tertiary
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadStatus.CANCELED -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
}

@Composable
private fun FadeInOnKey(
    key: Any?,
    modifier: Modifier = Modifier,
    durationMillis: Int = 180,
    content: @Composable () -> Unit
) {
    // A lightweight fade-in for the new content only. Keeping one composition
    // avoids Crossfade/AnimatedContent clipping and avoids composing two heavy
    // screens (or two copies of every card) at the same time.
    val alpha = remember(key) { Animatable(0f) }
    LaunchedEffect(alpha) {
        alpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = durationMillis,
                easing = FastOutSlowInEasing
            )
        )
    }
    Box(
        modifier = modifier.graphicsLayer { this.alpha = alpha.value }
    ) {
        content()
    }
}

@Composable
private fun BottomPill(
    selectedTab: BlazeTab,
    onSelectTab: (BlazeTab) -> Unit,
    selectionCount: Int,
    onClearSelection: () -> Unit,
    onDeleteSelection: () -> Unit,
    onMoveSelection: () -> Unit,
    decompressCount: Int,
    decompressEnabled: Boolean,
    onDecompressSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selecting = selectionCount > 0
    val density = LocalDensity.current
    var navWidth by remember { mutableStateOf<Dp?>(null) }
    val decompressActive = decompressEnabled && decompressCount > 0
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                )
            )
            .padding(horizontal = 12.dp)
            .padding(bottom = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        val pillWidth by animateDpAsState(
            targetValue = if (selecting) maxWidth else (navWidth ?: 320.dp),
            animationSpec = tween(
                durationMillis = 300,
                easing = FastOutSlowInEasing
            ),
            label = "selectionPillWidth"
        )
        val navAlpha by animateFloatAsState(
            targetValue = if (selecting) 0f else 1f,
            animationSpec = tween(
                durationMillis = 120,
                delayMillis = if (selecting) 0 else 180,
                easing = FastOutSlowInEasing
            ),
            label = "selectionPillNavAlpha"
        )
        val selectionAlpha by animateFloatAsState(
            targetValue = if (selecting) 1f else 0.01f,
            animationSpec = tween(
                durationMillis = 150,
                delayMillis = if (selecting) 150 else 0,
                easing = FastOutSlowInEasing
            ),
            label = "selectionPillActionsAlpha"
        )
        // The pill background animates its width from both sides around the
        // centre. The content lives outside the background clip and fades in
        // only after the surface is wide enough, so buttons never get cropped.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .width(pillWidth)
                    .height(66.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 3.dp,
                shadowElevation = 8.dp
            ) {}
            if (navAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .height(66.dp)
                        .graphicsLayer { alpha = navAlpha },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .onSizeChanged { size ->
                                if (!selecting && size.width > 0) {
                                    val measured = with(density) { size.width.toDp() }
                                    if (navWidth != measured) navWidth = measured
                                }
                            }
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PillTabs.forEach { destination ->
                            val selected = selectedTab == destination
                            val pillColor by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color.Transparent
                                },
                                animationSpec = tween(260, easing = FastOutSlowInEasing),
                                label = "navPillColor"
                            )
                            val itemColor by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                label = "navItemColor"
                            )
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onSelectTab(destination) }
                                    .background(pillColor)
                                    .padding(horizontal = 26.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (destination == BlazeTab.Downloads) {
                                            R.drawable.ic_media
                                        } else {
                                            R.drawable.ic_folder
                                        }
                                    ),
                                    contentDescription = null,
                                    tint = itemColor,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    tr(destination.label),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        lineHeight = 1.6.em,
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.None
                                        ),
                                        textAlign = TextAlign.Center
                                    ),
                                    color = itemColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
            if (selectionAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(66.dp)
                        .graphicsLayer { alpha = selectionAlpha },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp)
                            .height(50.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PillAction(
                            icon = R.drawable.ic_cancel,
                            label = "Cancel",
                            onClick = onClearSelection,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$selectionCount",
                            modifier = Modifier
                                .widthIn(min = 28.dp)
                                .padding(horizontal = 2.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                        Spacer(Modifier.weight(1f))
                        PillAction(
                            icon = R.drawable.ic_uncompress,
                            label = "Decompress",
                            onClick = onDecompressSelection,
                            enabled = decompressActive,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        PillAction(
                            icon = R.drawable.ic_delete,
                            label = "Delete",
                            onClick = onDeleteSelection,
                            enabled = selectionCount > 0,
                            tint = MaterialTheme.colorScheme.error
                        )
                        PillAction(
                            icon = R.drawable.ic_move,
                            label = "Move",
                            onClick = onMoveSelection,
                            enabled = selectionCount > 0,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PillAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified
) {
    val base = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint
    val shown = if (enabled) base else base.copy(alpha = 0.38f)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = shown,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun CompressionBanner(state: CompressionUiState) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_compress),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    tr("Compressing videos to HEVC"),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${state.overallProgress}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(8.dp))
            BlazeLinearProgress(
                progress = state.overallProgress / 100f,
                modifier = Modifier.fillMaxWidth(),
                height = 6.dp
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildList {
                        add(state.currentTitle ?: tr("Preparing…"))
                        if (state.total > 0) {
                            add(
                                trf(
                                    "%d of %d",
                                    (state.processed + 1).coerceAtMost(state.total),
                                    state.total
                                )
                            )
                        }
                        if (state.savedBytes > 0) {
                            add(trf("saved %s", Formatters.bytes(state.savedBytes)))
                        }
                    }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { MediaCompression.cancel(context) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(tr("Cancel"))
                }
            }
        }
    }
}

@Composable
private fun DecompressionBanner(state: DecompressionUiState) {
    val context = LocalContext.current
    Card(
        modifier = Modifier
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_compress),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    tr("Making videos compatible"),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${state.overallProgress}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(8.dp))
            BlazeLinearProgress(
                progress = state.overallProgress / 100f,
                modifier = Modifier.fillMaxWidth(),
                height = 6.dp
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildList {
                        add(state.currentTitle ?: tr("Preparing…"))
                        if (state.total > 0) {
                            add(
                                trf(
                                    "%d of %d",
                                    (state.processed + 1).coerceAtMost(state.total),
                                    state.total
                                )
                            )
                        }
                    }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { DecompressionQueue.cancel(context) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(tr("Cancel"))
                }
            }
        }
    }
}

@Composable
private fun BlazeTopBar(
    selectionMode: Boolean,
    selectedCount: Int,
    onClearSelection: () -> Unit,
    tab: BlazeTab,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onOpenFolder: () -> Unit,
    onAddLink: () -> Unit,
    onOpenTransfer: () -> Unit,
    snaptubeVisible: Boolean,
    onToggleSnaptube: () -> Unit,
    updateAvailableVersion: String?,
    onCheckForUpdates: () -> Unit,
    onToggleLanguage: () -> Unit,
    uncompressedCount: Int,
    compressionActive: Boolean,
    onCompressAll: () -> Unit
) {
    val barInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
    )
    val isArabic = LocalBlazeArabic.current
    FadeInOnKey(
        key = selectionMode,
        modifier = Modifier.fillMaxWidth(),
        durationMillis = 170
    ) {
    if (selectionMode) {
        TopAppBar(
            windowInsets = barInsets,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            navigationIcon = {
                IconButton(onClick = onClearSelection) {
                    Icon(painterResource(R.drawable.ic_cancel), contentDescription = tr("Cancel selection"))
                }
            },
            title = {
                Text(
                    trf("%d selected", selectedCount),
                    style = MaterialTheme.typography.titleLarge
                )
            }
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background,
                        0.7f to MaterialTheme.colorScheme.background,
                        1f to Color.Transparent
                    )
                )
        ) {
            FadeInOnKey(
                key = tab,
                modifier = Modifier.fillMaxWidth(),
                durationMillis = 170
            ) {
            if (tab == BlazeTab.Downloads) {
                TopAppBar(
                    windowInsets = barInsets,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_flame),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "Blaze",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onAddLink) {
                            Icon(painterResource(R.drawable.ic_add), contentDescription = tr("Add link"))
                        }
                        Box {
                            IconButton(onClick = { onMenuOpenChange(true) }) {
                                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = tr("More"))
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { onMenuOpenChange(false) },
                                shape = MaterialTheme.shapes.large,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                tonalElevation = 4.dp,
                                shadowElevation = 10.dp
                            ) {
                                Box(
                                    modifier = Modifier.padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 10.dp,
                                        bottom = 4.dp
                                    )
                                ) {
                                    Column {
                                        Text(
                                            text = "Blaze",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = trf("Version %s", BuildConfig.VERSION_NAME),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                                DropdownMenuItem(
                                    text = { Text(tr("Media transfer")) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_transfer),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        onMenuOpenChange(false)
                                        onOpenTransfer()
                                    }
                                )
                                if (uncompressedCount > 0) {
                                    DropdownMenuItem(
                                        enabled = !compressionActive,
                                        text = {
                                            Text(
                                                if (compressionActive) {
                                                    tr("Compressing videos…")
                                                } else {
                                                    trf("Compress all videos to HEVC (%d)", uncompressedCount)
                                                }
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_compress),
                                                contentDescription = null,
                                                tint = if (compressionActive) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                }
                                            )
                                        },
                                        onClick = {
                                            if (!compressionActive) onCompressAll()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(tr("Show SnapTube library")) },
                                    leadingIcon = {
                                        Icon(
                                            painterResource(R.drawable.ic_check),
                                            contentDescription = null,
                                            tint = if (snaptubeVisible) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.Transparent
                                            }
                                        )
                                    },
                                    onClick = {
                                        onMenuOpenChange(false)
                                        onToggleSnaptube()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(tr("Open Blaze folder")) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_folder),
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        onMenuOpenChange(false)
                                        onOpenFolder()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (isArabic) "English" else "العربية"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_language),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        onMenuOpenChange(false)
                                        onToggleLanguage()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (updateAvailableVersion != null) {
                                                trf("Update available (v%s)", updateAvailableVersion)
                                            } else {
                                                tr("Check for updates")
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_download),
                                            contentDescription = null,
                                            tint = if (updateAvailableVersion != null) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    },
                                    onClick = {
                                        onMenuOpenChange(false)
                                        onCheckForUpdates()
                                    }
                                )
                            }
                        }
                    }
                )
            } else {
                TopAppBar(
                    windowInsets = barInsets,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    ),
                    title = {
                        Text(
                            tr(tab.label),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                )
            }
            }
        }
    }
    }
}
