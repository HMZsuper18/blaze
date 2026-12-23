package com.hamzah.blaze.transfer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.SocketException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.BitSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

internal fun usableSpaceAt(target: File): Long {
    var current: File? = target
    while (current != null) {
        if (current.exists()) return current.usableSpace
        current = current.parentFile
    }
    return 0L
}

/**
 * Native Blaze-to-Blaze receiver. Pure JVM code so the protocol can be
 * exercised on localhost by unit tests without Android dependencies.
 */
class TransferServerCore(
    private val identity: DeviceIdentity,
    private val stagingRoot: File,
    private val finalRoot: File,
    private val isTrustedPeer: (String) -> Boolean = { false },
    private val rememberTrustedPeer: (String, String, String) -> Unit = { _, _, _ -> },
    private val onFilesSaved: (List<File>, String) -> Unit = { _, _ -> },
    private val freeSpaceBytes: () -> Long = { usableSpaceAt(finalRoot) },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val requestTimeoutMs: Long = 180_000L,
    private val resumeTimeoutMs: Long = 120_000L
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val pendingLock = Any()
    private val pending = LinkedHashMap<String, PendingEntry>()
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<List<PendingIncoming>>(emptyList())
    val pendingFlow: kotlinx.coroutines.flow.StateFlow<List<PendingIncoming>> = _pending

    private val flowLock = Any()
    private val snapshots = LinkedHashMap<String, TransferSessionUi>()
    private val _sessions = kotlinx.coroutines.flow.MutableStateFlow<List<TransferSessionUi>>(emptyList())
    val sessionsFlow: kotlinx.coroutines.flow.StateFlow<List<TransferSessionUi>> = _sessions

    private val activeSessions = ConcurrentHashMap<String, ServerSession>()
    private val sessionsMapLock = Any()

    @Volatile
    private var listenSocket: SSLServerSocket? = null
    private var acceptJob: Job? = null
    private var tickerJob: Job? = null

    @Synchronized
    fun startListening(): Int {
        val current = listenSocket
        if (current != null && !current.isClosed) return current.localPort
        val socket = TlsSupport.serverSocket(identity, 0)
        listenSocket = socket
        acceptJob = scope.launch { acceptLoop(socket) }
        if (tickerJob?.isActive != true) {
            tickerJob = scope.launch {
                while (isActive) {
                    delay(450)
                    for (session in activeSessions.values) {
                        session.tick()
                    }
                }
            }
        }
        return socket.localPort
    }

    @Synchronized
    fun stopListening() {
        runCatching { listenSocket?.close() }
        listenSocket = null
        acceptJob?.cancel()
        acceptJob = null
        val rejected = synchronized(pendingLock) {
            val values = pending.values.toList()
            pending.clear()
            _pending.value = emptyList()
            values
        }
        for (entry in rejected) {
            entry.rejectReason = "Receiver is not available"
            entry.decision.complete(false)
        }
    }

    fun shutdown() {
        stopListening()
        scope.cancel()
        for (session in activeSessions.values.toList()) {
            session.dispose(cancelled = true, notifyPeer = false)
        }
        activeSessions.clear()
        TransferStorage.deleteRecursively(stagingRoot)
        synchronized(flowLock) {
            snapshots.clear()
            _sessions.value = emptyList()
        }
    }

    fun activeSessionCount(): Int =
        activeSessions.values.count { !it.phase.isFinished } + synchronized(pendingLock) { pending.size }

    fun acceptRequest(id: String): Boolean {
        val entry = synchronized(pendingLock) {
            val removed = pending.remove(id)
            _pending.value = pending.values.map { it.info }.sortedBy { it.createdAt }
            removed
        } ?: return false
        entry.decision.complete(true)
        return true
    }

    fun rejectRequest(id: String, reason: String = "Receiver declined"): Boolean {
        val entry = synchronized(pendingLock) {
            val removed = pending.remove(id)
            _pending.value = pending.values.map { it.info }.sortedBy { it.createdAt }
            removed
        } ?: return false
        entry.rejectReason = reason
        entry.decision.complete(false)
        return true
    }

    fun cancelSession(id: String): Boolean {
        val session = activeSessions[id] ?: return false
        session.dispose(cancelled = true, notifyPeer = true)
        return true
    }

    fun dismissSession(id: String) {
        synchronized(flowLock) {
            snapshots.remove(id)
            _sessions.value = snapshots.values.sortedBy { it.createdAt }
        }
    }

    internal fun dropControlConnectionForTest(sessionId: String? = null) {
        for (session in activeSessions.values.toList()) {
            if (sessionId == null || session.id == sessionId) {
                session.dropControlForTest()
            }
        }
    }

    private suspend fun acceptLoop(socket: SSLServerSocket) {
        while (currentCoroutineContext().isActive && !socket.isClosed) {
            val client = try {
                TlsSupport.accept(socket)
            } catch (error: Exception) {
                if (socket.isClosed || !currentCoroutineContext().isActive) break
                continue
            }
            scope.launch {
                try {
                    handleClient(client)
                } catch (_: Exception) {
                    runCatching { client.close() }
                }
            }
        }
    }

    private suspend fun handleClient(client: SSLSocket) {
        val peerFp = try {
            TlsSupport.fingerprint(TlsSupport.peerCertificate(client))
        } catch (_: Exception) {
            runCatching { client.close() }
            return
        }
        val input = client.inputStream
        val output = client.outputStream
        val first = try {
            client.soTimeout = 20_000
            val message = ControlFrames.read(input)
            client.soTimeout = 0
            message
        } catch (_: Exception) {
            runCatching { client.close() }
            return
        }
        try {
            when (first.optString("t")) {
                "request" -> handleRequest(client, input, output, peerFp, first)
                "resume" -> handleResume(client, input, output, peerFp, first)
                "data" -> handleData(client, input, output, peerFp, first)
                else -> sendJson(output, errorJson("Unknown message"))
            }
        } finally {
            runCatching { client.close() }
        }
    }

    private suspend fun handleRequest(
        socket: SSLSocket,
        input: InputStream,
        output: OutputStream,
        peerFp: String,
        message: JSONObject
    ) {
        fun reject(reason: String) {
            runCatching { sendJson(output, JSONObject().put("t", "reject").put("reason", reason)) }
            runCatching { socket.close() }
        }
        if (message.optInt("v", 0) != TRANSFER_PROTOCOL_VERSION) {
            reject("Protocol version not supported")
            return
        }
        if (!TransferProtocol.normalizeFingerprint(message.optString("fp")).equals(peerFp, ignoreCase = true)) {
            reject("Identity mismatch")
            return
        }
        val clientNonce = message.optString("nonce")
        val transferKey = message.optString("transferKey")
        if (!nonceRegex.matches(clientNonce) || !keyRegex.matches(transferKey)) {
            reject("Invalid transfer request")
            return
        }
        val files = TransferJson.filesFromJson(message.optJSONArray("files"))
        val validationError = if (files == null) "Invalid transfer request" else TransferProtocol.validateFiles(files)
        if (files == null || validationError != null) {
            reject(validationError ?: "Invalid transfer request")
            return
        }
        val totalBytes = TransferProtocol.totalBytes(files) ?: run {
            reject("Invalid transfer request")
            return
        }
        val free = freeSpaceBytes()
        val margin = maxOf(64L * 1024L * 1024L, totalBytes / 100L)
        if (free <= totalBytes || free - totalBytes < margin) {
            reject("Not enough storage space")
            return
        }
        val senderName = TransferProtocol.sanitizePeerName(message.optString("name"))
        val senderModel = TransferProtocol.sanitizeModel(message.optString("model"))
        val trusted = isTrustedPeer(peerFp)
        val serverNonce = TransferProtocol.randomHex(16)
        val code = TransferProtocol.verificationCode(peerFp, identity.fingerprint, clientNonce, serverNonce)
        try {
            sendJson(
                output,
                JSONObject()
                    .put("t", "hello")
                    .put("v", TRANSFER_PROTOCOL_VERSION)
                    .put("nonce", serverNonce)
            )
        } catch (_: Exception) {
            return
        }

        val requestId = UUID.randomUUID().toString()
        val info = PendingIncoming(
            id = requestId,
            transferKey = transferKey,
            senderName = senderName,
            senderModel = senderModel,
            senderFingerprint = peerFp,
            trusted = trusted,
            code = code,
            files = files,
            totalBytes = totalBytes
        )
        val entry = PendingEntry(info)
        synchronized(pendingLock) {
            val superseded = pending.values.filter {
                it.info.transferKey == transferKey && it.info.senderFingerprint == peerFp
            }
            for (old in superseded) {
                old.rejectReason = "Superseded"
                old.decision.complete(false)
            }
            pending[requestId] = entry
            _pending.value = pending.values.map { it.info }.sortedBy { it.createdAt }
        }
        val accepted = awaitDecision(entry, socket, input)
        removePending(requestId)
        if (!accepted) {
            reject(entry.rejectReason ?: "Receiver declined")
            return
        }

        val session = ServerSession(
            id = UUID.randomUUID().toString(),
            token = TransferProtocol.randomHex(32),
            peerFp = peerFp,
            senderName = senderName,
            senderModel = senderModel,
            senderTrusted = trusted,
            code = code,
            transferKey = transferKey,
            files = files
        )
        if (!session.prepareStaging()) {
            reject("Not enough storage space")
            return
        }
        activeSessions[session.id] = session
        val generation = session.attachControl(socket, input, output)
        runCatching { rememberTrustedPeer(peerFp, senderName, senderModel) }
        synchronized(session.lock) {
            session.phase = TransferPhase.TRANSFERRING
            session.errorKey = null
        }
        try {
            session.sendControl(session.acceptMessage())
        } catch (_: Exception) {
            session.dispose(cancelled = false, notifyPeer = false)
            return
        }
        session.publish(force = true)
        session.controlLoop(generation, input)
    }

    private suspend fun handleResume(
        socket: SSLSocket,
        input: InputStream,
        output: OutputStream,
        peerFp: String,
        message: JSONObject
    ) {
        val sessionId = message.optString("sessionId")
        val token = message.optString("token")
        val session = activeSessions[sessionId]
        val valid = session != null &&
            session.peerFp.equals(peerFp, ignoreCase = true) &&
            constantTimeEquals(session.token, token) &&
            !session.phase.isFinished
        if (session == null || !valid) {
            runCatching {
                sendJson(
                    output,
                    JSONObject().put("t", "resume_failed").put("reason", "Session not available")
                )
            }
            return
        }
        val generation = session.attachControl(socket, input, output)
        synchronized(session.lock) {
            session.phase = if (session.paused) TransferPhase.PAUSED else TransferPhase.TRANSFERRING
            session.errorKey = null
        }
        try {
            session.sendControl(session.resumeMessage())
        } catch (_: Exception) {
            session.onControlLost(generation)
            return
        }
        session.publish(force = true)
        session.controlLoop(generation, input)
    }

    private suspend fun handleData(
        socket: SSLSocket,
        input: InputStream,
        output: OutputStream,
        peerFp: String,
        message: JSONObject
    ) {
        val sessionId = message.optString("sessionId")
        val token = message.optString("token")
        val session = activeSessions[sessionId]
        val valid = session != null &&
            session.peerFp.equals(peerFp, ignoreCase = true) &&
            constantTimeEquals(session.token, token) &&
            !session.phase.isFinished
        if (session == null || !valid) {
            runCatching {
                sendJson(output, JSONObject().put("t", "data_error").put("reason", "Session not available"))
            }
            return
        }
        try {
            sendJson(output, JSONObject().put("t", "data_ok"))
        } catch (_: Exception) {
            return
        }
        if (!session.registerDataSocket(socket)) return
        val buffer = ByteArray(TRANSFER_CHUNK_SIZE)
        try {
            while (currentCoroutineContext().isActive) {
                val header = ChunkFrames.readChunkHeader(input) ?: break
                val state = session.fileStates.getOrNull(header.fileIndex)
                    ?: throw IOException("Invalid file index")
                val expected = TransferProtocol.chunkLength(state.spec.size, header.chunkIndex)
                if (header.chunkIndex < 0 ||
                    header.chunkIndex >= TransferProtocol.chunkCount(state.spec.size) ||
                    header.length != expected
                ) {
                    throw IOException("Invalid chunk")
                }
                ChunkFrames.readChunkData(input, buffer, header.length)
                session.receiveChunk(header.fileIndex, header.chunkIndex, buffer, header.length)
                ChunkFrames.writeAck(output, header.fileIndex, header.chunkIndex, true)
            }
        } catch (_: Exception) {
            // A dropped channel is recovered by the sender opening a fresh one.
        } finally {
            session.unregisterDataSocket(socket)
            runCatching { socket.close() }
        }
    }

    private suspend fun awaitDecision(
        entry: PendingEntry,
        socket: SSLSocket,
        input: InputStream
    ): Boolean {
        val deadline = System.currentTimeMillis() + requestTimeoutMs
        try {
            socket.soTimeout = 300
            while (System.currentTimeMillis() < deadline) {
                decisionValue(entry)?.let { return it }
                try {
                    val message = ControlFrames.read(input)
                    if (message.optString("t") == "cancel") {
                        entry.rejectReason = "Canceled by sender"
                        entry.decision.complete(false)
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    // Keep polling so the user can still answer on either device.
                } catch (_: Exception) {
                    entry.rejectReason = "Canceled by sender"
                    entry.decision.complete(false)
                }
            }
            entry.rejectReason = entry.rejectReason ?: "Request timed out"
            entry.decision.complete(false)
        } finally {
            runCatching { socket.soTimeout = 0 }
        }
        return decisionValue(entry) ?: false
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun decisionValue(entry: PendingEntry): Boolean? =
        if (entry.decision.isCompleted) runCatching { entry.decision.getCompleted() }.getOrNull() else null

    private fun removePending(id: String) {
        synchronized(pendingLock) {
            pending.remove(id)
            _pending.value = pending.values.map { it.info }.sortedBy { it.createdAt }
        }
    }

    private fun publishSnapshot(ui: TransferSessionUi) {
        synchronized(flowLock) {
            snapshots[ui.id] = ui
            _sessions.value = snapshots.values.sortedBy { it.createdAt }
        }
    }

    private fun removeActive(session: ServerSession) {
        synchronized(sessionsMapLock) {
            activeSessions.remove(session.id, session)
        }
    }

    private fun errorJson(reason: String): JSONObject =
        JSONObject().put("t", "error").put("reason", reason)

    private data class PendingEntry(
        val info: PendingIncoming,
        val decision: CompletableDeferred<Boolean> = CompletableDeferred(),
        @Volatile var rejectReason: String? = null
    )

    private class FileState(
        val spec: TransferFileSpec,
        val partFile: File
    ) {
        val bits: BitSet = BitSet()
        var receivedBytes: Long = 0L
        var raf: RandomAccessFile? = null
        var channel: FileChannel? = null
        var data: ByteArray? = null

        fun ensureChannel() {
            if (channel == null || raf == null) {
                val file = RandomAccessFile(partFile, "rw")
                raf = file
                channel = file.channel
            }
        }

        fun closeChannel() {
            runCatching { channel?.close() }
            runCatching { raf?.close() }
            channel = null
            raf = null
        }
    }

    private inner class ServerSession(
        val id: String,
        val token: String,
        val peerFp: String,
        val senderName: String,
        val senderModel: String,
        private val senderTrusted: Boolean,
        private val code: String,
        private val transferKey: String,
        val files: List<TransferFileSpec>
    ) {
        val createdAt: Long = System.currentTimeMillis()
        val stagingDir: File = File(stagingRoot, id)
        val fileStates: List<FileState> = files.mapIndexed { index, spec ->
            FileState(spec, File(stagingDir, "$index.part"))
        }
        val totalBytes: Long = TransferProtocol.totalBytes(files) ?: 0L
        val totalTransferred = AtomicLong(0L)
        val lock = Any()
        val controlLock = Any()
        val dataSockets: MutableSet<SSLSocket> = ConcurrentHashMap.newKeySet()

        @Volatile
        var phase: TransferPhase = TransferPhase.CONNECTING
        @Volatile
        var errorKey: String? = null
        @Volatile
        var paused: Boolean = false

        private var controlSocket: SSLSocket? = null
        private var controlOutput: OutputStream? = null
        private var controlGeneration: Long = 0L
        private var resumeTimeoutJob: Job? = null
        private var speed: Long = 0L
        private var lastSpeedBytes: Long = 0L
        private var lastSpeedAt: Long = System.currentTimeMillis()
        private var lastPublishAt: Long = 0L
        private val publishLock = Any()
        private var lastUi: TransferSessionUi? = null
        private var savedNames: List<String> = emptyList()
        private var savedFolders: List<String> = emptyList()

        fun prepareStaging(): Boolean {
            return try {
                stagingDir.deleteRecursively()
                if (!stagingDir.mkdirs()) return false
                for (state in fileStates) {
                    RandomAccessFile(state.partFile, "rw").use { file ->
                        file.setLength(state.spec.size)
                    }
                }
                true
            } catch (_: Exception) {
                TransferStorage.deleteRecursively(stagingDir)
                false
            }
        }

        fun attachControl(socket: SSLSocket, input: InputStream, output: OutputStream): Long {
            val previous: SSLSocket?
            val generation: Long
            synchronized(lock) {
                previous = controlSocket
                controlSocket = socket
                controlOutput = output
                controlGeneration += 1L
                generation = controlGeneration
                resumeTimeoutJob?.cancel()
                resumeTimeoutJob = null
                errorKey = null
            }
            if (previous != null && previous !== socket) {
                runCatching { previous.close() }
            }
            return generation
        }

        fun sendControl(message: JSONObject) {
            val out = synchronized(lock) { controlOutput } ?: throw IOException("No control connection")
            synchronized(controlLock) {
                sendJson(out, message)
            }
        }

        fun acceptMessage(): JSONObject = JSONObject().apply {
            put("t", "accept")
            put("v", TRANSFER_PROTOCOL_VERSION)
            put("sessionId", id)
            put("token", token)
            put("chunkSize", TRANSFER_CHUNK_SIZE)
            put("files", bitsArray())
        }

        fun resumeMessage(): JSONObject = JSONObject().apply {
            put("t", "resume_ok")
            put("v", TRANSFER_PROTOCOL_VERSION)
            put("sessionId", id)
            put("token", token)
            put("chunkSize", TRANSFER_CHUNK_SIZE)
            put("files", bitsArray())
        }

        private fun bitsArray(): JSONArray = JSONArray().apply {
            fileStates.forEachIndexed { index, state ->
                val encoded = synchronized(state) { ChunkBits.encode(state.bits) }
                put(JSONObject().put("index", index).put("received", encoded))
            }
        }

        fun registerDataSocket(socket: SSLSocket): Boolean {
            if (phase.isFinished) return false
            dataSockets += socket
            return true
        }

        internal fun dropControlForTest() {
            val socket = synchronized(lock) { controlSocket }
            runCatching { socket?.close() }
        }

        fun unregisterDataSocket(socket: SSLSocket) {
            dataSockets -= socket
        }

        fun closeDataSockets() {
            val sockets = dataSockets.toList()
            dataSockets.clear()
            for (socket in sockets) runCatching { socket.close() }
        }

        fun closeAllData() {
            closeDataSockets()
            for (state in fileStates) {
                synchronized(state) { state.closeChannel() }
            }
        }

        fun receiveChunk(fileIndex: Int, chunkIndex: Int, data: ByteArray, length: Int) {
            val currentPhase = phase
            if (currentPhase.isFinished || currentPhase == TransferPhase.VERIFYING) {
                throw IOException("Session is not accepting data")
            }
            val state = fileStates[fileIndex]
            var added = 0L
            synchronized(state) {
                if (!state.bits.get(chunkIndex)) {
                    state.ensureChannel()
                    val channel = state.channel ?: throw IOException("No channel")
                    val buffer = ByteBuffer.wrap(data, 0, length)
                    var position = TransferProtocol.chunkOffset(chunkIndex)
                    while (buffer.hasRemaining()) {
                        val written = channel.write(buffer, position)
                        if (written <= 0) throw IOException("Could not write chunk")
                        position += written
                    }
                    state.bits.set(chunkIndex)
                    state.receivedBytes += length.toLong()
                    added = length.toLong()
                }
            }
            if (added > 0L) {
                totalTransferred.addAndGet(added)
                publish(force = false)
            }
        }

        fun allChunksReceived(): Boolean = fileStates.all { state ->
            synchronized(state) {
                state.bits.cardinality() == TransferProtocol.chunkCount(state.spec.size)
            }
        }

        suspend fun controlLoop(generation: Long, input: InputStream) {
            var finalized = false
            try {
                while (currentCoroutineContext().isActive) {
                    val message = ControlFrames.read(input)
                    when (message.optString("t")) {
                        "pause" -> {
                            synchronized(lock) {
                                paused = true
                                if (phase == TransferPhase.TRANSFERRING) phase = TransferPhase.PAUSED
                            }
                            publish(force = true)
                        }

                        "resume" -> {
                            synchronized(lock) {
                                paused = false
                                if (phase == TransferPhase.PAUSED) phase = TransferPhase.TRANSFERRING
                            }
                            publish(force = true)
                        }

                        "cancel" -> {
                            dispose(cancelled = true, notifyPeer = false)
                            return
                        }

                        "digests" -> {
                            finalized = true
                            val digests = TransferProtocol.sanitizeDigests(message.optJSONArray("sha256"))
                            if (digests == null || digests.size != fileStates.size) {
                                fail("File verification failed")
                            } else {
                                finalizeFiles(digests)
                            }
                            return
                        }
                    }
                }
            } catch (_: Exception) {
                // Connection closed or broken; handled below.
            } finally {
                if (!finalized && generation == synchronized(lock) { controlGeneration }) {
                    onControlLost(generation)
                }
            }
        }

        fun onControlLost(generation: Long) {
            val shouldReconnect = synchronized(lock) {
                if (generation != controlGeneration) return@synchronized false
                if (phase.isFinished || phase == TransferPhase.WAITING_APPROVAL) return@synchronized false
                controlSocket = null
                controlOutput = null
                phase = TransferPhase.RECONNECTING
                errorKey = "Connection interrupted"
                true
            }
            if (!shouldReconnect) return
            closeAllData()
            publish(force = true)
            val job = scope.launch {
                delay(resumeTimeoutMs)
                val timedOut = synchronized(lock) {
                    generation == controlGeneration && phase == TransferPhase.RECONNECTING
                }
                if (timedOut) {
                    fail("Connection interrupted")
                }
            }
            synchronized(lock) { resumeTimeoutJob = job }
        }

        private suspend fun finalizeFiles(digests: List<String>) {
            synchronized(lock) { phase = TransferPhase.VERIFYING }
            closeAllData()
            publish(force = true)
            try {
                if (!allChunksReceived()) throw IOException("Incomplete transfer")
                for (index in fileStates.indices) {
                    val state = fileStates[index]
                    val actual = TransferStorage.sha256(state.partFile)
                    if (!constantTimeEquals(actual, digests[index])) {
                        throw IOException("File verification failed")
                    }
                }
                val stored = TransferStorage.finalizeVerifiedFiles(
                    finalRoot = finalRoot,
                    stagingDir = stagingDir,
                    files = files,
                    sha256ByIndex = digests,
                    senderName = senderName
                )
                val primary = stored.filter { it.isPrimary }
                val names = primary.map { it.file.name }
                val folders = stored.map { it.folder }.distinctBy { it.absolutePath }
                synchronized(lock) {
                    savedNames = names
                    savedFolders = folders.map { it.absolutePath }
                    phase = TransferPhase.COMPLETED
                    errorKey = null
                    paused = false
                    speed = 0L
                }
                totalTransferred.set(totalBytes)
                removeActive(this)
                closeControlAfterDone()
                runCatching { TransferStorage.deleteRecursively(stagingDir) }
                runCatching { onFilesSaved(folders, senderName) }
                publish(force = true)
                runCatching {
                    sendControl(
                        JSONObject()
                            .put("t", "done")
                            .put("saved", JSONArray(names))
                    )
                }
                closeControl()
            } catch (error: Exception) {
                val key = when (error.message) {
                    "Incomplete transfer" -> "Incomplete transfer"
                    "File verification failed" -> "File verification failed"
                    else -> "Could not save files"
                }
                runCatching {
                    sendControl(JSONObject().put("t", "error").put("reason", key))
                }
                fail(key)
            }
        }

        private fun closeControlAfterDone() {
            // Keep the control stream open just long enough to deliver "done".
        }

        fun fail(key: String) {
            synchronized(lock) {
                if (phase.isFinished) return
                phase = TransferPhase.FAILED
                errorKey = key
                speed = 0L
            }
            removeActive(this)
            closeAllData()
            closeControl()
            TransferStorage.deleteRecursively(stagingDir)
            publish(force = true)
        }

        fun dispose(cancelled: Boolean, notifyPeer: Boolean) {
            synchronized(lock) {
                if (phase.isFinished) return
                phase = if (cancelled) TransferPhase.CANCELED else TransferPhase.FAILED
                speed = 0L
            }
            removeActive(this)
            if (notifyPeer) {
                runCatching { sendControl(JSONObject().put("t", "canceled")) }
            }
            closeAllData()
            closeControl()
            TransferStorage.deleteRecursively(stagingDir)
            publish(force = true)
        }

        private fun closeControl() {
            val socket = synchronized(lock) {
                val current = controlSocket
                controlSocket = null
                controlOutput = null
                current
            }
            runCatching { socket?.close() }
        }

        fun tick() {
            val now = System.currentTimeMillis()
            val bytes = totalTransferred.get()
            synchronized(lock) {
                if (!phase.isActive || phase == TransferPhase.WAITING_APPROVAL) return
                val elapsed = now - lastSpeedAt
                if (elapsed >= 400L) {
                    speed = ((bytes - lastSpeedBytes).coerceAtLeast(0L) * 1000L / elapsed)
                    lastSpeedBytes = bytes
                    lastSpeedAt = now
                }
            }
            publish(force = true)
        }

        fun publish(force: Boolean) {
            val now = System.currentTimeMillis()
            synchronized(publishLock) {
                if (!force && now - lastPublishAt < 80L) return
                lastPublishAt = now
                val ui = snapshot(now)
                if (force || ui != lastUi) {
                    lastUi = ui
                    publishSnapshot(ui)
                }
            }
        }

        private fun snapshot(now: Long): TransferSessionUi {
            val filesUi = ArrayList<TransferFileUi>(fileStates.size)
            for (state in fileStates) {
                synchronized(state) {
                    val count = TransferProtocol.chunkCount(state.spec.size)
                    filesUi += TransferFileUi(
                        name = TransferProtocol.safeDisplayName(state.spec.name),
                        mime = state.spec.mime,
                        size = state.spec.size,
                        transferred = if (count == 0) 0L else state.receivedBytes.coerceAtMost(state.spec.size),
                        done = state.bits.cardinality() == count,
                        primary = state.spec.isPrimary
                    )
                }
            }
            val currentPhase: TransferPhase
            val currentError: String?
            val currentSpeed: Long
            val names: List<String>
            val folders: List<String>
            synchronized(lock) {
                currentPhase = phase
                currentError = errorKey
                currentSpeed = if (currentPhase == TransferPhase.TRANSFERRING) speed else 0L
                names = savedNames
                folders = savedFolders
            }
            val transferred = if (currentPhase == TransferPhase.COMPLETED) totalBytes else totalTransferred.get()
            return TransferSessionUi(
                id = id,
                side = TransferSide.RECEIVER,
                peerName = senderName,
                peerModel = senderModel,
                peerFingerprint = peerFp,
                phase = currentPhase,
                verificationCode = code,
                files = filesUi,
                totalBytes = totalBytes,
                transferredBytes = transferred.coerceAtMost(totalBytes),
                speedBytesPerSec = currentSpeed,
                errorKey = currentError,
                savedNames = names,
                savedFolders = folders,
                trustedPeer = senderTrusted,
                createdAt = createdAt
            )
        }
    }

    companion object {
        private val nonceRegex = Regex("^[A-Za-z0-9_-]{8,128}$")
        private val keyRegex = Regex("^[A-Za-z0-9_-]{8,128}$")

        private fun sendJson(output: OutputStream, message: JSONObject) {
            synchronized(output) {
                ControlFrames.write(output, message)
            }
        }

        private fun constantTimeEquals(a: String, b: String): Boolean =
            MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }
}
