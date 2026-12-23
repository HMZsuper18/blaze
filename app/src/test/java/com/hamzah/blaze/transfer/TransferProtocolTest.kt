package com.hamzah.blaze.transfer

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.BitSet

class TransferProtocolTest {
    @Test
    fun chunkMathHandlesEmptyAndPartialChunks() {
        assertEquals(0, TransferProtocol.chunkCount(0L))
        assertEquals(0, TransferProtocol.chunkLength(0L, 0))
        assertEquals(1, TransferProtocol.chunkCount(1L))
        assertEquals(1, TransferProtocol.chunkCount(TRANSFER_CHUNK_SIZE.toLong()))
        assertEquals(2, TransferProtocol.chunkCount(TRANSFER_CHUNK_SIZE.toLong() + 1L))
        assertEquals(TRANSFER_CHUNK_SIZE, TransferProtocol.chunkLength(TRANSFER_CHUNK_SIZE.toLong() + 1L, 0))
        assertEquals(1, TransferProtocol.chunkLength(TRANSFER_CHUNK_SIZE.toLong() + 1L, 1))
        assertEquals(TRANSFER_CHUNK_SIZE.toLong(), TransferProtocol.chunkOffset(1))
    }

    @Test
    fun qrRoundTripsArabicNamesAndRejectsBadPayloads() {
        val endpoint = QrEndpoint(
            host = "192.168.1.20",
            port = 45679,
            fingerprint = "ab".repeat(32),
            name = "تليفون أحمد",
            model = "Xiaomi 14"
        )
        val payload = TransferProtocol.encodeQr(endpoint)
        val parsed = TransferProtocol.parseQr(payload)
        assertEquals(endpoint, parsed)
        assertNull(TransferProtocol.parseQr("https://example.com"))
        assertNull(TransferProtocol.parseQr(payload.replace("p=45679", "p=80")))
        assertNull(TransferProtocol.parseQr(payload.replace(endpoint.fingerprint, "not-a-fingerprint")))
        assertNull(TransferProtocol.parseQr(payload.replace("h=192.168.1.20", "h=bad host")))
    }

    @Test
    fun verificationCodeIsSymmetricAndDependsOnBothNonces() {
        val a = "11".repeat(32)
        val b = "22".repeat(32)
        val one = TransferProtocol.verificationCode(a, b, "client-nonce", "server-nonce")
        val two = TransferProtocol.verificationCode(b, a, "client-nonce", "server-nonce")
        assertEquals(one, two)
        assertEquals(6, one.length)
        assertNotEquals(one, TransferProtocol.verificationCode(a, b, "client-nonce", "other-nonce"))
        assertNotEquals(one, TransferProtocol.verificationCode(a, b, "other-client", "server-nonce"))
    }

    @Test
    fun transferKeyIsStableAndSensitiveToFileChanges() {
        val files = listOf(
            TransferFileSpec("id-1", "one.jpg", 10L, "image/jpeg", 1L),
            TransferFileSpec("id-2", "two.mp4", 20L, "video/mp4", 2L)
        )
        val key = TransferProtocol.transferKey("aa", "bb", files)
        assertEquals(key, TransferProtocol.transferKey("aa", "bb", files))
        assertNotEquals(
            key,
            TransferProtocol.transferKey("aa", "bb", files + TransferFileSpec("id-3", "three.mp3", 1L, "audio/mpeg", 3L))
        )
    }

    @Test
    fun safeDisplayNameStripsPathsAndKeepsExtensions() {
        assertEquals("clip.mp4", TransferProtocol.safeDisplayName("../../DCIM/clip.mp4"))
        assertEquals("my_video.mkv", TransferProtocol.safeDisplayName("my:video.mkv"))
        assertEquals("file", TransferProtocol.safeDisplayName("  ..  "))
        val long = TransferProtocol.safeDisplayName("a".repeat(400) + ".mp4")
        assertTrue(long.endsWith(".mp4"))
        assertTrue(long.toByteArray(Charsets.UTF_8).size <= 180)
    }

    @Test
    fun duplicateNamesArePreservedWithRenaming() {
        assertEquals("clip.mp4", TransferProtocol.uniqueName("clip.mp4", setOf("other.mp4")))
        assertEquals("clip (2).mp4", TransferProtocol.uniqueName("clip.mp4", setOf("clip.mp4")))
        assertEquals("clip (3).mp4", TransferProtocol.uniqueName("clip.mp4", setOf("clip.mp4", "CLIP (2).MP4")))
        assertEquals("README (2)", TransferProtocol.uniqueName("README", setOf("README")))
    }

    @Test
    fun manifestValidationRejectsEmptyAndOverflowingLists() {
        assertNotNull(TransferProtocol.validateFiles(emptyList()))
        assertNotNull(
            TransferProtocol.validateFiles(
                List(TRANSFER_MAX_FILES + 1) { TransferFileSpec("id-$it", "f$it", 1L, "text/plain", 0L) }
            )
        )
        assertNotNull(TransferProtocol.validateFiles(listOf(TransferFileSpec("id", "a", -1L, "text/plain", 0L))))
        assertNull(TransferProtocol.totalBytes(listOf(TransferFileSpec("a", "a", Long.MAX_VALUE, "", 0L), TransferFileSpec("b", "b", 1L, "", 0L))))
        assertNull(TransferProtocol.validateFiles(listOf(TransferFileSpec("id", "a", 0L, "text/plain", 0L))))
    }

