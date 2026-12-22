package com.hamzah.blaze.transfer

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.security.auth.x500.X500Principal

/**
 * Builds a small self-signed X.509 certificate using only the JDK/JCA DER
 * primitives. No BouncyCastle or other certificate library is bundled.
 */
object SelfSignedCert {
    private const val TAG_BOOLEAN = 0x01
    private const val TAG_INTEGER = 0x02
    private const val TAG_BIT_STRING = 0x03
    private const val TAG_OCTET_STRING = 0x04
    private const val TAG_NULL = 0x05
    private const val TAG_OID = 0x06
    private const val TAG_UTF8_STRING = 0x0C
    private const val TAG_UTC_TIME = 0x17
    private const val TAG_SEQUENCE = 0x30
    private const val TAG_SET = 0x31
    private const val TAG_EXPLICIT_0 = 0xA0
    private const val TAG_EXPLICIT_3 = 0xA3
    private const val OID_ECDSA_SHA256 = "1.2.840.10045.4.3.2"

    fun generate(
        keyPair: KeyPair,
        commonName: String,
        validDays: Long = 1825L
    ): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60L * 60L * 1000L)
        val notAfter = Date(now + validDays * 24L * 60L * 60L * 1000L)
        val der = buildDer(keyPair.getPrivate(), keyPair.public.encoded, commonName, notBefore, notAfter)
        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificate(der.inputStream()) as X509Certificate
    }

    private fun buildDer(
        privateKey: PrivateKey,
        publicKeySpki: ByteArray?,
        commonName: String,
        notBefore: Date,
        notAfter: Date
    ): ByteArray {
        require(publicKeySpki != null && publicKeySpki.isNotEmpty()) { "Missing public key" }
        val signatureAlgorithm = seq(oid(OID_ECDSA_SHA256))
        val name = X500Principal("CN=$commonName").encoded
        val serialBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        var serial = BigInteger(1, serialBytes)
        if (serial == BigInteger.ZERO) serial = BigInteger.ONE

        val timeFormat = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val extensions = seq(
            extension("2.5.29.19", critical = true, value = seq()),
            extension("2.5.29.15", critical = true, value = bitString(byteArrayOf(0x80.toByte()), unusedBits = 7)),
            extension(
                "2.5.29.37",
                critical = false,
                value = seq(
                    oid("1.3.6.1.5.5.7.3.1"), // serverAuth
                    oid("1.3.6.1.5.5.7.3.2")  // clientAuth
                )
            )
        )
        val tbs = seq(
            tlv(TAG_EXPLICIT_0, integer(BigInteger.valueOf(2))),
            integer(serial),
            signatureAlgorithm,
            name,
            seq(
                tlv(TAG_UTC_TIME, timeFormat.format(notBefore).toByteArray(Charsets.US_ASCII)),
                tlv(TAG_UTC_TIME, timeFormat.format(notAfter).toByteArray(Charsets.US_ASCII))
            ),
            name,
            publicKeySpki,
            tlv(TAG_EXPLICIT_3, extensions)
        )
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(tbs)
        val signature = signer.sign()
        val signatureBitString = tlv(TAG_BIT_STRING, byteArrayOf(0), signature)
        return seq(tbs, signatureAlgorithm, signatureBitString)
    }

    private fun extension(oidValue: String, critical: Boolean, value: ByteArray): ByteArray {
        val parts = ArrayList<ByteArray>()
        parts += oid(oidValue)
        if (critical) parts += tlv(TAG_BOOLEAN, byteArrayOf(0xFF.toByte()))
        parts += tlv(TAG_OCTET_STRING, value)
        return seq(*parts.toTypedArray())
    }

    private fun bitString(value: ByteArray, unusedBits: Int): ByteArray =
        tlv(TAG_BIT_STRING, byteArrayOf(unusedBits.toByte()) + value)

    private fun oid(dotted: String): ByteArray {
        val parts = dotted.split('.').map { it.toInt() }
        require(parts.size >= 2) { "Invalid OID" }
        val out = ByteArrayOutputStream()
        out.write(40 * parts[0] + parts[1])
        for (index in 2 until parts.size) {
            var value = parts[index]
            val chunks = ArrayList<Int>()
            chunks += value and 0x7F
            value = value ushr 7
            while (value > 0) {
                chunks += (value and 0x7F) or 0x80
                value = value ushr 7
            }
            for (chunkIndex in chunks.indices.reversed()) out.write(chunks[chunkIndex])
        }
        return tlv(TAG_OID, out.toByteArray())
    }

    private fun integer(value: BigInteger): ByteArray = tlv(TAG_INTEGER, value.toByteArray())

    private fun seq(vararg parts: ByteArray): ByteArray = tlv(TAG_SEQUENCE, *parts)

    private fun tlv(tag: Int, vararg parts: ByteArray): ByteArray {
        var length = 0
        for (part in parts) length += part.size
        val out = ByteArrayOutputStream(length + 8)
        out.write(tag)
        out.write(lengthBytes(length))
        for (part in parts) out.write(part)
        return out.toByteArray()
    }

    private fun lengthBytes(length: Int): ByteArray {
        if (length < 0x80) return byteArrayOf(length.toByte())
        val raw = ArrayList<Byte>()
        var value = length
        while (value > 0) {
            raw += (value and 0xFF).toByte()
            value = value ushr 8
        }
        val out = ByteArray(raw.size + 1)
        out[0] = (0x80 or raw.size).toByte()
        for (index in raw.indices) out[index + 1] = raw[raw.size - 1 - index]
        return out
    }
}
