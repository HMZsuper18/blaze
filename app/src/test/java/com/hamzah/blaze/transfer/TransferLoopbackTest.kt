package com.hamzah.blaze.transfer

import com.hamzah.blaze.data.DownloadedMedia
import com.hamzah.blaze.data.MediaType
import com.hamzah.blaze.util.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun groupedTransferKeepsSidecarsWithMediaAndRenamesDuplicateItems(): Unit = runBlocking {
        val base = Files.createTempDirectory("blaze-transfer-grouped").toFile()
        val receiver = receiverIdentity("Receiver")
        val savedFolders = CopyOnWriteArrayList<File>()
        val server = testServer(base, receiver) { folders -> savedFolders.addAll(folders) }
        val acceptJob = launch {
            server.pendingFlow.collect { list ->
                val pending = list.firstOrNull() ?: return@collect
                delay(30)
                server.acceptRequest(pending.id)
            }
        }
        val port = server.startListening()

        val sourceA = File(base, "src-a/Lesson").apply { mkdirs() }
        val mainA = File(sourceA, "video.mp4").apply { writeBytes(patternBytes(1024)) }
        val captionA = File(sourceA, "captions.srt").apply {
            writeText("1\n00:00:00,000 --> 00:00:01,000\nLesson A caption\n")
        }
        val metadataA = File(sourceA, "metadata.json").apply {
            writeText(
                org.json.JSONObject()
                    .put("title", "Lesson A")
                    .put("url", "https://example.com/a")
                    .put("watchedMs", 5000)
                    .put("durationMs", 30000)
                    .toString()
            )
        }
        val thumbnailA = File(base, "cached-thumb-a.jpg").apply { writeBytes(patternBytes(80)) }

        val sourceB = File(base, "src-b/Lesson").apply { mkdirs() }
        val mainB = File(sourceB, "lesson-video.mp4").apply { writeBytes(patternBytes(737)) }
        val metadataB = File(sourceB, "metadata.json").apply {
            writeText(
                org.json.JSONObject()
                    .put("title", "Lesson B")
                    .put("thumbnail", "https://example.com/thumb-b.jpg")
                    .toString()
            )
        }
        val thumbnailB = File(base, "cached-thumb-b.png").apply { writeBytes(patternBytes(65)) }

        val items = listOf(
            DownloadedMedia(
                folder = sourceA,
                platform = Platform.YOUTUBE,
                title = "Lesson",
                mainFile = mainA,
                captionsFile = captionA,
                mediaType = MediaType.VIDEO,
                size = mainA.length(),
                lastModified = mainA.lastModified(),
                thumbnailUrl = null,
                thumbnailFile = thumbnailA,
                sourceUrl = null
            ),
            DownloadedMedia(
                folder = sourceB,
                platform = Platform.YOUTUBE,
                title = "Lesson",
                mainFile = mainB,
                captionsFile = null,
                mediaType = MediaType.VIDEO,
                size = mainB.length(),
                lastModified = mainB.lastModified(),
                thumbnailUrl = null,
                thumbnailFile = thumbnailB,
                sourceUrl = null
            )
        )
        val sources = TransferSelection.buildSources(items)
        val specs = sources.map { it.spec }
        assertEquals(2, TransferProtocol.mediaCount(specs))
        assertNull(TransferProtocol.validateFiles(specs))

        val sender = TransferSenderCore(
            identity = senderIdentity("Sender"),
            target = QrEndpoint("127.0.0.1", port, receiver.fingerprint, "Receiver", "Test phone"),
            sources = sources,
            ioDispatcher = Dispatchers.IO,
            channelCountOverride = 2
        )
        sender.start()
        withTimeout(45_000) { sender.join() }
        val state = sender.state.value
        assertEquals("error=${state.errorKey}", TransferPhase.COMPLETED, state.phase)
        assertEquals(sources.sumOf { it.spec.size }, state.transferredBytes)
        assertEquals(listOf("video.mp4", "lesson-video.mp4"), state.savedNames)
        assertEquals(2, savedFolders.size)

        val finalRoot = File(base, "final")
        val groups = finalRoot.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }.orEmpty()
        assertEquals(listOf("Lesson", "Lesson (2)"), groups.map { it.name })
        assertEquals(setOf("Lesson", "Lesson (2)"), savedFolders.map { it.name }.toSet())

        val firstFolder = groups[0]
        assertEquals(
            setOf("video.mp4", "captions.srt", "thumbnail.jpg", "metadata.json"),
            firstFolder.listFiles()?.map { it.name }?.toSet()
        )
        assertArrayEquals(patternBytes(1024), File(firstFolder, "video.mp4").readBytes())
        assertEquals(captionA.readText(), File(firstFolder, "captions.srt").readText())
        assertArrayEquals(patternBytes(80), File(firstFolder, "thumbnail.jpg").readBytes())
        val firstMetadata = org.json.JSONObject(File(firstFolder, "metadata.json").readText())
        assertEquals("Lesson A", firstMetadata.getString("title"))
        assertEquals("https://example.com/a", firstMetadata.getString("url"))
        assertEquals(5000L, firstMetadata.getLong("watchedMs"))
        assertEquals(30000L, firstMetadata.getLong("durationMs"))
        assertEquals("transfer", firstMetadata.getString("source"))
        assertEquals("Sender", firstMetadata.getString("sender"))
        assertEquals("video.mp4", firstMetadata.getString("originalName"))
        assertEquals(TransferStorage.sha256(mainA), firstMetadata.getString("sha256"))
        assertTrue(firstMetadata.getLong("receivedAt") > 0L)

        val secondFolder = groups[1]
        assertEquals(
            setOf("lesson-video.mp4", "thumbnail.png", "metadata.json"),
            secondFolder.listFiles()?.map { it.name }?.toSet()
        )
        assertArrayEquals(patternBytes(737), File(secondFolder, "lesson-video.mp4").readBytes())
        assertArrayEquals(patternBytes(65), File(secondFolder, "thumbnail.png").readBytes())
        val secondMetadata = org.json.JSONObject(File(secondFolder, "metadata.json").readText())
        assertEquals("Lesson B", secondMetadata.getString("title"))
        assertEquals("https://example.com/thumb-b.jpg", secondMetadata.getString("thumbnail"))
        assertEquals("transfer", secondMetadata.getString("source"))
        assertEquals("Sender", secondMetadata.getString("sender"))
        assertEquals("lesson-video.mp4", secondMetadata.getString("originalName"))
        assertEquals(TransferStorage.sha256(mainB), secondMetadata.getString("sha256"))

        val completed = server.sessionsFlow.value.firstOrNull { it.phase == TransferPhase.COMPLETED }
        assertNotNull(completed)
        assertEquals(2, completed!!.savedNames.size)
        assertEquals(2, completed.savedFolders.size)
        assertEquals(sources.size, completed.files.count { it.done })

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