    @Test
    fun groupedManifestRoundTripsWhileLegacySpecsStayUntouched() {
        val legacyObj = JSONObject()
            .put("id", "legacy-1")
            .put("name", "clip.mp4")
            .put("size", 10)
            .put("mime", "video/mp4")
            .put("lastModified", 5)
        val legacy = TransferFileSpec.fromJson(legacyObj)!!
        assertEquals("", legacy.groupId)
        assertEquals("", legacy.groupName)
        assertEquals("", legacy.role)
        assertFalse(legacyObj.has("groupId"))
        assertTrue(legacy.isPrimary)

        val grouped = listOf(
            TransferFileSpec("g-main", "video.mp4", 100, "video/mp4", 1, "group-1", "Lesson", TransferFileRole.MAIN),
            TransferFileSpec("g-cap", "captions.srt", 20, "application/x-subrip", 2, "group-1", "Lesson", TransferFileRole.CAPTION),
            TransferFileSpec("g-thumb", "thumbnail.jpg", 10, "image/jpeg", 3, "group-1", "Lesson", TransferFileRole.THUMBNAIL),
            TransferFileSpec("g-meta", "metadata.json", 5, "application/json", 4, "group-1", "Lesson", TransferFileRole.METADATA)
        )
        val array = TransferJson.filesToJson(grouped)
        val parsed = TransferJson.filesFromJson(array)!!
        assertEquals(grouped, parsed)
        assertNull(TransferProtocol.validateFiles(parsed))
        assertEquals(1, TransferProtocol.mediaCount(parsed))
        assertEquals(listOf("video.mp4"), TransferProtocol.mediaFiles(parsed).map { it.name })
        assertEquals(2, TransferProtocol.mediaCount(listOf(legacy) + TransferFileSpec("legacy-2", "two.mp3", 5, "audio/mpeg", 6)))
    }

    @Test
    fun groupedManifestRejectsMalformedGroups() {
        val main = TransferFileSpec("a", "video.mp4", 10, "video/mp4", 1, "group-1", "Lesson", TransferFileRole.MAIN)
        val caption = TransferFileSpec("b", "captions.srt", 5, "application/x-subrip", 2, "group-1", "Lesson", TransferFileRole.CAPTION)
        assertNotNull(TransferProtocol.validateFiles(listOf(caption)))
        assertNotNull(TransferProtocol.validateFiles(listOf(main, main.copy(id = "a2"))))
        assertNotNull(TransferProtocol.validateFiles(listOf(main.copy(role = "unknown"))))
        assertNotNull(TransferProtocol.validateFiles(listOf(main.copy(groupId = "bad group id"))))
        assertNotNull(TransferProtocol.validateFiles(listOf(main, caption.copy(groupName = "Other"))))
        assertNotNull(TransferProtocol.validateFiles(listOf(main.copy(groupName = ""))))
        assertNotNull(TransferProtocol.validateFiles(listOf(main.copy(groupId = "", groupName = "", role = TransferFileRole.MAIN))))
        assertNotNull(TransferProtocol.validateFiles(listOf(main, caption.copy(groupId = "group-2"))))
        assertNull(TransferProtocol.validateFiles(listOf(main, caption)))
    }

    @Test
    fun base64AndChunkBitsRoundTrip() {
        for (size in 0..40) {
            val data = ByteArray(size) { (it * 37 + 11).toByte() }
            assertArrayEquals(data, Base64Codec.decode(Base64Codec.encode(data)))
        }
        assertNull(Base64Codec.decode("a"))
        assertNull(Base64Codec.decode("****"))
        val bits = BitSet().apply {
            set(0)
            set(3)
            set(10)
        }
        val encoded = ChunkBits.encode(bits)
        assertEquals(bits, ChunkBits.decode(encoded, 12))
        assertNull(ChunkBits.decode(encoded, 5))
        assertNull(ChunkBits.decode("!!!!", 5))
    }

    @Test
    fun controlAndChunkFramesRoundTrip() {
        val controlOut = ByteArrayOutputStream()
        val message = JSONObject().put("t", "hello").put("v", 1).put("name", "بلاز")
        ControlFrames.write(controlOut, message)
        val read = ControlFrames.read(ByteArrayInputStream(controlOut.toByteArray()))
        assertEquals("hello", read.getString("t"))
        assertEquals("بلاز", read.getString("name"))

        val chunkOut = ByteArrayOutputStream()
        val payload = byteArrayOf(1, 2, 3, 4, 5)
        ChunkFrames.writeChunk(chunkOut, 2, 7, payload, payload.size)
        val chunkIn = ByteArrayInputStream(chunkOut.toByteArray())
        val header = ChunkFrames.readChunkHeader(chunkIn)
        assertEquals(ChunkHeader(2, 7, 5), header)
        val target = ByteArray(5)
        ChunkFrames.readChunkData(chunkIn, target, 5)
        assertArrayEquals(payload, target)

        val ackOut = ByteArrayOutputStream()
        ChunkFrames.writeAck(ackOut, 2, 7, true)
        assertEquals(AckFrame(2, 7, true), ChunkFrames.readAck(ByteArrayInputStream(ackOut.toByteArray())))
        assertFalse(ChunkFrames.readAck(ByteArrayInputStream(ByteArrayOutputStream().apply {
            ChunkFrames.writeAck(this, 1, 1, false)
        }.toByteArray())).ok)
    }
}
