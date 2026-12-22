package com.hamzah.blaze.transfer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.hamzah.blaze.data.CollectionsStore
import com.hamzah.blaze.util.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * App-wide coordinator for nearby transfer. Keeps the receiver server and
 * sender alive while the user moves around the app or turns the screen off.
 */
object TransferManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val discoveryMutex = Mutex()
    private val receiveMutex = Mutex()
    private val stateLock = Any()
    private val serviceLock = Any()

    private val _uiState = MutableStateFlow(TransferUiState())
    val uiState: StateFlow<TransferUiState> = _uiState.asStateFlow()

    private val _completedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val completedEvents: SharedFlow<Unit> = _completedEvents.asSharedFlow()

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var identity: DeviceIdentity? = null
    @Volatile
    private var peerStore: TransferPeerStore? = null

    private var server: TransferServerCore? = null
    private var pendingCollector: Job? = null
    private var sessionCollector: Job? = null
    private var advertiser: DiscoveryAdvertiser? = null
    private var advertiserPort: Int? = null
    private var receiverPort: Int? = null

    @Volatile
    private var receiveRequested = false
    private val receiveGeneration = AtomicLong(0L)

    @Volatile
    private var discoveryWanted = false
    private var browser: DiscoveryBrowser? = null

    private var sender: TransferSenderCore? = null
    private var senderCollector: Job? = null

    private var serviceShouldRun = false

    fun warmUp(context: Context) {
        appContext = context.applicationContext
        scope.launch { ensureInitialized() }
    }

    private suspend fun ensureInitialized(): Boolean {
        val existing = identity
        val peers = peerStore
        val ctx = appContext
        if (existing != null && peers != null && ctx != null) return true
        return initMutex.withLock {
            val context = appContext ?: return@withLock false
            if (identity != null && peerStore != null) return@withLock true
            val loaded = withContext(Dispatchers.IO) { DeviceIdentityStore.get(context) }
            val store = TransferPeerStore(context)
            TransferNotifications.createChannels(context)
            identity = loaded
            peerStore = store
            true
        }
    }

    private fun updateState(transform: (TransferUiState) -> TransferUiState) {
        synchronized(stateLock) {
            val current = _uiState.value
            val next = transform(current)
            if (next != current) _uiState.value = next
        }
    }

    private fun createServer(
        context: Context,
        device: DeviceIdentity,
        peers: TransferPeerStore
    ): TransferServerCore {
        val stagingRoot = File(Storage.root(), ".transfer_tmp")
        val finalRoot = File(Storage.root(), "transferred")
        runCatching { TransferStorage.resetStagingRoot(stagingRoot) }
        val created = TransferServerCore(
            identity = device,
            stagingRoot = stagingRoot,
            finalRoot = finalRoot,
            isTrustedPeer = { fingerprint -> peers.isTrusted(fingerprint) },
            rememberTrustedPeer = { fingerprint, name, model ->
                peers.trust(fingerprint, name, model)
            },
            onFilesSaved = { folders, senderName ->
                for (folder in folders) {
                    CollectionsStore.assign(context, folder.absolutePath, TRANSFERRED_COLLECTION_ID)
                }
                TransferNotifications.notifyReceived(context, senderName)
                _completedEvents.tryEmit(Unit)
            },
            ioDispatcher = Dispatchers.IO
        )
        pendingCollector?.cancel()
        sessionCollector?.cancel()
        pendingCollector = scope.launch {
            created.pendingFlow.collect { list ->
                if (!receiveRequested && list.isNotEmpty()) {
                    for (pending in list) {
                        created.rejectRequest(pending.id, "Receiver is not available")
                    }
                    return@collect
                }
                updateState { it.copy(incomingPending = list) }
                refreshService()
            }
        }
        sessionCollector = scope.launch {
            created.sessionsFlow.collect { list ->
                updateState { it.copy(incomingActive = list) }
                onIncomingSessionsChanged()
                refreshService()
            }
        }
        return created
    }

    fun startReceive(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val generation = receiveGeneration.incrementAndGet()
        receiveRequested = true
        refreshService()
        scope.launch {
            if (!ensureInitialized()) return@launch
            receiveMutex.withLock {
                if (generation != receiveGeneration.get() || !receiveRequested) return@withLock
                val contextNow = appContext ?: return@withLock
                val device = identity ?: return@withLock
                val peers = peerStore ?: return@withLock
                try {
                    val srv = server ?: createServer(contextNow, device, peers).also { server = it }
                    val port = srv.startListening()
                    receiverPort = port
                    val ip = TransferNetwork.preferredLocalIpv4()
                    if (generation != receiveGeneration.get() || !receiveRequested) return@withLock
                    if (ip == null) {
                        stopAdvertiser()
                        updateState {
                            it.copy(
                                receiveReady = false,
                                receiverEndpoint = null,
                                receiveErrorKey = "Connect to the same Wi-Fi or hotspot"
                            )
                        }
                    } else {
                        ensureAdvertiser(contextNow, device, port)
                        val endpoint = QrEndpoint(ip, port, device.fingerprint, device.name, device.model)
                        updateState {
                            it.copy(
                                receiveReady = true,
                                receiverEndpoint = endpoint,
                                receiveErrorKey = null
                            )
                        }
                    }
                } catch (_: Exception) {
                    if (generation == receiveGeneration.get()) {
                        updateState {
                            it.copy(
                                receiveReady = false,
                                receiverEndpoint = null,
                                receiveErrorKey = "Could not start receiving"
                            )
                        }
                    }
                }
                refreshService()
            }
        }
    }

    fun stopReceive(context: Context) {
        appContext = context.applicationContext
        val generation = receiveGeneration.incrementAndGet()
        receiveRequested = false
        updateState { it.copy(receiveReady = false, receiverEndpoint = null) }
        refreshService()
        scope.launch {
            receiveMutex.withLock {
                if (receiveRequested) return@withLock
                stopAdvertiser()
                val srv = server
                val pending = _uiState.value.incomingPending
                for (item in pending) {
                    srv?.rejectRequest(item.id, "Receiver is not available")
                }
                val active = _uiState.value.incomingActive.any { it.phase.isActive }
                if (!active) {
                    srv?.stopListening()
                    receiverPort = null
                }
                updateState { it.copy(incomingPending = emptyList()) }
                refreshService()
            }
        }
    }

    private fun ensureAdvertiser(context: Context, device: DeviceIdentity, port: Int) {
        if (advertiser != null && advertiserPort == port) return
        stopAdvertiser()
        val created = DiscoveryAdvertiser(context, device, port)
        advertiser = created
        advertiserPort = port
        created.start()
    }

    private fun stopAdvertiser() {
        val current = advertiser
        advertiser = null
        advertiserPort = null
        current?.stop()
    }

    private fun onIncomingSessionsChanged() {
        val state = _uiState.value
        val active = state.incomingActive.any { it.phase.isActive }
        if (!receiveRequested) {
            stopAdvertiser()
            if (!active && state.incomingPending.isEmpty()) {
                server?.stopListening()
                receiverPort = null
                updateState { it.copy(receiveReady = false, receiverEndpoint = null) }
            } else if (active) {
                updateState { it.copy(receiveReady = false, receiverEndpoint = null) }
            }
        }
    }

    fun acceptIncoming(id: String) {
        server?.acceptRequest(id)
    }

    fun rejectIncoming(id: String) {
        server?.rejectRequest(id, "Receiver declined")
    }

    fun cancelIncoming(id: String) {
        server?.cancelSession(id)
    }

    fun dismissIncoming(id: String) {
        server?.dismissSession(id)
        onIncomingSessionsChanged()
        refreshService()
    }

    fun startSendDiscovery(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        discoveryWanted = true
        scope.launch {
            if (!ensureInitialized()) return@launch
            discoveryMutex.withLock {
                if (!discoveryWanted) return@withLock
                if (browser != null) return@withLock
                val contextNow = appContext ?: return@withLock
                val device = identity ?: return@withLock
                val peers = peerStore ?: return@withLock
                updateState { it.copy(scanning = true, nearbyDevices = emptyList()) }
                val created = DiscoveryBrowser(contextNow, device.fingerprint) { devices ->
                    val mapped = devices.map { it.copy(trusted = peers.isTrusted(it.fingerprint)) }
                    updateState { it.copy(nearbyDevices = mapped) }
                }
                browser = created
                if (!discoveryWanted) {
                    browser = null
                    return@withLock
                }
                created.start()
            }
        }
    }

    fun stopSendDiscovery() {
        discoveryWanted = false
        updateState { it.copy(scanning = false, nearbyDevices = emptyList()) }
        scope.launch {
            discoveryMutex.withLock {
                if (discoveryWanted) return@withLock
                val current = browser
                browser = null
                current?.stop()
            }
        }
    }

    fun sendToDevice(context: Context, endpoint: QrEndpoint, sources: List<TransferSource>) {
        if (sources.isEmpty()) return
        val ctx = context.applicationContext
        appContext = ctx
        discoveryWanted = false
        scope.launch {
            if (!ensureInitialized()) return@launch
            discoveryMutex.withLock {
                if (!discoveryWanted) {
                    val current = browser
                    browser = null
                    current?.stop()
                }
            }
            updateState { it.copy(scanning = false, nearbyDevices = emptyList()) }
            val contextNow = appContext ?: return@launch
            val device = identity ?: return@launch
            val peers = peerStore ?: return@launch
            senderCollector?.cancel()
            senderCollector = null
            sender?.close()
            sender = null
            val target = endpoint.copy(
                host = endpoint.host.trim(),
                fingerprint = TransferProtocol.normalizeFingerprint(endpoint.fingerprint),
                name = TransferProtocol.sanitizePeerName(endpoint.name),
                model = TransferProtocol.sanitizeModel(endpoint.model)
            )
            if (target.host.isBlank() || !TransferProtocol.isValidFingerprint(target.fingerprint)) {
                updateState { it.copy(outgoing = null) }
                return@launch
            }
            val created = TransferSenderCore(
                identity = device,
                target = target,
                sources = sources,
                onPeerTrusted = { peer ->
                    peers.trust(peer.fingerprint, peer.name, peer.model)
                },
                ioDispatcher = Dispatchers.IO
            )
            sender = created
            updateState { it.copy(outgoing = created.state.value) }
            senderCollector = scope.launch {
                created.state.collect { session ->
                    val previous = _uiState.value.outgoing
                    updateState { it.copy(outgoing = session) }
                    if (session.phase == TransferPhase.COMPLETED && previous?.phase != TransferPhase.COMPLETED) {
                        TransferNotifications.notifySent(contextNow, session.peerName)
                    }
                    refreshService()
                }
            }
            created.start()
            refreshService()
        }
    }

    fun pauseOutgoing() {
        sender?.pause()
    }

    fun resumeOutgoing() {
        sender?.resume()
    }

    fun cancelOutgoing() {
        sender?.cancel()
    }

    fun dismissOutgoing() {
        val active = _uiState.value.outgoing?.phase?.isActive == true
        if (active) sender?.cancel()
        senderCollector?.cancel()
        senderCollector = null
        val current = sender
        sender = null
        current?.close()
        updateState { it.copy(outgoing = null) }
        refreshService()
    }

    fun onTransferScreenClosed(context: Context) {
        appContext = context.applicationContext
        stopSendDiscovery()
        if (receiveRequested) {
            stopReceive(context)
        }
    }

    private fun refreshService() {
        val state = _uiState.value
        val shouldRun = receiveRequested ||
            state.outgoing?.phase?.isActive == true ||
            state.incomingActive.any { it.phase.isActive } ||
            state.incomingPending.isNotEmpty()
        synchronized(serviceLock) {
            if (shouldRun == serviceShouldRun) return
            val ctx = appContext ?: return
            if (shouldRun) {
                val started = runCatching {
                    ContextCompat.startForegroundService(
                        ctx,
                        Intent(ctx, TransferForegroundService::class.java)
                    )
                }.isSuccess
                serviceShouldRun = started
            } else {
                runCatching { ctx.stopService(Intent(ctx, TransferForegroundService::class.java)) }
                serviceShouldRun = false
            }
        }
    }
}
