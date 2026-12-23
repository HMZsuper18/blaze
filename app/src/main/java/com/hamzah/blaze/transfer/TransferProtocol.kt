package com.hamzah.blaze.transfer

import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.BitSet
import java.util.Locale

object TransferProtocol {
    const val QR_PREFIX = "blaze://transfer/v1?"
    const val SERVICE_TYPE = "_blaze._tcp."
    const val DISCOVERY_UDP_PORT = 45678
    private const val MAX_NAME_BYTES = 180

    private val fingerprintRegex = Regex("^[0-9a-f]{64}$")
    private val extensionRegex = Regex("^[A-Za-z0-9]{1,10}$")
    private val illegalChars = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    fun isValidFingerprint(value: String): Boolean =
        fingerprintRegex.matches(value.lowercase(Locale.US))

    fun normalizeFingerprint(value: String): String = value.trim().lowercase(Locale.US)

    fun sanitizePeerName(raw: String, fallback: String = "Blaze device"): String =
        raw.filter { it.code >= 0x20 && it.code != 0x7F }
            .trim()
            .take(80)
            .ifBlank { fallback }

    fun sanitizeModel(raw: String): String =
        raw.filter { it.code >= 0x20 && it.code != 0x7F }
            .trim()
            .take(60)

    fun chunkCount(size: Long): Int {
        if (size <= 0L) return 0
        return ((size + TRANSFER_CHUNK_SIZE - 1L) / TRANSFER_CHUNK_SIZE.toLong()).toInt()
    }

    fun chunkOffset(chunkIndex: Int): Long = chunkIndex.toLong() * TRANSFER_CHUNK_SIZE.toLong()

    fun chunkLength(size: Long, chunkIndex: Int): Int {
        if (size <= 0L) return 0
        val offset = chunkOffset(chunkIndex)
        if (offset >= size) return 0
        return minOf(TRANSFER_CHUNK_SIZE.toLong(), size - offset).toInt()
    }

    fun safeDisplayName(raw: String, fallback: String = "file"): String {
        val leaf = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = buildString(leaf.length) {
            for (char in leaf) {
                when {
                    char.code < 0x20 || char.code == 0x7F -> append('_')
                    char in illegalChars -> append('_')
                    else -> append(char)
                }
            }
        }.trim().trim('.', ' ').ifBlank { fallback }

        val dot = cleaned.lastIndexOf('.')
        val rawExt = if (dot > 0 && dot < cleaned.length - 1) cleaned.substring(dot + 1) else ""
        val ext = if (extensionRegex.matches(rawExt)) rawExt else ""
        val base = if (ext.isNotEmpty()) cleaned.dropLast(ext.length + 1) else cleaned
        val suffix = if (ext.isNotEmpty()) ".$ext" else ""
        val suffixBytes = suffix.toByteArray(Charsets.UTF_8).size
        val baseLimit = (MAX_NAME_BYTES - suffixBytes).coerceAtLeast(32)
        val trimmedBase = truncateUtf8(base, baseLimit).trim().trim('.', ' ').ifBlank { fallback }
        return trimmedBase + suffix
    }

    fun uniqueName(desired: String, existing: Set<String>): String {
        val lower = existing.asSequence().map { it.lowercase(Locale.US) }.toHashSet()
        if (desired.lowercase(Locale.US) !in lower) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var index = 2
        while (true) {
            val candidate = "$base ($index)$ext"
            if (candidate.lowercase(Locale.US) !in lower) return candidate
            index++
        }
    }

