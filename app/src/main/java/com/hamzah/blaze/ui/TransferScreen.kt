package com.hamzah.blaze.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.hamzah.blaze.R
import com.hamzah.blaze.data.CollectionsStore
import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaCollection
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.i18n.collectionName
import com.hamzah.blaze.i18n.t
import com.hamzah.blaze.i18n.tr
import com.hamzah.blaze.i18n.trf
import com.hamzah.blaze.transfer.BlazeScanActivity
import com.hamzah.blaze.transfer.NearbyDevice
import com.hamzah.blaze.transfer.PendingIncoming
import com.hamzah.blaze.transfer.TransferManager
import com.hamzah.blaze.transfer.TransferMode
import com.hamzah.blaze.transfer.TransferPhase
import com.hamzah.blaze.transfer.TransferProtocol
import com.hamzah.blaze.transfer.TransferSelection
import com.hamzah.blaze.transfer.TransferSessionUi
import com.hamzah.blaze.transfer.TransferUiState
import com.hamzah.blaze.util.Formatters
import java.util.Locale
import kotlin.math.roundToInt

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferScreen(
    collections: List<MediaCollection>,
    downloaded: List<DownloadedMedia>,
    assignments: Map<String, String>,
    onClose: () -> Unit,
    onOpenTransferred: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by TransferManager.uiState.collectAsState()

    val initialMode = remember {
        if (TransferManager.uiState.value.incomingActive.isNotEmpty()) TransferMode.RECEIVE.name
        else TransferMode.SEND.name
    }
    var modeName by rememberSaveable { mutableStateOf(initialMode) }
    val mode = if (modeName == TransferMode.RECEIVE.name) TransferMode.RECEIVE else TransferMode.SEND

    var selectedPaths by rememberSaveable { mutableStateOf(listOf<String>()) }
    val selectedSet = remember(selectedPaths) { selectedPaths.toSet() }
    var pickerCollection by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingDevice by rememberSaveable { mutableStateOf(false) }
    var showSelectionSheet by rememberSaveable { mutableStateOf(false) }
    val selectionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val selectedItems = remember(downloaded, selectedPaths) {
        downloaded.filter { it.folder.absolutePath in selectedSet }
    }
    val selectedSources = remember(selectedItems) { TransferSelection.buildSources(selectedItems) }
    val selectedBytes = remember(selectedSources) { selectedSources.sumOf { it.spec.size } }

    val localPermission = if (Build.VERSION.SDK_INT >= 37) LOCAL_NETWORK_PERMISSION else null
    var hasLocalNetwork by remember {
        mutableStateOf(
            localPermission == null ||
                ContextCompat.checkSelfPermission(context, localPermission) == PackageManager.PERMISSION_GRANTED
        )
    }
    val localPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocalNetwork = granted || localPermission == null
    }
    DisposableEffect(lifecycleOwner, localPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && localPermission != null) {
                hasLocalNetwork = ContextCompat.checkSelfPermission(context, localPermission) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingQrScan by remember { mutableStateOf(false) }
    val scanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val contents = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(BlazeScanActivity.EXTRA_SCAN_RESULT)
        } else {
            null
        }
        if (!contents.isNullOrBlank()) {
            val endpoint = TransferProtocol.parseQr(contents)
            if (endpoint == null) {
                Toast.makeText(context, t(context, "Invalid Blaze QR code"), Toast.LENGTH_LONG).show()
            } else if (selectedSources.isNotEmpty()) {
                val trusted = state.nearbyDevices.firstOrNull {
                    it.fingerprint.equals(endpoint.fingerprint, ignoreCase = true)
                }?.trusted == true
                val device = NearbyDevice(
                    fingerprint = endpoint.fingerprint,
                    name = endpoint.name,
                    model = endpoint.model,
                    host = endpoint.host,
                    port = endpoint.port,
                    trusted = trusted
                )
                transferTo(context, device, selectedSources)
                choosingDevice = false
            }
        }
    }
    fun launchQrScan() {
        runCatching {
            scanLauncher.launch(Intent(context, BlazeScanActivity::class.java))
        }.onFailure {
            Toast.makeText(context, t(context, "Camera permission is needed to scan the QR code"), Toast.LENGTH_LONG).show()
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingQrScan) {
            pendingQrScan = false
            launchQrScan()
        } else if (!granted) {
            pendingQrScan = false
            Toast.makeText(context, t(context, "Camera permission is needed to scan the QR code"), Toast.LENGTH_LONG).show()
        }
    }

    BackHandler(enabled = true) {
        if (choosingDevice && state.outgoing == null) {
            choosingDevice = false
        } else {
            onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose { TransferManager.onTransferScreenClosed(context) }
    }

    LaunchedEffect(mode, hasLocalNetwork) {
        if (mode == TransferMode.RECEIVE && hasLocalNetwork) {
            TransferManager.startReceive(context)
        }
    }

    LaunchedEffect(mode, choosingDevice, hasLocalNetwork) {
        if (mode == TransferMode.SEND && choosingDevice && hasLocalNetwork && state.outgoing == null) {
            TransferManager.startSendDiscovery(context)
        } else {
            TransferManager.stopSendDiscovery()
        }
    }

    val busy = state.outgoing?.phase?.isActive == true ||
        state.incomingActive.any { it.phase.isActive } ||
        state.incomingPending.isNotEmpty()

    fun selectMode(next: TransferMode) {
        if (next == mode || busy) return
        if (mode == TransferMode.RECEIVE) {
            TransferManager.stopReceive(context)
        }
        if (next == TransferMode.RECEIVE) {
            choosingDevice = false
            pickerCollection = null
        }
        modeName = next.name
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                ),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = {
                        if (choosingDevice && state.outgoing == null) choosingDevice = false else onClose()
                    }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = tr("Back")
                        )
                    }
                },
                title = {
                    Text(
                        text = tr("Media transfer"),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            TransferModeSwitch(
                mode = mode,
                enabled = !busy && hasLocalNetwork,
                onSelect = { selectMode(it) }
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (!hasLocalNetwork && localPermission != null) {
                    LocalNetworkPermissionPane(
                        onGrant = { localPermissionLauncher.launch(localPermission) },
                        onOpenSettings = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                )
                            }
                        }
                    )
                } else if (mode == TransferMode.SEND) {
                    val outgoing = state.outgoing
                    when {
                        outgoing != null -> OutgoingPane(
                            session = outgoing,
                            onPause = { TransferManager.pauseOutgoing() },
                            onResume = { TransferManager.resumeOutgoing() },
                            onCancel = { TransferManager.cancelOutgoing() },
                            onDismiss = {
                                if (outgoing.phase == TransferPhase.COMPLETED) {
                                    selectedPaths = emptyList()
                                }
                                TransferManager.dismissOutgoing()
                            }
                        )

                        choosingDevice -> DeviceDiscoveryPane(
                            selectedCount = selectedItems.size,
                            selectedBytes = selectedBytes,
                            devices = state.nearbyDevices,
                            onBack = { showSelectionSheet = true },
                            onScanQr = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    launchQrScan()
                                } else {
                                    pendingQrScan = true
                                    cameraLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            onSend = { device ->
                                transferTo(context, device, selectedSources)
                                choosingDevice = false
                            }
                        )

                        else -> SelectionPane(
                            collections = collections,
                            downloaded = downloaded,
                            assignments = assignments,
                            selectedPaths = selectedSet,
                            pickerCollection = pickerCollection,
                            selectedFileCount = selectedItems.size,
                            selectedBytes = selectedBytes,
                            onSelectCollection = { pickerCollection = it },
                            onReviewSelection = { showSelectionSheet = true },
                            onToggle = { item ->
                                val path = item.folder.absolutePath
                                selectedPaths = if (path in selectedSet) {
                                    selectedPaths - path
                                } else {
                                    selectedPaths + path
                                }
                            },
                            onContinue = {
                                if (selectedSources.isEmpty()) {
                                    Toast.makeText(context, t(context, "No media to send"), Toast.LENGTH_SHORT).show()
                                } else {
                                    choosingDevice = true
                                }
                            }
                        )
                    }
                } else {
                    ReceivePane(
                        state = state,
                        onRetry = { TransferManager.startReceive(context) },
                        onAccept = { TransferManager.acceptIncoming(it) },
                        onReject = { TransferManager.rejectIncoming(it) },
                        onCancel = { TransferManager.cancelIncoming(it) },
                        onDismiss = { TransferManager.dismissIncoming(it) },
                        onOpenCollection = { id ->
                            TransferManager.dismissIncoming(id)
                            onOpenTransferred()
                        }
                    )
                }
            }
        }
    }

    if (showSelectionSheet) {
        SelectionBottomSheet(
            selectedItems = selectedItems,
            selectedFileCount = selectedItems.size,
            selectedBytes = selectedBytes,
            sheetState = selectionSheetState,
            onDismiss = { showSelectionSheet = false },
            onRemove = { item ->
                selectedPaths = selectedPaths - item.folder.absolutePath
            },
            onAddMore = {
                showSelectionSheet = false
                choosingDevice = false
            },
            onDone = {
                showSelectionSheet = false
                if (selectedItems.isEmpty()) choosingDevice = false
            }
        )
    }
}

