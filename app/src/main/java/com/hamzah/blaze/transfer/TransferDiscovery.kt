package com.hamzah.blaze.transfer

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

object TransferNetwork {
    fun preferredLocalIpv4(): String? {
        data class Candidate(val address: String, val score: Int)
        val candidates = ArrayList<Candidate>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        for (networkInterface in interfaces) {
            val name = networkInterface.name.orEmpty()
            val up = runCatching { networkInterface.isUp }.getOrDefault(false)
            if (!up || runCatching { networkInterface.isLoopback }.getOrDefault(false)) continue
            if (name.startsWith("rmnet") || name.startsWith("dummy") || name.startsWith("tun")) continue
            val ifaceScore = when {
                name.startsWith("wlan") -> 0
                name.startsWith("ap") || name.contains("softap") || name.startsWith("swlan") -> 1
                name.startsWith("rndis") || name.startsWith("usb") -> 2
                name.startsWith("eth") -> 3
                else -> 4
            }
            val addresses = runCatching { networkInterface.inetAddresses.toList() }.getOrDefault(emptyList())
            for (address in addresses) {
                if (address is Inet4Address && !address.isLoopbackAddress && address.isSiteLocalAddress) {
                    val host = address.hostAddress ?: continue
                    candidates += Candidate(host, ifaceScore)
                }
            }
        }
        return candidates.sortedBy { it.score }.firstOrNull()?.address
    }

    fun broadcastAddresses(): List<InetAddress> {
        val result = LinkedHashMap<String, InetAddress>()
        runCatching { InetAddress.getByName("255.255.255.255") }
            .getOrNull()
            ?.let { result[it.hostAddress ?: "255.255.255.255"] = it }
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        for (networkInterface in interfaces) {
            val up = runCatching { networkInterface.isUp }.getOrDefault(false)
            if (!up || runCatching { networkInterface.isLoopback }.getOrDefault(false)) continue
            val addresses = runCatching { networkInterface.interfaceAddresses }.getOrDefault(emptyList())
            for (interfaceAddress in addresses) {
                val broadcast = interfaceAddress.broadcast as? Inet4Address ?: continue
                val host = broadcast.hostAddress ?: continue
                result[host] = broadcast
            }
        }
        return result.values.toList()
    }
}

class DiscoveryAdvertiser(
    private val context: Context,
    private val identity: DeviceIdentity,
    private val port: Int
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private val nsd: NsdManager? = appContext.getSystemService(NsdManager::class.java)
    private val wifi: WifiManager? = appContext.getSystemService(WifiManager::class.java)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var responderJob: Job? = null
    private var udpSocket: DatagramSocket? = null
    private var nsdRegistered = false

    private val registrationListener = object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
        override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            nsdRegistered = false
        }

        override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
            nsdRegistered = false
        }

        override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acquireMulticastLock()
        registerNsd()
        responderJob?.cancel()
        responderJob = scope.launch { runUdpResponder() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        responderJob?.cancel()
        responderJob = null
        runCatching { udpSocket?.close() }
        udpSocket = null
        mainHandler.post {
            if (nsdRegistered) {
                runCatching { nsd?.unregisterService(registrationListener) }
                nsdRegistered = false
            }
        }
        releaseMulticastLock()
    }

    private fun registerNsd() {
        val manager = nsd ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Blaze-${identity.fingerprint.take(6)}"
            serviceType = TransferProtocol.SERVICE_TYPE
            port = this@DiscoveryAdvertiser.port
            setAttribute("v", "1".toByteArray(Charsets.UTF_8))
            setAttribute("fp", identity.fingerprint.toByteArray(Charsets.UTF_8))
            setAttribute("name", truncate(identity.name, 60).toByteArray(Charsets.UTF_8))
            setAttribute("model", truncate(identity.model, 60).toByteArray(Charsets.UTF_8))
        }
        mainHandler.post {
            if (!running.get()) return@post
            runCatching {
                manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener)
                nsdRegistered = true
            }
        }
    }

    private suspend fun runUdpResponder() {
        try {
            val socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(TransferProtocol.DISCOVERY_UDP_PORT))
                soTimeout = 800
            }
            udpSocket = socket
            val buffer = ByteArray(2048)
            while (currentCoroutineContext().isActive && running.get()) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    if (!running.get()) break
                    continue
                }
                val probe = runCatching { JSONObject(String(packet.data, packet.offset, packet.length, Charsets.UTF_8)) }
                    .getOrNull() ?: continue
                if (probe.optInt("blaze", 0) != 1 || probe.optString("t") != "probe") continue
                val response = JSONObject().apply {
                    put("blaze", 1)
                    put("t", "advert")
                    put("v", TRANSFER_PROTOCOL_VERSION)
                    put("port", port)
                    put("fp", identity.fingerprint)
                    put("name", truncate(identity.name, 60))
                    put("model", truncate(identity.model, 60))
                }.toString().toByteArray(Charsets.UTF_8)
                val reply = DatagramPacket(response, response.size, packet.address, packet.port)
                runCatching { socket.send(reply) }
            }
        } catch (_: Exception) {
            // Discovery is best-effort; QR and NSD still remain available.
        } finally {
            runCatching { udpSocket?.close() }
            udpSocket = null
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val lock = wifi?.createMulticastLock("blaze-transfer") ?: return
            lock.setReferenceCounted(false)
            if (!lock.isHeld) lock.acquire()
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
    }

    private fun truncate(value: String, max: Int): String = value.take(max)
}

