package com.hamzah.blaze.transfer

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSocket

/**
 * Native sender for one Blaze device. All protocol and retry logic lives here
 * and is independent from Android so it can run in localhost JVM tests.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TransferSenderCore(
    private val identity: DeviceIdentity,
    private val target: QrEndpoint,
    private val sources: List<TransferSource>,
    private val onPeerTrusted: (QrEndpoint) -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val channelCountOverride: Int? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val stateLock = Any()
    private val fileSpecs = sources.map { it.spec }
    private val totalBytes = TransferProtocol.totalBytes(fileSpecs) ?: 0L
    private val totalChunkCount = fileSpecs.sumOf { TransferProtocol.chunkCount(it.size).toLong() }

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<TransferSessionUi> = _state.asStateFlow()

    private val paused = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)
    private val ackedLock = Any()
    private var ackedBits: Array<BitSet> = Array(fileSpecs.size) { BitSet() }
    private val fileAckedBytes = LongArray(fileSpecs.size)
    private val totalAckedBytes = AtomicLong(0L)

    @Volatile
    private var controlSocket: SSLSocket? = null
    @Volatile
    private var controlInput: InputStream? = null
    @Volatile
    private var controlOutput: OutputStream? = null
    private val controlWriteLock = Any()
    private val dataSockets: MutableSet<SSLSocket> = ConcurrentHashMap.newKeySet()

    private var runJob: Job? = null
    private var tickerJob: Job? = null
    private var lastSpeedBytes = 0L
    private var lastSpeedAt = System.currentTimeMillis()
    private var lastProgressPublishAt = 0L
    private var currentSessionId: String = ""
    private var currentSessionToken: String = ""

    private fun initialState(): TransferSessionUi = TransferSessionUi(
        id = "",
        side = TransferSide.SENDER,
        peerName = target.name,
        peerModel = target.model,
        peerFingerprint = target.fingerprint,
        phase = TransferPhase.CONNECTING,
        files = fileSpecs.map {
            TransferFileUi(
                name = TransferProtocol.safeDisplayName(it.name),
                mime = it.mime,
                size = it.size,
                transferred = 0L,
                done = false,
                primary = it.isPrimary
            )
        },
        totalBytes = totalBytes,
        createdAt = System.currentTimeMillis()
    )

    fun start() {
        if (runJob?.isActive == true) return
        val validation = TransferProtocol.validateFiles(fileSpecs)
        if (validation != null) {
            failState(validation)
            return
        }
        if (sources.any { !it.file.isFile }) {
            failState("File not found")
            return
        }
        tickerJob = scope.launch {
            while (isActive) {
                delay(450)
                tickSpeed()
            }
        }
        runJob = scope.launch { runInternal() }
    }

    suspend fun join() {
        runJob?.join()
    }

    fun pause() {
        if (cancelRequested.get()) return
        val current = _state.value
        if (current.phase != TransferPhase.TRANSFERRING) return
        paused.set(true)
        updateState { if (it.phase == TransferPhase.TRANSFERRING) it.copy(phase = TransferPhase.PAUSED, speedBytesPerSec = 0) else it }
        scope.launch { runCatching { sendControl(JSONObject().put("t", "pause")) } }
    }

    fun resume() {
        if (cancelRequested.get()) return
        val current = _state.value
        if (current.phase != TransferPhase.PAUSED) return
        paused.set(false)
        updateState { if (it.phase == TransferPhase.PAUSED) it.copy(phase = TransferPhase.TRANSFERRING) else it }
        scope.launch { runCatching { sendControl(JSONObject().put("t", "resume")) } }
    }

    fun cancel() {
        if (!cancelRequested.compareAndSet(false, true)) return
        val job = runJob
        if (job == null || !job.isActive) {
            markCanceled()
            return
        }
        scope.launch {
            runCatching { sendControl(JSONObject().put("t", "cancel")) }
            closeAllConnections()
            job.cancel()
        }
    }

    fun close() {
        cancel()
        tickerJob?.cancel()
        scope.cancel()
    }

    private suspend fun runInternal() {
        var accepted: AcceptedSession? = null
        var needsResume = false
        var failures = 0
        try {
            while (true) {
                if (cancelRequested.get()) {
                    markCanceled()
                    return
                }
                if (accepted == null) {
                    accepted = openAndRequest() ?: return
                } else if (needsResume) {
                    updateState {
                        it.copy(
                            phase = TransferPhase.RECONNECTING,
                            errorKey = "Connection interrupted",
                            speedBytesPerSec = 0L
                        )
                    }
                    val resumed = try {
                        resumeSession(accepted)
                    } catch (_: Exception) {
                        false
                    }
                    if (!resumed) {
                        failures++
                        if (failures > MAX_RETRIES) {
                            failState("Connection interrupted")
                            return
                        }
                        closeAllConnections()
                        delay(650L * failures)
                        continue
                    }
                    needsResume = false
                    failures = 0
                    updateState {
                        it.copy(
                            phase = if (paused.get()) TransferPhase.PAUSED else TransferPhase.TRANSFERRING,
                            errorKey = null
                        )
                    }
                }

                val before = ackedChunkCount()
                val outcome = try {
                    transferAttempt(accepted)
                } catch (error: TerminalTransferException) {
                    if (error.canceled) markCanceled(error.key) else failState(error.key)
                    return
                } catch (error: CancellationException) {
                    if (cancelRequested.get()) {
                        markCanceled()
                        return
                    }
                    throw error
                } catch (error: RetryableTransferException) {
                    AttemptOutcome.Retry(error.key)
                } catch (error: Exception) {
                    if (cancelRequested.get()) {
                        markCanceled()
                        return
                    }
                    AttemptOutcome.Retry("Connection interrupted")
                }
                if (outcome is AttemptOutcome.Completed) {
                    updateState {
                        it.copy(
                            phase = TransferPhase.COMPLETED,
                            transferredBytes = totalBytes,
                            speedBytesPerSec = 0L,
                            errorKey = null,
                            savedNames = outcome.saved,
                            files = buildFileUi(),
                            trustedPeer = true
                        )
                    }
                    return
                }
                closeAllConnections()
                val after = ackedChunkCount()
                if (after > before) failures = 0 else failures++
                if (failures > MAX_RETRIES) {
                    failState((outcome as AttemptOutcome.Retry).key)
                    return
                }
                updateState {
                    it.copy(
                        phase = TransferPhase.RECONNECTING,
                        errorKey = (outcome as AttemptOutcome.Retry).key,
                        speedBytesPerSec = 0L
                    )
                }
                needsResume = true
                delay(700L * (failures + 1))
            }
        } catch (error: CancellationException) {
            if (cancelRequested.get()) markCanceled() else throw error
        } catch (error: Exception) {
            if (cancelRequested.get()) markCanceled()
            else failState(if (error is RetryableTransferException) error.key else "Connection interrupted")
        } finally {
            tickerJob?.cancel()
            closeAllConnections()
            if (cancelRequested.get() && !_state.value.phase.isFinished) markCanceled()
        }
    }

    private suspend fun openAndRequest(): AcceptedSession? {
        updateState { it.copy(phase = TransferPhase.CONNECTING, errorKey = null) }
        val socket = try {
            TlsSupport.connect(identity, target.host, target.port, target.fingerprint)
        } catch (_: Exception) {
            failState("Could not connect")
            return null
        }
        attachControlSocket(socket)
        val clientNonce = TransferProtocol.randomHex(16)
        val request = JSONObject().apply {
            put("t", "request")
            put("v", TRANSFER_PROTOCOL_VERSION)
            put("fp", identity.fingerprint)
            put("name", identity.name)
            put("model", identity.model)
            put("nonce", clientNonce)
            put("transferKey", TransferProtocol.transferKey(identity.fingerprint, target.fingerprint, fileSpecs))
            put("files", TransferJson.filesToJson(fileSpecs))
        }
        try {
            sendControl(request)
        } catch (_: Exception) {
            if (cancelRequested.get()) markCanceled() else failState("Could not connect")
            return null
        }
        var usedNonce = false
        while (true) {
            val message = try {
                ControlFrames.read(controlInput ?: throw IOException("Missing control input"))
            } catch (_: Exception) {
                if (cancelRequested.get()) markCanceled() else failState("Connection interrupted")
                return null
            }
            when (message.optString("t")) {
                "hello" -> {
                    if (message.optInt("v", 0) != TRANSFER_PROTOCOL_VERSION) {
                        failState("Protocol version not supported")
                        return null
                    }
                    val serverNonce = message.optString("nonce")
                    if (serverNonce.isBlank()) {
                        failState("Invalid response")
                        return null
                    }
                    val code = TransferProtocol.verificationCode(
                        identity.fingerprint,
                        target.fingerprint,
                        clientNonce,
                        serverNonce
                    )
                    usedNonce = true
                    updateState {
                        it.copy(
                            phase = TransferPhase.WAITING_APPROVAL,
                            verificationCode = code,
                            errorKey = null
                        )
                    }
                }

                "accept" -> {
                    if (!usedNonce) {
                        failState("Invalid response")
                        return null
                    }
                    val accepted = parseAccepted(message) ?: run {
                        failState("Invalid response")
                        return null
                    }
                    currentSessionId = accepted.id
                    currentSessionToken = accepted.token
                    ackLockedSetBits(accepted.bits)
                    runCatching { onPeerTrusted(target) }
                    updateState {
                        it.copy(
                            id = accepted.id,
                            phase = if (paused.get()) TransferPhase.PAUSED else TransferPhase.TRANSFERRING,
                            errorKey = null,
                            trustedPeer = true,
                            files = buildFileUi(),
                            transferredBytes = totalAckedBytes.get().coerceAtMost(totalBytes)
                        )
                    }
                    return accepted
                }

                "reject", "error" -> {
                    val reason = message.optString("reason").ifBlank { "Receiver declined" }
                    failState(reason)
                    return null
                }

                else -> {
                    failState("Invalid response")
                    return null
                }
            }
        }
    }

    private suspend fun resumeSession(session: AcceptedSession): Boolean {
        val socket = try {
            TlsSupport.connect(identity, target.host, target.port, target.fingerprint)
        } catch (_: Exception) {
            return false
        }
        attachControlSocket(socket)
        try {
            sendControl(
                JSONObject()
                    .put("t", "resume")
                    .put("v", TRANSFER_PROTOCOL_VERSION)
                    .put("fp", identity.fingerprint)
                    .put("sessionId", session.id)
                    .put("token", session.token)
            )
            val message = ControlFrames.read(controlInput ?: throw IOException("Missing control input"))
            return when (message.optString("t")) {
                "resume_ok" -> {
                    if (message.optString("sessionId") != session.id) return false
                    val bits = parseBits(message) ?: return false
                    ackLockedSetBits(bits)
                    publishProgress(force = true)
                    true
                }

                "resume_failed", "reject", "error" -> false
                else -> false
            }
        } catch (_: Exception) {
            return false
        }
    }

    private suspend fun transferAttempt(session: AcceptedSession): AttemptOutcome {
        val input = controlInput ?: throw RetryableTransferException("Connection interrupted")
        val output = controlOutput ?: throw RetryableTransferException("Connection interrupted")
        val serverDone = CompletableDeferred<List<String>>()
        val serverDisconnected = CompletableDeferred<Unit>()
        val serverError = AtomicReference<String?>(null)

        val readerJob = scope.launch {
            try {
                while (isActive) {
                    val message = ControlFrames.read(input)
                    when (message.optString("t")) {
                        "done" -> {
                            serverDone.complete(parseStringList(message.optJSONArray("saved")))
                            closeDataSockets()
                            return@launch
                        }

                        "error" -> {
                            val key = message.optString("reason").ifBlank { "Transfer failed" }
                            serverError.set(key)
                            closeDataSockets()
                            return@launch
                        }

                        "canceled" -> {
                            serverError.set("Canceled by receiver")
                            closeDataSockets()
                            return@launch
                        }
                    }
                }
            } catch (_: Exception) {
                // Handled below as a dropped control channel.
            } finally {
                if (!serverDone.isCompleted && serverError.get() == null) {
                    serverDisconnected.complete(Unit)
                }
            }
        }

        try {
            updateState {
                it.copy(
                    phase = if (paused.get()) TransferPhase.PAUSED else TransferPhase.TRANSFERRING,
                    errorKey = null
                )
            }
            val hasWork = ackedChunkCount() < totalChunkCount
            if (hasWork) {
                val channelCount = chooseChannelCount(channelCountOverride, sources.size, totalBytes, totalChunkCount)
                val channels = ArrayList<DataChannel>(channelCount)
                try {
                    for (index in 0 until channelCount) {
                        channels += openDataChannel(session)
                    }
                    val cursor = TaskCursor(ackedSnapshot(), fileSpecs.map { TransferProtocol.chunkCount(it.size) })
                    coroutineScope {
                        (0 until channelCount).map { channelIndex ->
                            launch {
                                val buffer = ByteArray(TRANSFER_CHUNK_SIZE)
                                val reader = SourceReader()
                                try {
                                    val channel = channels[channelIndex]
                                    while (currentCoroutineContext().isActive) {
                                        if (cancelRequested.get()) throw CancellationException()
                                        if (paused.get()) {
                                            delay(60)
                                            continue
                                        }
                                        val task = cursor.next() ?: break
                                        sendChunk(channel, task, buffer, reader)
                                    }
                                } finally {
                                    reader.close()
                                }
                            }
                        }.joinAll()
                    }
                } catch (error: TerminalTransferException) {
                    throw error
                } catch (error: CancellationException) {
                    if (cancelRequested.get()) throw error
                    serverError.get()?.let { throw mapServerError(it) }
                    throw RetryableTransferException("Connection interrupted")
                } catch (error: Exception) {
                    serverError.get()?.let { throw mapServerError(it) }
                    if (serverDone.isCompleted) {
                        return AttemptOutcome.Completed(serverDone.getCompleted())
                    }
                    throw RetryableTransferException(
                        if (error is TerminalTransferException) error.key else "Connection interrupted"
                    )
                } finally {
                    for (channel in channels) channel.close()
                    closeDataSockets()
                }
            }

            if (cancelRequested.get()) throw CancellationException()
            serverError.get()?.let { throw mapServerError(it) }
            updateState {
                it.copy(
                    phase = TransferPhase.VERIFYING,
                    speedBytesPerSec = 0L,
                    transferredBytes = totalBytes,
                    files = buildFileUi()
                )
            }
            val digests = computeDigests()
            try {
                sendControl(
                    JSONObject()
                        .put("t", "digests")
                        .put("v", TRANSFER_PROTOCOL_VERSION)
                        .put("sessionId", session.id)
                        .put("sha256", JSONArray(digests))
                )
            } catch (_: Exception) {
                throw RetryableTransferException("Connection interrupted")
            }
            val deadline = System.currentTimeMillis() + VERIFY_TIMEOUT_MS
            while (true) {
                if (cancelRequested.get()) throw CancellationException()
                if (serverDone.isCompleted) {
                    return AttemptOutcome.Completed(serverDone.getCompleted())
                }
                serverError.get()?.let { throw mapServerError(it) }
                if (serverDisconnected.isCompleted) {
                    throw RetryableTransferException("Connection interrupted")
                }
                if (System.currentTimeMillis() > deadline) {
                    throw RetryableTransferException("Connection interrupted")
                }
                delay(60)
            }
        } finally {
            readerJob.cancel()
            closeDataSockets()
        }
    }

    private fun mapServerError(key: String): TerminalTransferException =
        if (key == "Canceled by receiver") {
            TerminalTransferException(key, canceled = true)
        } else {
            TerminalTransferException(key)
        }

    private fun openDataChannel(session: AcceptedSession): DataChannel {
        val socket = TlsSupport.connect(identity, target.host, target.port, target.fingerprint)
        try {
            socket.soTimeout = DATA_SOCKET_TIMEOUT_MS
            dataSockets += socket
            val input = socket.inputStream
            val output = socket.outputStream
            ControlFrames.write(
                output,
                JSONObject()
                    .put("t", "data")
                    .put("v", TRANSFER_PROTOCOL_VERSION)
                    .put("sessionId", session.id)
                    .put("token", session.token)
            )
            val response = ControlFrames.read(input)
            if (response.optString("t") != "data_ok") {
                throw IOException("Data channel rejected")
            }
            return DataChannel(socket, input, output)
        } catch (error: Exception) {
            dataSockets -= socket
            runCatching { socket.close() }
            throw error
        }
    }

    private fun sendChunk(
        channel: DataChannel,
        task: ChunkTask,
        buffer: ByteArray,
        reader: SourceReader
    ) {
        val spec = fileSpecs[task.fi]
        val length = TransferProtocol.chunkLength(spec.size, task.ci)
        reader.read(sources[task.fi].file, task.fi, TransferProtocol.chunkOffset(task.ci), buffer, length)
        ChunkFrames.writeChunk(channel.output, task.fi, task.ci, buffer, length)
        val ack = ChunkFrames.readAck(channel.input)
        if (!ack.ok || ack.fileIndex != task.fi || ack.chunkIndex != task.ci) {
            throw IOException("Invalid acknowledgement")
        }
        var added = 0L
        synchronized(ackedLock) {
            if (!ackedBits[task.fi].get(task.ci)) {
                ackedBits[task.fi].set(task.ci)
                fileAckedBytes[task.fi] += length.toLong()
                added = length.toLong()
            }
        }
        if (added > 0L) {
            totalAckedBytes.addAndGet(added)
            publishProgress(force = false)
        }
        if (Thread.currentThread().isInterrupted) throw IOException("Interrupted")
    }

    private fun computeDigests(): List<String> {
        val digests = ArrayList<String>(sources.size)
        val buffer = ByteArray(256 * 1024)
        for (source in sources) {
            if (!source.file.isFile || source.file.length() != source.spec.size) {
                throw TerminalTransferException("File changed")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(source.file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digests += TransferProtocol.hex(digest.digest())
        }
        return digests
    }

    private fun parseAccepted(message: JSONObject): AcceptedSession? {
        if (message.optInt("v", 0) != TRANSFER_PROTOCOL_VERSION) return null
        val id = message.optString("sessionId")
        val token = message.optString("token")
        if (id.isBlank() || id.length > 80 || token.isBlank() || token.length > 128) return null
        val bits = parseBits(message) ?: return null
        return AcceptedSession(id, token, bits)
    }

    private fun parseBits(message: JSONObject): Array<BitSet>? {
        val array = message.optJSONArray("files") ?: return null
        if (array.length() != fileSpecs.size) return null
        val bits = Array(fileSpecs.size) { BitSet() }
        val seen = BooleanArray(fileSpecs.size)
        for (entryIndex in 0 until array.length()) {
            val entry = array.optJSONObject(entryIndex) ?: return null
            val index = entry.optInt("index", -1)
            if (index !in fileSpecs.indices || seen[index]) return null
            val decoded = ChunkBits.decode(
                entry.optString("received"),
                TransferProtocol.chunkCount(fileSpecs[index].size)
            ) ?: return null
            seen[index] = true
            bits[index] = decoded
        }
        return if (seen.all { it }) bits else null
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (index in 0 until array.length()) {
            out += array.optString(index)
        }
        return out
    }

    private fun ackedSnapshot(): Array<BitSet> = synchronized(ackedLock) {
        Array(ackedBits.size) { index -> ackedBits[index].clone() as BitSet }
    }

    private fun ackLockedSetBits(bits: Array<BitSet>) {
        synchronized(ackedLock) {
            for (index in fileSpecs.indices) {
                ackedBits[index] = bits.getOrElse(index) { BitSet() }.clone() as BitSet
                fileAckedBytes[index] = ChunkBits.transferredBytes(ackedBits[index], fileSpecs[index])
            }
            totalAckedBytes.set(fileAckedBytes.sum())
        }
    }

    private fun ackedChunkCount(): Long = synchronized(ackedLock) {
        var count = 0L
        for (index in fileSpecs.indices) {
            count += ackedBits[index].cardinality().toLong()
        }
        count
    }

    private fun buildFileUi(): List<TransferFileUi> = synchronized(ackedLock) {
        fileSpecs.mapIndexed { index, spec ->
            val chunkCount = TransferProtocol.chunkCount(spec.size)
            TransferFileUi(
                name = TransferProtocol.safeDisplayName(spec.name),
                mime = spec.mime,
                size = spec.size,
                transferred = if (chunkCount == 0) 0L else fileAckedBytes[index].coerceAtMost(spec.size),
                done = ackedBits[index].cardinality() == chunkCount,
                primary = spec.isPrimary
            )
        }
    }

    private fun publishProgress(force: Boolean) {
        val now = System.currentTimeMillis()
        synchronized(stateLock) {
            if (!force && now - lastProgressPublishAt < 80L) return
            lastProgressPublishAt = now
            val current = _state.value
            _state.value = current.copy(
                files = buildFileUi(),
                transferredBytes = totalAckedBytes.get().coerceAtMost(totalBytes)
            )
        }
    }

    private fun tickSpeed() {
        val now = System.currentTimeMillis()
        synchronized(stateLock) {
            val current = _state.value
            if (current.phase.isFinished) return
            val elapsed = now - lastSpeedAt
            val speed = if (elapsed >= 300L && current.phase == TransferPhase.TRANSFERRING) {
                ((current.transferredBytes - lastSpeedBytes).coerceAtLeast(0L) * 1000L / elapsed)
            } else {
                0L
            }
            lastSpeedBytes = current.transferredBytes
            lastSpeedAt = now
            if (current.speedBytesPerSec != speed) {
                _state.value = current.copy(speedBytesPerSec = speed)
            }
        }
    }

    private fun updateState(transform: (TransferSessionUi) -> TransferSessionUi) {
        synchronized(stateLock) {
            val current = _state.value
            val next = transform(current)
            if (next != current) _state.value = next
        }
    }

    private fun failState(key: String) {
        updateState {
            if (it.phase.isFinished) it
            else it.copy(phase = TransferPhase.FAILED, errorKey = key, speedBytesPerSec = 0L)
        }
    }

    private fun markCanceled(key: String? = null) {
        updateState {
            if (it.phase.isFinished) it
            else it.copy(phase = TransferPhase.CANCELED, errorKey = key, speedBytesPerSec = 0L)
        }
    }

    private fun attachControlSocket(socket: SSLSocket) {
        closeAllConnections()
        controlSocket = socket
        controlInput = socket.inputStream
        controlOutput = socket.outputStream
    }

    private fun sendControl(message: JSONObject) {
        val out = controlOutput ?: throw IOException("No connection")
        synchronized(controlWriteLock) {
            ControlFrames.write(out, message)
        }
    }

    private fun closeDataSockets() {
        val sockets = dataSockets.toList()
        dataSockets.clear()
        for (socket in sockets) runCatching { socket.close() }
    }

    private fun closeAllConnections() {
        closeDataSockets()
        val socket = controlSocket
        controlSocket = null
        controlInput = null
        controlOutput = null
        runCatching { socket?.close() }
    }

    private data class AcceptedSession(
        val id: String,
        val token: String,
        val bits: Array<BitSet>
    )

    private data class ChunkTask(val fi: Int, val ci: Int)

    private data class DataChannel(
        val socket: SSLSocket,
        val input: InputStream,
        val output: OutputStream
    ) {
        fun close() {
            runCatching { socket.close() }
        }
    }

    private class TaskCursor(
        private val bits: Array<BitSet>,
        private val chunkCounts: List<Int>
    ) {
        private var fileIndex = 0
        private var chunkIndex = 0

        @Synchronized
        fun next(): ChunkTask? {
            while (fileIndex < bits.size) {
                val chunkCount = chunkCounts.getOrNull(fileIndex) ?: 0
                if (chunkIndex >= chunkCount) {
                    fileIndex++
                    chunkIndex = 0
                    continue
                }
                val fi = fileIndex
                val ci = chunkIndex
                chunkIndex++
                if (!bits[fi].get(ci)) return ChunkTask(fi, ci)
            }
            return null
        }
    }

    private inner class SourceReader {
        private val channels = HashMap<Int, FileChannel>()

        fun read(file: File, fileIndex: Int, offset: Long, buffer: ByteArray, length: Int) {
            val channel = channels.getOrPut(fileIndex) {
                FileInputStream(file).channel
            }
            val byteBuffer = ByteBuffer.wrap(buffer, 0, length)
            var position = offset
            while (byteBuffer.hasRemaining()) {
                val read = channel.read(byteBuffer, position)
                if (read < 0) throw TerminalTransferException("File changed")
                if (read == 0) throw IOException("File read stalled")
                position += read
            }
        }

        fun close() {
            for (channel in channels.values) runCatching { channel.close() }
            channels.clear()
        }
    }

    private sealed interface AttemptOutcome {
        data class Completed(val saved: List<String>) : AttemptOutcome
        data class Retry(val key: String) : AttemptOutcome
    }

    private class TerminalTransferException(val key: String, val canceled: Boolean = false) : Exception(key)
    private class RetryableTransferException(val key: String) : Exception(key)

    companion object {
        private const val MAX_RETRIES = 3
        private const val DATA_SOCKET_TIMEOUT_MS = 60_000
        private const val VERIFY_TIMEOUT_MS = 120_000L

        fun chooseChannelCount(
            override: Int?,
            fileCount: Int,
            totalBytes: Long,
            totalChunks: Long
        ): Int {
            if (override != null) return override.coerceIn(1, 4)
            if (totalChunks <= 1L) return 1
            val base = when {
                fileCount == 1 && totalBytes <= TRANSFER_CHUNK_SIZE.toLong() -> 1
                totalBytes >= 16L * 1024L * 1024L || fileCount >= 4 -> 4
                else -> 2
            }
            return base.coerceAtMost(totalChunks.coerceAtMost(4L).toInt().coerceAtLeast(1)).coerceIn(1, 4)
        }
    }
}