private fun transferTo(
    context: android.content.Context,
    device: NearbyDevice,
    sources: List<com.hamzah.blaze.transfer.TransferSource>
) {
    if (sources.isEmpty()) {
        Toast.makeText(context, t(context, "No media to send"), Toast.LENGTH_SHORT).show()
        return
    }
    TransferManager.sendToDevice(context, device.toEndpoint(), sources)
}

@Composable
private fun TransferModeSwitch(
    mode: TransferMode,
    enabled: Boolean,
    onSelect: (TransferMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ModeButton(
            selected = mode == TransferMode.SEND,
            enabled = enabled,
            icon = R.drawable.ic_send,
            label = tr("Send"),
            modifier = Modifier.weight(1f),
            onClick = { onSelect(TransferMode.SEND) }
        )
        ModeButton(
            selected = mode == TransferMode.RECEIVE,
            enabled = enabled,
            icon = R.drawable.ic_receive,
            label = tr("Receive"),
            modifier = Modifier.weight(1f),
            onClick = { onSelect(TransferMode.RECEIVE) }
        )
    }
}

@Composable
private fun ModeButton(
    selected: Boolean,
    enabled: Boolean,
    icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = container.copy(alpha = if (enabled) 1f else 0.55f),
        contentColor = content.copy(alpha = if (enabled) 1f else 0.6f),
        modifier = modifier.heightIn(min = 54.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.6.em),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LocalNetworkPermissionPane(
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = CircleShape
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_devices),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(18.dp)
                    .size(36.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = tr("Local network access"),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = tr("Android needs local network access to find nearby Blaze devices and receive media. Nothing leaves your Wi-Fi or hotspot."),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onGrant,
            modifier = Modifier.fillMaxWidth()
        ) {
            ButtonLabel(tr("Grant local network access"))
        }
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onOpenSettings,
            modifier = Modifier.fillMaxWidth()
        ) {
            ButtonLabel(tr("Open app settings"))
        }
    }
}