class DiscoveryBrowser(
    private val context: Context,
    private val selfFingerprint: String,
    private val onDevices: (List<NearbyDevice>) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private val nsd: NsdManager? = appContext.getSystemService(NsdManager::class.java)
    private val wifi: WifiManager? = appContext.getSystemService(WifiManager::class.java)
    private var multicastLock: WifiManager.MulticastLock? = null
    private var probeJob: Job? = null
    private var udpSocket: DatagramSocket? = null
    private var discovering = false

    private val nsdFound = ConcurrentHashMap<String, NearbyDevice>()
    private val serviceToFingerprint = ConcurrentHashMap<String, String>()
    private val resolving = ConcurrentHashMap.newKeySet<String>()
    private val udpFound = ConcurrentHashMap<String, UdpEntry>()
    private var lastEmitted: List<NearbyDevice> = emptyList()
    private val emitLock = Any()

    private data class UdpEntry(val device: NearbyDevice, val lastSeen: Long)

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) = Unit
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            discovering = false
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            val fp = serviceToFingerprint.remove(serviceInfo.serviceName)
            if (fp != null && serviceToFingerprint.values.none { it == fp }) {
                nsdFound.remove(fp)
                emit()
            }
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            val manager = nsd ?: return
            val key = serviceInfo.serviceName.ifBlank { "${serviceInfo.host}:${serviceInfo.port}" }
            if (!resolving.add(key)) return
            val callback = object : NsdManager.ResolveListener {
                override fun onResolveFailed(resolvedInfo: NsdServiceInfo, errorCode: Int) {
                    resolving.remove(key)
                }

                override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                    resolving.remove(key)
                    if (!running.get()) return
                    val attributes = resolvedInfo.attributes ?: return
                    val fp = attributes["fp"]?.toString(Charsets.UTF_8)?.trim()?.lowercase()
                        ?: return
                    if (!TransferProtocol.isValidFingerprint(fp) || fp == selfFingerprint.lowercase()) return
                    val hostAddress: String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        val addresses: List<java.net.InetAddress> = resolvedInfo.hostAddresses
                        val address: java.net.InetAddress? = addresses.firstOrNull()
                        address?.getHostAddress()
                    } else {
                        @Suppress("DEPRECATION")
                        val address: java.net.InetAddress? = resolvedInfo.host
                        address?.getHostAddress()
                    }
                    if (hostAddress.isNullOrBlank()) return
                    val port = resolvedInfo.port
                    if (port !in 1024..65535) return
                    val name = TransferProtocol.sanitizePeerName(
                        attributes["name"]?.toString(Charsets.UTF_8).orEmpty(),
                        fallback = resolvedInfo.serviceName.ifBlank { "Blaze" }
                    )
                    val model = TransferProtocol.sanitizeModel(
                        attributes["model"]?.toString(Charsets.UTF_8).orEmpty()
                    )
                    serviceToFingerprint[key] = fp
                    nsdFound[fp] = NearbyDevice(
                        fingerprint = fp,
                        name = name,
                        model = model,
                        host = hostAddress,
                        port = port
                    )
                    emit()
                }
            }
            runCatching { manager.resolveService(serviceInfo, callback) }
                .onFailure { resolving.remove(key) }
        }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acquireMulticastLock()
        val manager = nsd
        if (manager != null && !discovering) {
            mainHandler.post {
                if (!running.get()) return@post
                runCatching {
                    manager.discoverServices(
                        TransferProtocol.SERVICE_TYPE,
                        NsdManager.PROTOCOL_DNS_SD,
                        discoveryListener
                    )
                    discovering = true
                }
            }
        }
        probeJob?.cancel()
        probeJob = scope.launch { runUdpDiscovery() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        probeJob?.cancel()
        probeJob = null
        runCatching { udpSocket?.close() }
        udpSocket = null
        mainHandler.post {
            if (discovering) {
                runCatching { nsd?.stopServiceDiscovery(discoveryListener) }
                discovering = false
            }
        }
        resolving.clear()
        nsdFound.clear()
        serviceToFingerprint.clear()
        udpFound.clear()
        releaseMulticastLock()
    }

    private suspend fun runUdpDiscovery() {
        try {
            val socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(0))
                soTimeout = 250
            }
            udpSocket = socket
            val probeBytes = JSONObject().put("blaze", 1).put("t", "probe").toString().toByteArray(Charsets.UTF_8)
            val buffer = ByteArray(2048)
            var nextProbeAt = 0L
            while (currentCoroutineContext().isActive && running.get()) {
                val now = System.currentTimeMillis()
                if (now >= nextProbeAt) {
                    nextProbeAt = now + 2000L
                    for (address in TransferNetwork.broadcastAddresses()) {
                        runCatching {
                            val packet = DatagramPacket(
                                probeBytes,
                                probeBytes.size,
                                address,
                                TransferProtocol.DISCOVERY_UDP_PORT
                            )
                            socket.send(packet)
                        }
                    }
                }
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    pruneAndEmit()
                    continue
                } catch (_: Exception) {
                    if (!running.get()) break
                    continue
                }
                val obj = runCatching {
                    JSONObject(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))
                }.getOrNull() ?: continue
                if (obj.optInt("blaze", 0) != 1 || obj.optString("t") != "advert") continue
                if (obj.optInt("v", 0) != TRANSFER_PROTOCOL_VERSION) continue
                val fp = TransferProtocol.normalizeFingerprint(obj.optString("fp"))
                if (!TransferProtocol.isValidFingerprint(fp) || fp == selfFingerprint.lowercase()) continue
                val port = obj.optInt("port", 0)
                if (port !in 1024..65535) continue
                val host = packet.address?.hostAddress ?: continue
                val device = NearbyDevice(
                    fingerprint = fp,
                    name = TransferProtocol.sanitizePeerName(obj.optString("name")),
                    model = TransferProtocol.sanitizeModel(obj.optString("model")),
                    host = host,
                    port = port
                )
                udpFound[fp] = UdpEntry(device, System.currentTimeMillis())
                emit()
            }
        } catch (_: Exception) {
            // Discovery is best-effort; QR remains available.
        } finally {
            runCatching { udpSocket?.close() }
            udpSocket = null
        }
    }

    private fun pruneAndEmit() {
        val cutoff = System.currentTimeMillis() - 12_000L
        val removed = udpFound.entries.removeIf { it.value.lastSeen < cutoff }
        if (removed) emit()
    }

    private fun emit() {
        val combined = LinkedHashMap<String, NearbyDevice>()
        for ((fp, device) in nsdFound) combined[fp] = device
        for ((fp, entry) in udpFound) combined[fp] = entry.device
        val list = combined.values.sortedWith(
            compareBy<NearbyDevice>({ it.name.lowercase() }, { it.fingerprint })
        )
        synchronized(emitLock) {
            if (list == lastEmitted) return
            lastEmitted = list
            onDevices(list)
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val lock = wifi?.createMulticastLock("blaze-transfer") ?: return
            lock.setReferenceCounted(false)
            if (!lock.isHeld) lock.acquire()
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
    }
}
