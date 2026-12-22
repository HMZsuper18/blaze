package com.hamzah.blaze.transfer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class TransferLoopbackTest {
    @Test
    fun usableSpaceUsesExistingParentWhenTransferFolderDoesNotExistYet(): Unit = runBlocking {
        val base = Files.createTempDirectory("blaze-space-test").toFile()
        try {
            val missing = File(base, "blaze/transferred")
            assertFalse(missing.exists())
            assertTrue(usableSpaceAt(missing) > 0L)
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun senderTransfersMixedFilesWithDuplicatesEmptyAndLargeFile(): Unit = runBlocking {
        val base = Files.createTempDirectory("blaze-transfer-test").toFile()
        val receiver = receiverIdentity("Receiver")
        val savedFolders = CopyOnWriteArrayList<File>()
        val server = testServer(base, receiver) { folders -> savedFolders.addAll(folders) }
        val acceptJob = launch {
            server.pendingFlow.collect { list ->
                val pending = list.firstOrNull() ?: return@collect
                delay(40)
                server.acceptRequest(pending.id)
            }
        }
        val port = server.startListening()
        val sourceDirA = File(base, "src-a").apply { mkdirs() }
        val sourceDirB = File(base, "src-b").apply { mkdirs() }
        val first = File(sourceDirA, "clip.txt").apply { writeText("first duplicate") }
        val second = File(sourceDirB, "clip.txt").apply { writeText("second duplicate is longer") }
        val empty = File(sourceDirA, "empty.bin").apply { writeBytes(ByteArray(0)) }
        val big = File(sourceDirA, "big.bin").apply { writeBytes(patternBytes(5 * 1024 * 1024 + 123)) }
        val sources = listOf(
            source(first, "file-0001", "text/plain"),
            source(second, "file-0002", "text/plain"),
            source(empty, "file-0003", "application/octet-stream"),
            source(big, "file-0004", "application/octet-stream")
        )
        val trustedCalls = AtomicInteger(0)
        val sender = TransferSenderCore(
            identity = senderIdentity("Sender"),
            target = QrEndpoint("127.0.0.1", port, receiver.fingerprint, "Receiver", "Test phone"),
            sources = sources,
            onPeerTrusted = { trustedCalls.incrementAndGet() },
            ioDispatcher = Dispatchers.IO,
            channelCountOverride = 2
        )
        sender.start()
        withTimeout(45_000) { sender.join() }
        val state = sender.state.value
        assertEquals("error=${state.errorKey}", TransferPhase.COMPLETED, state.phase)
        assertEquals(sources.sumOf { it.spec.size }, state.transferredBytes)
        assertEquals(4, state.savedNames.size)
        assertEquals(1, trustedCalls.get())
        assertEquals(4, savedFolders.size)

        val finalRoot = File(base, "final")
        val files = finalRoot.listFiles()?.filter { it.isDirectory }?.associateBy { it.name }.orEmpty()
        assertTrue(files.containsKey("clip.txt"))
        assertTrue(files.containsKey("clip (2).txt"))
        assertTrue(files.containsKey("empty.bin"))
        assertTrue(files.containsKey("big.bin"))
        assertEquals("first duplicate", File(files.getValue("clip.txt"), "clip.txt").readText())
        assertEquals("second duplicate is longer", File(files.getValue("clip (2).txt"), "clip (2).txt").readText())
        assertEquals(0L, File(files.getValue("empty.bin"), "empty.bin").length())
        assertEquals(big.length(), File(files.getValue("big.bin"), "big.bin").length())
        assertTrue(files.values.all { File(it, "metadata.json").isFile })
        assertFalse(File(base, "staging").listFiles()?.any { it.listFiles()?.isNotEmpty() == true } ?: false)

        val completed = server.sessionsFlow.value.firstOrNull { it.phase == TransferPhase.COMPLETED }
        assertNotNull(completed)
        assertEquals(4, completed!!.savedNames.size)
        assertEquals(4, completed.files.count { it.done })

        acceptJob.cancel()
        sender.close()
        server.shutdown()
        base.deleteRecursively()
    }

    @Test
    fun senderResumesAfterControlConnectionDrops(): Unit = runBlocking {
        val base = Files.createTempDirectory("blaze-transfer-resume").toFile()
        val receiver = receiverIdentity("Receiver")
        val server = testServer(base, receiver)
        val acceptJob = launch {
            server.pendingFlow.collect { list ->
                val pending = list.firstOrNull() ?: return@collect
                server.acceptRequest(pending.id)
            }
        }
        val port = server.startListening()
        val big = File(base, "resume.bin").apply { writeBytes(patternBytes(32 * 1024 * 1024 + 17)) }
        val source = source(big, "file-resume", "application/octet-stream")
        val sender = TransferSenderCore(
            identity = senderIdentity("Sender"),
            target = QrEndpoint("127.0.0.1", port, receiver.fingerprint, "Receiver", "Test phone"),
            sources = listOf(source),
            ioDispatcher = Dispatchers.IO,
            channelCountOverride = 1
        )
        val phases = java.util.Collections.synchronizedSet(HashSet<TransferPhase>())
        val phaseJob = launch {
            sender.state.collect { synchronized(phases) { phases += it.phase } }
        }
        sender.start()
        withTimeout(20_000) {
            while (sender.state.value.transferredBytes < TRANSFER_CHUNK_SIZE.toLong()) {
                delay(1)
            }
        }
        server.dropControlConnectionForTest()
        withTimeout(60_000) { sender.join() }
        assertEquals("error=${sender.state.value.errorKey}", TransferPhase.COMPLETED, sender.state.value.phase)
        assertTrue("Expected a reconnect phase, saw $phases", TransferPhase.RECONNECTING in phases)
        val finalFile = File(File(base, "final"), "resume.bin").let { File(it, "resume.bin") }
        assertTrue(finalFile.isFile)
        assertEquals(TransferStorage.sha256(big), TransferStorage.sha256(finalFile))

        phaseJob.cancel()
        acceptJob.cancel()
        sender.close()
        server.shutdown()
        base.deleteRecursively()
    }

    @Test
    fun receiverRejectionFailsSenderWithoutWritingFiles(): Unit = runBlocking {
        val base = Files.createTempDirectory("blaze-transfer-reject").toFile()
        val receiver = receiverIdentity("Receiver")
        val server = testServer(base, receiver)
        val rejectJob = launch {
            server.pendingFlow.collect { list ->
                val pending = list.firstOrNull() ?: return@collect
                server.rejectRequest(pending.id, "Receiver declined")
            }
        }
        val port = server.startListening()
        val file = File(base, "nope.txt").apply { writeText("no") }
        val sender = TransferSenderCore(
            identity = senderIdentity("Sender"),
            target = QrEndpoint("127.0.0.1", port, receiver.fingerprint, "Receiver", "Test phone"),
            sources = listOf(source(file, "file-reject", "text/plain")),
            ioDispatcher = Dispatchers.IO,
            channelCountOverride = 1
        )
        sender.start()
        withTimeout(20_000) { sender.join() }
        assertEquals(TransferPhase.FAILED, sender.state.value.phase)
        assertEquals("Receiver declined", sender.state.value.errorKey)
        val finalRoot = File(base, "final")
        assertFalse(finalRoot.exists() && finalRoot.listFiles()?.isNotEmpty() == true)

        rejectJob.cancel()
        sender.close()
        server.shutdown()
        base.deleteRecursively()
    }

    private fun testServer(
        base: File,
        receiver: DeviceIdentity,
        onFilesSaved: (List<File>) -> Unit = {}
    ): TransferServerCore {
        val finalRoot = File(base, "final")
        val stagingRoot = File(base, "staging")
        return TransferServerCore(
            identity = receiver,
            stagingRoot = stagingRoot,
            finalRoot = finalRoot,
            onFilesSaved = { folders, _ -> onFilesSaved(folders) },
            freeSpaceBytes = { 10L * 1024L * 1024L * 1024L },
            requestTimeoutMs = 5000L,
            resumeTimeoutMs = 5000L,
            ioDispatcher = Dispatchers.IO
        )
    }

    private fun receiverIdentity(name: String): DeviceIdentity = identity(name)

    private fun senderIdentity(name: String): DeviceIdentity = identity(name)

    private fun identity(name: String): DeviceIdentity {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val cert = SelfSignedCert.generate(pair, "Blaze-$name")
        return DeviceIdentity(UUID.randomUUID().toString(), name, "Test phone", pair.getPrivate(), cert)
    }

    private fun source(file: File, id: String, mime: String): TransferSource =
        TransferSource(
            spec = TransferFileSpec(id, file.name, file.length(), mime, file.lastModified()),
            file = file
        )

    private fun patternBytes(size: Int): ByteArray =
        ByteArray(size) { index -> ((index * 31 + (index ushr 8) * 7) and 0xFF).toByte() }
}