@Composable
private fun SelectionPane(
    collections: List<MediaCollection>,
    downloaded: List<DownloadedMedia>,
    assignments: Map<String, String>,
    selectedPaths: Set<String>,
    pickerCollection: String?,
    selectedFileCount: Int,
    selectedBytes: Long,
    onSelectCollection: (String?) -> Unit,
    onReviewSelection: () -> Unit,
    onToggle: (DownloadedMedia) -> Unit,
    onContinue: () -> Unit
) {
    val visible = remember(downloaded, collections, assignments, pickerCollection) {
        if (pickerCollection == null) {
            downloaded
        } else {
            downloaded.filter {
                CollectionsStore.collectionFor(it, collections, assignments) == pickerCollection
            }
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = tr("Choose from your collections"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (collections.isNotEmpty()) {
                item {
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
                            selected = pickerCollection == null,
                            onClick = { onSelectCollection(null) },
                            label = { Text(tr("All")) },
                            shape = CircleShape,
                            colors = chipColors
                        )
                        collections.forEach { collection ->
                            FilterChip(
                                selected = pickerCollection == collection.id,
                                onClick = { onSelectCollection(collection.id) },
                                label = {
                                    Text(collectionName(collection.name, collection.kind.name))
                                },
                                shape = CircleShape,
                                colors = chipColors
                            )
                        }
                    }
                }
            }
            if (visible.isEmpty()) {
                item {
                    Text(
                        text = tr("No media to send"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 28.dp)
                    )
                }
            } else {
                items(visible, key = { it.folder.absolutePath }) { item ->
                    TransferMediaRow(
                        item = item,
                        checked = item.folder.absolutePath in selectedPaths,
                        onClick = { onToggle(item) }
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = selectedFileCount > 0) { onReviewSelection() }
                ) {
                    Text(
                        text = if (selectedFileCount > 0) {
                            trf("%d files selected", selectedFileCount)
                        } else {
                            tr("Select files")
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (selectedFileCount > 0) {
                            bytesText(selectedBytes)
                        } else {
                            tr("Choose from your collections")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = onContinue,
                    enabled = selectedFileCount > 0,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    ButtonLabel(tr("Continue"))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBottomSheet(
    selectedItems: List<DownloadedMedia>,
    selectedFileCount: Int,
    selectedBytes: Long,
    sheetState: SheetState,
    onDismiss: () -> Unit,
    onRemove: (DownloadedMedia) -> Unit,
    onAddMore: () -> Unit,
    onDone: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = tr("Selected files"),
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (selectedFileCount > 0) {
                        "${trf("%d files selected", selectedFileCount)} • ${bytesText(selectedBytes)}"
                    } else {
                        tr("Nothing selected")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            if (selectedItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tr("Nothing selected"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val grouped = selectedItems.groupBy { it.mediaType }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (type in listOf(MediaType.IMAGE, MediaType.AUDIO, MediaType.VIDEO)) {
                        val sectionItems = grouped[type].orEmpty()
                        if (sectionItems.isEmpty()) continue
                        item(key = "sheet-section-$type") {
                            SheetSectionHeader(
                                title = when (type) {
                                    MediaType.IMAGE -> tr("Photos")
                                    MediaType.AUDIO -> tr("Music")
                                    MediaType.VIDEO -> tr("Videos")
                                }
                            )
                        }
                        items(sectionItems, key = { it.folder.absolutePath }) { item ->
                            SelectedSheetRow(item = item, onRemove = { onRemove(item) })
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onAddMore,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                ) {
                    ButtonLabel(tr("Add more"))
                }
                Button(
                    onClick = onDone,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                ) {
                    ButtonLabel(tr("Done"))
                }
            }
        }
    }
}

@Composable
private fun SheetSectionHeader(title: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

@Composable
private fun SelectedSheetRow(
    item: DownloadedMedia,
    onRemove: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaArt(item = item)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(
                            when (item.mediaType) {
                                MediaType.VIDEO -> tr("Video")
                                MediaType.AUDIO -> tr("Audio")
                                MediaType.IMAGE -> tr("Photos")
                            }
                        )
                        append(" • ")
                        append(bytesText(item.size))
                        if (item.mediaType == MediaType.IMAGE && item.imageCount > 1) {
                            append(" • ")
                            append(item.imageCount)
                            append(tr(" photos"))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    painter = painterResource(R.drawable.ic_cancel),
                    contentDescription = tr("Remove"),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun TransferMediaRow(
    item: DownloadedMedia,
    checked: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (checked) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (checked) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaArt(item = item)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (checked) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(
                            when (item.mediaType) {
                                MediaType.VIDEO -> tr("Video")
                                MediaType.AUDIO -> tr("Audio")
                                MediaType.IMAGE -> tr("Photos")
                            }
                        )
                        append(" • ")
                        append(bytesText(item.size))
                        if (item.mediaType == MediaType.IMAGE && item.imageCount > 1) {
                            append(" • ")
                            append(item.imageCount)
                            append(tr(" photos"))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (checked) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Spacer(Modifier.width(4.dp))
            Checkbox(checked = checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun DeviceDiscoveryPane(
    selectedCount: Int,
    selectedBytes: Long,
    devices: List<NearbyDevice>,
    onBack: () -> Unit,
    onScanQr: () -> Unit,
    onSend: (NearbyDevice) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                shape = MaterialTheme.shapes.large
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = trf("%d files selected", selectedCount),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = bytesText(selectedBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onBack) {
                        ButtonLabel(tr("Edit selection"))
                    }
                }
            }
        }
        item {
            Text(
                text = tr("Choose a nearby device"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        item {
            Text(
                text = tr("Make sure both phones are on the same Wi-Fi or hotspot."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedButton(
                onClick = onScanQr,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_qr),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr("Scan QR code"),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        if (devices.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 26.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_devices),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(18.dp)
                                .size(34.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = tr("Searching for nearby devices…"),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tr("Nearby devices will appear here."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(devices, key = { it.fingerprint }) { device ->
                NearbyDeviceCard(device = device, onClick = { onSend(device) })
            }
        }
    }
}

@Composable
private fun NearbyDeviceCard(device: NearbyDevice, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = CircleShape
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_devices),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(24.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (device.model.isNotBlank() || device.trusted) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            if (device.model.isNotBlank()) append(device.model)
                            if (device.trusted) {
                                if (isNotEmpty()) append(" • ")
                                append(tr("Trusted device"))
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (device.trusted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = tr("Tap to send"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(R.drawable.ic_send),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun OutgoingPane(
    session: TransferSessionUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TransferProgressCard(
                session = session,
                isSender = true,
                onPause = if (session.phase == TransferPhase.TRANSFERRING) onPause else null,
                onResume = if (session.phase == TransferPhase.PAUSED) onResume else null,
                onCancel = if (session.phase.isActive && session.phase != TransferPhase.VERIFYING) onCancel else null,
                onDismiss = if (session.phase.isFinished) onDismiss else null
            )
        }
    }
}

@Composable
private fun ReceivePane(
    state: TransferUiState,
    onRetry: () -> Unit,
    onAccept: (String) -> Unit,
    onReject: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onOpenCollection: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            ReceiveReadyCard(
                state = state,
                onRetry = onRetry
            )
        }
        items(state.incomingPending, key = { "pending-${it.id}" }) { pending ->
            IncomingRequestCard(
                pending = pending,
                onAccept = { onAccept(pending.id) },
                onReject = { onReject(pending.id) }
            )
        }
        if (state.incomingActive.isNotEmpty()) {
            item {
                Text(
                    text = tr("Incoming transfers"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(state.incomingActive, key = { "session-${it.id}" }) { session ->
                TransferProgressCard(
                    session = session,
                    isSender = false,
                    onCancel = if (session.phase.isActive && session.phase != TransferPhase.VERIFYING) {
                        { onCancel(session.id) }
                    } else {
                        null
                    },
                    onDismiss = if (session.phase.isFinished) {
                        { onDismiss(session.id) }
                    } else {
                        null
                    },
                    onOpenCollection = if (session.phase == TransferPhase.COMPLETED) {
                        { onOpenCollection(session.id) }
                    } else {
                        null
                    }
                )
            }
        }
    }
}

@Composable
private fun ReceiveReadyCard(
    state: TransferUiState,
    onRetry: () -> Unit
) {
    val endpoint = state.receiverEndpoint
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.receiveReady && endpoint != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_receive),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(18.dp)
                            .size(34.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = tr("Ready to receive"),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(endpoint.name, endpoint.model).filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = tr("Keep this screen open while the other device finds you."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                QrCodeImage(
                    payload = TransferProtocol.encodeQr(endpoint),
                    size = 220.dp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = tr("Or let the sender scan this QR code."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            } else if (state.receiveErrorKey != null) {
                Icon(
                    painter = painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = errorText(state.receiveErrorKey),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                    ButtonLabel(tr("Try again"))
                }
            } else {
                CircularProgressIndicator(modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    text = tr("Starting receive…"),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = tr("Keep this screen open while the other device finds you."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun QrCodeImage(payload: String, size: Dp) {
    val context = LocalContext.current
    val bitmap = remember(context, payload) { generateQrBitmap(context, payload, 720) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = tr("Receive QR code"),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(size)
                .clip(MaterialTheme.shapes.large)
                .background(Color(0xFFFFC400))
                .padding(8.dp)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(MaterialTheme.shapes.large)
                .background(Color(0xFFFFC400)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_qr),
                contentDescription = tr("Receive QR code"),
                tint = Color(0xFF141008),
                modifier = Modifier.size(64.dp)
            )
        }
    }
}

private fun generateQrBitmap(
    context: android.content.Context,
    payload: String,
    size: Int
): androidx.compose.ui.graphics.ImageBitmap? {
    return try {
        val yellow = 0xFFFFC400.toInt()
        val dark = 0xFF141008.toInt()
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height) { yellow }
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                if (matrix.get(x, y)) pixels[offset + x] = dark
            }
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val canvas = AndroidCanvas(bitmap)
        val cx = width / 2f
        val cy = height / 2f
        val badgeRadius = width * 0.105f
        val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = dark
            style = AndroidPaint.Style.FILL
        }
        canvas.drawCircle(cx, cy, badgeRadius, fill)
        val ring = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = yellow
            style = AndroidPaint.Style.STROKE
            strokeWidth = width * 0.012f
        }
        canvas.drawCircle(cx, cy, badgeRadius, ring)
        val flame = ContextCompat.getDrawable(context, R.drawable.ic_flame)?.mutate()
        if (flame != null) {
            val inner = (badgeRadius * 1.28f).roundToInt()
            flame.setBounds(
                (cx - inner / 2f).roundToInt(),
                (cy - inner / 2f).roundToInt(),
                (cx + inner / 2f).roundToInt(),
                (cy + inner / 2f).roundToInt()
            )
            flame.draw(canvas)
        }
        bitmap.asImageBitmap()
    } catch (error: Throwable) {
        android.util.Log.w("BlazeTransfer", "QR generation failed", error)
        null
    }
}

@Composable
private fun IncomingRequestCard(
    pending: PendingIncoming,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val pendingMedia = TransferProtocol.mediaFiles(pending.files)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_receive),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(10.dp)
                            .size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pending.senderName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            if (pending.senderModel.isNotBlank()) {
                                append(pending.senderModel)
                                append(" • ")
                            }
                            append(trf("%d files", pendingMedia.size))
                            append(" • ")
                            append(bytesText(pending.totalBytes))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (pending.trusted) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr("Trusted device"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            for (file in pendingMedia.take(4)) {
                Text(
                    text = "• ${TransferProtocol.safeDisplayName(file.name)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (pendingMedia.size > 4) {
                Text(
                    text = trf("+%d more", pendingMedia.size - 4),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!pending.trusted) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tr("Match this code on both devices"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = pending.code,
                            style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 4.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tr("The sender should show the same code."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onAccept,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                ButtonLabel(tr("Accept"))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                ButtonLabel(tr("Reject"))
            }
        }
    }
}

@Composable
private fun TransferProgressCard(
    session: TransferSessionUi,
    isSender: Boolean,
    onPause: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onOpenCollection: (() -> Unit)? = null
) {
    val progressFiles = session.files.filter { it.primary }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isSender) {
                            trf("Sending to %s", session.peerName.ifBlank { "Blaze device" })
                        } else {
                            trf("Receiving from %s", session.peerName.ifBlank { "Blaze device" })
                        },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = errorTextOrStatus(session),
                        style = MaterialTheme.typography.bodySmall,
                        color = when (session.phase) {
                            TransferPhase.FAILED -> MaterialTheme.colorScheme.error
                            TransferPhase.COMPLETED -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (session.trustedPeer) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr("Trusted device"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (session.phase == TransferPhase.WAITING_APPROVAL && !isSender) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = tr("Match this code on both devices"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = session.verificationCode ?: "------",
                    style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 4.sp),
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!session.phase.isFinished) {
                Spacer(Modifier.height(12.dp))
                val indeterminate = session.phase in setOf(
                    TransferPhase.CONNECTING,
                    TransferPhase.WAITING_APPROVAL,
                    TransferPhase.RECONNECTING,
                    TransferPhase.VERIFYING
                )
                BlazeLinearProgress(
                    progress = if (indeterminate) null else session.progressFraction,
                    height = 8.dp
                )
                Spacer(Modifier.height(8.dp))
                val percent = (session.progressFraction * 100f).roundToInt().coerceIn(0, 100)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = trf(
                            "%d%% • %s of %s",
                            percent,
                            bytesText(session.transferredBytes),
                            bytesText(session.totalBytes)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (session.speedBytesPerSec > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = trf("%s/s", Formatters.bytes(session.speedBytesPerSec)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (session.phase == TransferPhase.WAITING_APPROVAL) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = tr("Show this code on the other device"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = session.verificationCode ?: "------",
                            style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 4.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tr("Waiting for the other device to accept…"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            if (session.phase == TransferPhase.COMPLETED) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (isSender) tr("Transfer complete") else tr("Files saved to Transferred files"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (progressFiles.isNotEmpty() && session.phase != TransferPhase.WAITING_APPROVAL) {
                Spacer(Modifier.height(12.dp))
                for (file in progressFiles.take(5)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(iconForMime(file.mime)),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (file.done) {
                                    tr("Done")
                                } else {
                                    "${bytesText(file.transferred)} / ${bytesText(file.size)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (file.done) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
                if (progressFiles.size > 5) {
                    Text(
                        text = trf("+%d more", progressFiles.size - 5),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (onOpenCollection != null || onPause != null || onResume != null || onCancel != null || onDismiss != null) {
                Spacer(Modifier.height(14.dp))
                if (onOpenCollection != null) {
                    Button(
                        onClick = onOpenCollection,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        ButtonLabel(tr("Open collection"))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (onPause != null) {
                    OutlinedButton(
                        onClick = onPause,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        ButtonLabel(tr("Pause"))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (onResume != null) {
                    Button(
                        onClick = onResume,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        ButtonLabel(tr("Resume"))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (onCancel != null) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        ButtonLabel(tr("Cancel transfer"))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (onDismiss != null) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        ButtonLabel(tr("Done"))
                    }
                }
            }
        }
    }
}

@Composable
private fun ButtonLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(
            lineHeight = 1.5.em,
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.None
            )
        ),
        textAlign = TextAlign.Center,
        maxLines = 2
    )
}

@Composable
private fun sessionStatusText(session: TransferSessionUi): String = when (session.phase) {
    TransferPhase.CONNECTING -> tr("Connecting…")
    TransferPhase.WAITING_APPROVAL -> tr("Waiting for approval")
    TransferPhase.TRANSFERRING -> tr("Transferring…")
    TransferPhase.PAUSED -> tr("Paused")
    TransferPhase.RECONNECTING -> tr("Reconnecting…")
    TransferPhase.VERIFYING -> tr("Verifying files…")
    TransferPhase.COMPLETED -> tr("Transfer complete")
    TransferPhase.FAILED -> tr("Transfer failed")
    TransferPhase.CANCELED -> tr("Canceled")
}

@Composable
private fun errorTextOrStatus(session: TransferSessionUi): String {
    return when (session.phase) {
        TransferPhase.FAILED, TransferPhase.CANCELED -> {
            val key = session.errorKey
            if (key.isNullOrBlank()) {
                if (session.phase == TransferPhase.CANCELED) tr("Canceled") else tr("Transfer failed")
            } else {
                tr(key)
            }
        }

        else -> sessionStatusText(session)
    }
}

@Composable
private fun errorText(key: String?): String {
    if (key.isNullOrBlank()) return tr("Transfer failed")
    return tr(key)
}

private fun bytesText(bytes: Long): String =
    if (bytes <= 0L) "0 B" else Formatters.bytes(bytes)

private fun iconForMime(mime: String): Int = when {
    mime.startsWith("video/") -> R.drawable.ic_media
    mime.startsWith("audio/") -> R.drawable.ic_music_note
    mime.startsWith("image/") -> R.drawable.ic_media
    else -> R.drawable.ic_download
}