    fun verificationCode(
        fingerprintA: String,
        fingerprintB: String,
        clientNonce: String,
        serverNonce: String
    ): String {
        val fps = listOf(fingerprintA.lowercase(Locale.US), fingerprintB.lowercase(Locale.US)).sorted()
        val input = buildString {
            append(fps[0]).append('|').append(fps[1]).append('|')
            append("client=").append(clientNonce).append("|server=").append(serverNonce)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        var number = 0L
        for (index in 0 until 4) {
            number = (number shl 8) or (digest[index].toLong() and 0xFFL)
        }
        return String.format(Locale.US, "%06d", number % 1_000_000L)
    }

    fun transferKey(
        senderFingerprint: String,
        receiverFingerprint: String,
        files: List<TransferFileSpec>
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(senderFingerprint.lowercase(Locale.US).toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(receiverFingerprint.lowercase(Locale.US).toByteArray(Charsets.UTF_8))
        for (file in files) {
            digest.update(0)
            digest.update(file.id.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(file.size.toString().toByteArray(Charsets.UTF_8))
        }
        return hex(digest.digest())
    }

    fun sha256Hex(bytes: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun hex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (index in bytes.indices) {
            val value = bytes[index].toInt() and 0xFF
            out[index * 2] = digits[value ushr 4]
            out[index * 2 + 1] = digits[value and 0x0F]
        }
        return String(out)
    }

    fun randomHex(bytes: Int = 16): String {
        val data = ByteArray(bytes)
        java.security.SecureRandom().nextBytes(data)
        return hex(data)
    }

    fun encodeQr(endpoint: QrEndpoint): String {
        val host = URLEncoder.encode(endpoint.host, "UTF-8")
        val name = URLEncoder.encode(sanitizePeerName(endpoint.name), "UTF-8")
        val model = URLEncoder.encode(sanitizeModel(endpoint.model), "UTF-8")
        return QR_PREFIX +
            "h=$host&p=${endpoint.port}&fp=${endpoint.fingerprint.lowercase(Locale.US)}" +
            "&n=$name&m=$model"
    }

    fun parseQr(raw: String): QrEndpoint? {
        val text = raw.trim()
        if (!text.startsWith(QR_PREFIX)) return null
        val params = HashMap<String, String>()
        for (pair in text.removePrefix(QR_PREFIX).split('&')) {
            val split = pair.indexOf('=')
            if (split <= 0) return null
            val key = pair.substring(0, split)
            val value = runCatching {
                URLDecoder.decode(pair.substring(split + 1), "UTF-8")
            }.getOrNull() ?: return null
            params[key] = value
        }
        val host = params["h"]?.trim().orEmpty()
        if (host.isEmpty() || host.length > 255) return null
        if (host.any { it.isWhitespace() || it == '/' || it == '\\' || it == '@' }) return null
        val port = params["p"]?.toIntOrNull() ?: return null
        if (port !in 1024..65535) return null
        val fp = normalizeFingerprint(params["fp"].orEmpty())
        if (!isValidFingerprint(fp)) return null
        return QrEndpoint(
            host = host,
            port = port,
            fingerprint = fp,
            name = sanitizePeerName(params["n"].orEmpty()),
            model = sanitizeModel(params["m"].orEmpty())
        )
    }

    fun validateFiles(files: List<TransferFileSpec>): String? {
        if (files.isEmpty()) return "No files selected"
        if (files.size > TRANSFER_MAX_FILES) return "Too many files"
        for (file in files) {
            if (file.id.isBlank() || file.id.length > 80) return "Invalid file"
            if (file.size < 0L) return "Invalid file"
            if (safeDisplayName(file.name).isBlank()) return "Invalid file"
            if (file.isGrouped) {
                if (!TransferFileRole.GROUP_ID_REGEX.matches(file.groupId)) return "Invalid file"
                if (safeDisplayName(file.groupName, fallback = "").isBlank()) return "Invalid file"
                if (file.role !in TransferFileRole.ALL) return "Invalid file"
            } else if (file.groupName.isNotEmpty() || file.role.isNotEmpty()) {
                return "Invalid file"
            }
        }
        val grouped = files.filter { it.isGrouped }.groupBy { it.groupId }
        for (group in grouped.values) {
            if (group.count { it.role == TransferFileRole.MAIN } != 1) return "Invalid file"
            if (group.map { it.groupName }.distinct().size != 1) return "Invalid file"
        }
        if (totalBytes(files) == null) return "Invalid file"
        return null
    }

    fun mediaFiles(files: List<TransferFileSpec>): List<TransferFileSpec> =
        files.filter { it.isPrimary }

    fun mediaCount(files: List<TransferFileSpec>): Int =
        mediaFiles(files).size

    fun totalBytes(files: List<TransferFileSpec>): Long? {
        var total = 0L
        for (file in files) {
            if (file.size < 0L) return null
            if (Long.MAX_VALUE - total < file.size) return null
            total += file.size
        }
        return total
    }

    fun sanitizeDigests(raw: org.json.JSONArray?): List<String>? {
        if (raw == null) return null
        val out = ArrayList<String>(raw.length())
        for (index in 0 until raw.length()) {
            val value = raw.optString(index).lowercase(Locale.US)
            if (!isValidFingerprint(value)) return null
            out += value
        }
        return out
    }

    private fun truncateUtf8(value: String, maxBytes: Int): String {
        if (value.toByteArray(Charsets.UTF_8).size <= maxBytes) return value
        var bytes = 0
        val out = StringBuilder()
        var index = 0
        while (index < value.length) {
            val cp = value.codePointAt(index)
            val text = String(Character.toChars(cp))
            val size = text.toByteArray(Charsets.UTF_8).size
            if (bytes + size > maxBytes) break
            out.append(text)
            bytes += size
            index += Character.charCount(cp)
        }
        return out.toString()
    }
}

object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val decodeMap = IntArray(128) { -1 }.also { map ->
        ALPHABET.forEachIndexed { index, char -> map[char.code] = index }
    }

    fun encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val out = StringBuilder((data.size + 2) / 3 * 4)
        var index = 0
        while (index + 3 <= data.size) {
            val a = data[index].toInt() and 0xFF
            val b = data[index + 1].toInt() and 0xFF
            val c = data[index + 2].toInt() and 0xFF
            out.append(ALPHABET[a ushr 2])
            out.append(ALPHABET[((a and 0x03) shl 4) or (b ushr 4)])
            out.append(ALPHABET[((b and 0x0F) shl 2) or (c ushr 6)])
            out.append(ALPHABET[c and 0x3F])
            index += 3
        }
        val remaining = data.size - index
        if (remaining == 1) {
            val a = data[index].toInt() and 0xFF
            out.append(ALPHABET[a ushr 2])
            out.append(ALPHABET[(a and 0x03) shl 4])
        } else if (remaining == 2) {
            val a = data[index].toInt() and 0xFF
            val b = data[index + 1].toInt() and 0xFF
            out.append(ALPHABET[a ushr 2])
            out.append(ALPHABET[((a and 0x03) shl 4) or (b ushr 4)])
            out.append(ALPHABET[(b and 0x0F) shl 2])
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray? {
        if (text.isEmpty()) return ByteArray(0)
        if (text.length % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(text.length / 4 * 3)
        var index = 0
        while (index < text.length) {
            val remaining = text.length - index
            val c0 = decodeChar(text[index])
            val c1 = if (index + 1 < text.length) decodeChar(text[index + 1]) else return null
            if (c0 < 0 || c1 < 0) return null
            if (remaining >= 4) {
                val c2 = decodeChar(text[index + 2])
                val c3 = decodeChar(text[index + 3])
                if (c2 < 0 || c3 < 0) return null
                out.write((c0 shl 2) or (c1 ushr 4))
                out.write(((c1 and 0x0F) shl 4) or (c2 ushr 2))
                out.write(((c2 and 0x03) shl 6) or c3)
                index += 4
            } else if (remaining == 2) {
                out.write((c0 shl 2) or (c1 ushr 4))
                index += 2
            } else if (remaining == 3) {
                val c2 = decodeChar(text[index + 2])
                if (c2 < 0) return null
                out.write((c0 shl 2) or (c1 ushr 4))
                out.write(((c1 and 0x0F) shl 4) or (c2 ushr 2))
                index += 3
            } else {
                return null
            }
        }
        return out.toByteArray()
    }

    private fun decodeChar(char: Char): Int {
        if (char.code >= 128) return -1
        return decodeMap[char.code]
    }
}

object ChunkBits {
    fun encode(bits: BitSet): String = Base64Codec.encode(bits.toByteArray())

    fun decode(text: String, chunkCount: Int): BitSet? {
        val bytes = Base64Codec.decode(text) ?: return null
        val bits = BitSet.valueOf(bytes)
        if (bits.length() > chunkCount) return null
        val extraByteLimit = (chunkCount + 7) / 8
        if (bytes.size > extraByteLimit) return null
        return bits
    }

    fun encodeJson(bits: BitSet): JSONObject = JSONObject().put("bits", encode(bits))

    fun count(bits: BitSet): Int = bits.cardinality()

    fun transferredBytes(bits: BitSet, file: TransferFileSpec): Long {
        var bytes = 0L
        var index = bits.nextSetBit(0)
        while (index >= 0) {
            bytes += TransferProtocol.chunkLength(file.size, index)
            index = bits.nextSetBit(index + 1)
        }
        return bytes
    }
}

object ControlFrames {
    const val MAX_CONTROL_BYTES = 2 * 1024 * 1024

    fun write(out: OutputStream, message: JSONObject) {
        val bytes = message.toString().toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > MAX_CONTROL_BYTES) {
            throw IOException("Control frame too large")
        }
        val stream = DataOutputStream(out)
        stream.writeInt(bytes.size)
        stream.write(bytes)
        stream.flush()
    }

    fun read(input: InputStream): JSONObject {
        val stream = DataInputStream(input)
        val length = stream.readInt()
        if (length <= 0 || length > MAX_CONTROL_BYTES) {
            throw IOException("Invalid control frame length")
        }
        val bytes = ByteArray(length)
        stream.readFully(bytes)
        return JSONObject(String(bytes, Charsets.UTF_8))
    }
}

data class ChunkHeader(val fileIndex: Int, val chunkIndex: Int, val length: Int)
data class AckFrame(val fileIndex: Int, val chunkIndex: Int, val ok: Boolean)

object ChunkFrames {
    const val FRAME_CHUNK = 1
    const val FRAME_ACK = 2
    const val ACK_OK = 0
    const val ACK_ERROR = 1

    fun writeChunk(
        out: OutputStream,
        fileIndex: Int,
        chunkIndex: Int,
        data: ByteArray,
        length: Int
    ) {
        val stream = DataOutputStream(out)
        stream.writeByte(FRAME_CHUNK)
        stream.writeInt(fileIndex)
        stream.writeInt(chunkIndex)
        stream.writeInt(length)
        stream.write(data, 0, length)
        stream.flush()
    }

    fun readChunkHeader(input: InputStream): ChunkHeader? {
        val stream = DataInputStream(input)
        val type = stream.read()
        if (type == -1) return null
        if (type != FRAME_CHUNK) throw IOException("Unexpected frame type")
        val fileIndex = stream.readInt()
        val chunkIndex = stream.readInt()
        val length = stream.readInt()
        if (length <= 0 || length > TRANSFER_CHUNK_SIZE) throw IOException("Invalid chunk length")
        return ChunkHeader(fileIndex, chunkIndex, length)
    }

    fun readChunkData(input: InputStream, target: ByteArray, length: Int) {
        DataInputStream(input).readFully(target, 0, length)
    }

    fun writeAck(out: OutputStream, fileIndex: Int, chunkIndex: Int, ok: Boolean) {
        val stream = DataOutputStream(out)
        stream.writeByte(FRAME_ACK)
        stream.writeInt(fileIndex)
        stream.writeInt(chunkIndex)
        stream.writeByte(if (ok) ACK_OK else ACK_ERROR)
        stream.flush()
    }

    fun readAck(input: InputStream): AckFrame {
        val stream = DataInputStream(input)
        val type = stream.read()
        if (type == -1) throw EOFException("Connection closed")
        if (type != FRAME_ACK) throw IOException("Unexpected frame type")
        val fileIndex = stream.readInt()
        val chunkIndex = stream.readInt()
        val ok = stream.readUnsignedByte() == ACK_OK
        return AckFrame(fileIndex, chunkIndex, ok)
    }
}
