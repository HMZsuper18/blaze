package com.hamzah.blaze.transfer

import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

object TlsSupport {
    private const val ALIAS = "blaze-device"
    private const val MAX_PEER_PEM_BYTES = 16 * 1024

    fun fingerprint(certificate: Certificate): String =
        TransferProtocol.sha256Hex(certificate.encoded)

    fun peerCertificate(socket: SSLSocket): X509Certificate {
        val certificates = socket.session.peerCertificates
        if (certificates.isEmpty()) throw CertificateException("Peer did not present a certificate")
        return certificates[0] as? X509Certificate
            ?: throw CertificateException("Peer certificate is not X.509")
    }

    fun pinnedTrustManager(expectedFingerprint: String?): X509TrustManager =
        object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verify(chain)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                verify(chain)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            private fun verify(chain: Array<out X509Certificate>?) {
                val leaf = chain?.firstOrNull() ?: throw CertificateException("Empty certificate chain")
                if (expectedFingerprint != null) {
                    val actual = fingerprint(leaf)
                    if (!actual.equals(expectedFingerprint, ignoreCase = true)) {
                        throw CertificateException("Device certificate changed")
                    }
                }
            }
        }

    private fun keyManager(identity: DeviceIdentity): X509ExtendedKeyManager =
        object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? =
                if (keyType.orEmpty().contains("EC", ignoreCase = true)) arrayOf(ALIAS) else null

            override fun chooseClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                socket: java.net.Socket?
            ): String? = if (keyType.orEmpty().any { it.contains("EC", ignoreCase = true) }) ALIAS else null

            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? =
                if (keyType.orEmpty().contains("EC", ignoreCase = true)) arrayOf(ALIAS) else null

            override fun chooseServerAlias(
                keyType: String?,
                issuers: Array<out Principal>?,
                socket: java.net.Socket?
            ): String? = if (keyType.orEmpty().contains("EC", ignoreCase = true)) ALIAS else null

            override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                if (alias == ALIAS) arrayOf(identity.certificate) else null

            override fun getPrivateKey(alias: String?): PrivateKey? =
                if (alias == ALIAS) identity.privateKey else null

            override fun chooseEngineClientAlias(
                keyType: Array<out String>?,
                issuers: Array<out Principal>?,
                engine: javax.net.ssl.SSLEngine?
            ): String? = if (keyType.orEmpty().any { it.contains("EC", ignoreCase = true) }) ALIAS else null

            override fun chooseEngineServerAlias(
                keyType: String?,
                issuers: Array<out Principal>?,
                engine: javax.net.ssl.SSLEngine?
            ): String? = if (keyType.orEmpty().contains("EC", ignoreCase = true)) ALIAS else null
        }

    private fun sslContext(identity: DeviceIdentity, trustManager: X509TrustManager): SSLContext {
        val context = SSLContext.getInstance("TLS")
        @Suppress("UNCHECKED_CAST")
        val keyManagers = arrayOf<KeyManager>(keyManager(identity))
        context.init(keyManagers, arrayOf<TrustManager>(trustManager), SecureRandom())
        return context
    }

    fun serverSocket(identity: DeviceIdentity, port: Int = 0): SSLServerSocket {
        val context = sslContext(identity, pinnedTrustManager(null))
        val socket = context.serverSocketFactory.createServerSocket() as SSLServerSocket
        socket.reuseAddress = true
        socket.needClientAuth = true
        socket.enabledProtocols = enabledProtocols(socket.enabledProtocols)
        socket.bind(InetSocketAddress(port), 50)
        return socket
    }

    fun accept(serverSocket: SSLServerSocket, handshakeTimeoutMs: Int = 15000): SSLSocket {
        val socket = serverSocket.accept() as SSLSocket
        try {
            socket.soTimeout = handshakeTimeoutMs
            socket.startHandshake()
            socket.soTimeout = 0
            return socket
        } catch (error: Exception) {
            runCatching { socket.close() }
            throw error
        }
    }

    fun connect(
        identity: DeviceIdentity,
        host: String,
        port: Int,
        expectedFingerprint: String,
        connectTimeoutMs: Int = 10000,
        handshakeTimeoutMs: Int = 15000
    ): SSLSocket {
        val context = sslContext(identity, pinnedTrustManager(expectedFingerprint))
        val socket = context.socketFactory.createSocket() as SSLSocket
        try {
            socket.useClientMode = true
            val params = socket.sslParameters
            params.endpointIdentificationAlgorithm = null
            params.protocols = enabledProtocols(socket.enabledProtocols)
            socket.sslParameters = params
            socket.soTimeout = handshakeTimeoutMs
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            socket.startHandshake()
            socket.soTimeout = 0
            return socket
        } catch (error: Exception) {
            runCatching { socket.close() }
            throw error
        }
    }

    private fun enabledProtocols(supported: Array<String>): Array<String> {
        val filtered = supported.filter { it == "TLSv1.3" || it == "TLSv1.2" }
        return if (filtered.isEmpty()) arrayOf("TLSv1.2") else filtered.toTypedArray()
    }
}
