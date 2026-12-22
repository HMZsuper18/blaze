package com.hamzah.blaze.transfer

import android.content.Context
import android.os.Build
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID

data class DeviceIdentity(
    val deviceId: String,
    val name: String,
    val model: String,
    val privateKey: PrivateKey,
    val certificate: X509Certificate
) {
    val fingerprint: String = TransferProtocol.sha256Hex(certificate.encoded)
}

object DeviceIdentityStore {
    private const val DIR = "transfer_identity"
    private const val KEY_FILE = "key.pk8"
    private const val CERT_FILE = "cert.der"
    private const val META_FILE = "identity.json"
    private val lock = Any()

    @Volatile
    private var cached: DeviceIdentity? = null

    fun get(context: Context): DeviceIdentity = synchronized(lock) {
        val app = context.applicationContext
        val name = currentDeviceName(app)
        val model = Build.MODEL.orEmpty().ifBlank { "Android" }
        cached?.let { existing ->
            if (existing.name == name && existing.model == model) return existing
            val updated = existing.copy(name = name, model = model)
            cached = updated
            return updated
        }
        val dir = File(app.filesDir, DIR)
        val loaded = load(dir, name, model)
        if (loaded != null) {
            cached = loaded
            return loaded
        }
        val created = generate(dir, name, model)
        cached = created
        return created
    }

    private fun currentDeviceName(context: Context): String {
        val configured = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            } else {
                null
            }
        }.getOrNull()?.trim()
        return TransferProtocol.sanitizePeerName(
            configured.takeUnless { it.isNullOrBlank() } ?: Build.MODEL.orEmpty(),
            fallback = "Android device"
        )
    }

    private fun load(dir: File, name: String, model: String): DeviceIdentity? {
        return runCatching {
            val keyFile = File(dir, KEY_FILE)
            val certFile = File(dir, CERT_FILE)
            val metaFile = File(dir, META_FILE)
            if (!keyFile.isFile || !certFile.isFile || !metaFile.isFile) return null
            val meta = JSONObject(metaFile.readText())
            val deviceId = meta.optString("deviceId").takeIf { it.isNotBlank() } ?: return null
            val keyFactory = KeyFactory.getInstance("EC")
            val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(certFile.inputStream()) as X509Certificate
            certificate.checkValidity()
            val probe = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            val signer = Signature.getInstance("SHA256withECDSA").apply {
                initSign(privateKey)
                update(probe)
            }
            val signed = signer.sign()
            val verifier = Signature.getInstance("SHA256withECDSA").apply {
                initVerify(certificate.publicKey)
                update(probe)
            }
            if (!verifier.verify(signed)) return null
            DeviceIdentity(deviceId, name, model, privateKey, certificate)
        }.getOrNull()
    }

    private fun generate(dir: File, name: String, model: String): DeviceIdentity {
        dir.deleteRecursively()
        dir.mkdirs()
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val deviceId = UUID.randomUUID().toString()
        val certificate = SelfSignedCert.generate(pair, "Blaze-${deviceId.take(8)}")
        val keyFile = File(dir, KEY_FILE)
        val certFile = File(dir, CERT_FILE)
        val metaFile = File(dir, META_FILE)
        keyFile.writeBytes(pair.private.encoded)
        certFile.writeBytes(certificate.encoded)
        val meta = JSONObject().apply {
            put("deviceId", deviceId)
            put("createdAt", System.currentTimeMillis())
        }
        metaFile.writeText(meta.toString())
        return DeviceIdentity(deviceId, name, model, pair.private, certificate)
    }
}
