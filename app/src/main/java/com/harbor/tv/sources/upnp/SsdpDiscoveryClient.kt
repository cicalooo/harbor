package com.harbor.tv.sources.upnp

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

class SsdpDiscoveryClient(
    private val context: Context? = null,
    httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build(),
) {
    private val probeClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    companion object {
        private const val TAG = "HarborSSDP"
        internal const val SSDP_ADDR = "239.255.255.250"
        internal const val SSDP_PORT = 1900

        internal fun parseSsdpHeaders(raw: String): Map<String, String> {
            val map = mutableMapOf<String, String>()
            for (line in raw.lines()) {
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    map[key] = value
                }
            }
            return map
        }

        private fun buildSearchPayload(st: String): ByteArray = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: $st\r\n")
            append("\r\n")
        }.toByteArray(Charsets.US_ASCII)
    }

    suspend fun discoverMediaServers(timeoutMs: Long = 2800L): List<UpnpDevice> = withContext(Dispatchers.IO) {
        val wifiManager = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = wifiManager?.createMulticastLock("harbor_ssdp")?.apply {
            setReferenceCounted(false)
            acquire()
        }

        try {
            val interfaces = activeMulticastInterfaces()
            logDebug("Starting SSDP scan on ${interfaces.size} interface(s): ${interfaces.joinToString { it.name }}")

            val searchTargets = listOf(
                "urn:schemas-upnp-org:device:MediaServer:1",
                "upnp:rootdevice",
                "ssdp:all",
            )

            val allLocations = coroutineScope {
                val activeJobs = if (interfaces.isEmpty()) {
                    listOf(async(Dispatchers.IO) { searchOnInterface(null, null, searchTargets, timeoutMs) })
                } else {
                    interfaces.map { iface ->
                        val ipv4 = iface.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull()
                        async(Dispatchers.IO) { searchOnInterface(iface, ipv4, searchTargets, timeoutMs) }
                    }
                }
                val notifyJob = async(Dispatchers.IO) { listenMulticastNotify(interfaces, timeoutMs) }

                (activeJobs + notifyJob).awaitAll().flatten().toSet()
            }

            logDebug("Discovered ${allLocations.size} unique LOCATION(s): $allLocations")

            val devices = coroutineScope {
                allLocations.map { loc ->
                    async(Dispatchers.IO) {
                        fetchAndParseDevice(loc)?.also { dev ->
                            logDebug("Parsed UPnP MediaServer: ${dev.friendlyName} (${dev.udn}) -> ${dev.controlUrl}")
                        }
                    }
                }.awaitAll().filterNotNull().distinctBy { it.udn }
            }

            logDebug("Returning ${devices.size} UPnP MediaServer(s)")
            devices
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
    }

    private suspend fun searchOnInterface(
        iface: NetworkInterface?,
        localAddr: Inet4Address?,
        searchTargets: List<String>,
        timeoutMs: Long,
    ): Set<String> {
        val locations = linkedSetOf<String>()
        val group = InetAddress.getByName(SSDP_ADDR)

        val socket = runCatching {
            MulticastSocket(null).apply {
                reuseAddress = true
                if (localAddr != null) bind(InetSocketAddress(localAddr, 0))
                else bind(InetSocketAddress(0))
                if (iface != null) networkInterface = iface
                timeToLive = 4
                soTimeout = 350
            }
        }.onFailure { err ->
            logDebug("Failed opening SSDP socket on ${iface?.name ?: "default"}: ${err.message}")
        }.getOrNull() ?: return locations

        socket.use { sock ->
            suspend fun sendBatch() {
                for (st in searchTargets) {
                    val payload = buildSearchPayload(st)
                    val packet = DatagramPacket(payload, payload.size, group, SSDP_PORT)
                    runCatching { sock.send(packet) }
                        .onFailure { err ->
                            logDebug("SSDP send($st) failed on ${iface?.name ?: "default"}: ${err.message}")
                        }
                }
            }

            sendBatch()
            delay(200)
            sendBatch()

            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(8192)
            while (System.currentTimeMillis() < deadline) {
                val recv = DatagramPacket(buffer, buffer.size)
                val received = runCatching {
                    sock.receive(recv)
                    true
                }.getOrDefault(false)
                if (!received) continue

                val text = String(recv.data, 0, recv.length, Charsets.UTF_8)
                extractMediaLocation(text)?.let { loc ->
                    locations += loc
                }
            }
        }
        return locations
    }

    private fun listenMulticastNotify(
        interfaces: List<NetworkInterface>,
        timeoutMs: Long,
    ): Set<String> {
        val locations = linkedSetOf<String>()
        val group = InetAddress.getByName(SSDP_ADDR)
        val groupSockAddr = InetSocketAddress(group, SSDP_PORT)

        val sock = runCatching {
            MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(SSDP_PORT))
                soTimeout = 350
                for (iface in interfaces) {
                    runCatching { joinGroup(groupSockAddr, iface) }
                }
                if (interfaces.isEmpty()) {
                    @Suppress("DEPRECATION")
                    runCatching { joinGroup(group) }
                }
            }
        }.getOrNull() ?: return locations

        sock.use { mSock ->
            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(8192)
            while (System.currentTimeMillis() < deadline) {
                val recv = DatagramPacket(buffer, buffer.size)
                val received = runCatching {
                    mSock.receive(recv)
                    true
                }.getOrDefault(false)
                if (!received) continue

                val text = String(recv.data, 0, recv.length, Charsets.UTF_8)
                extractMediaLocation(text)?.let { loc ->
                    locations += loc
                }
            }
        }
        return locations
    }

    private fun extractMediaLocation(rawPacket: String): String? {
        val headers = parseSsdpHeaders(rawPacket)
        val location = headers["location"] ?: return null
        val st = headers["st"].orEmpty()
        val nt = headers["nt"].orEmpty()
        val usn = headers["usn"].orEmpty()
        val combined = "$st $nt $usn"
        return if (combined.contains("MediaServer", ignoreCase = true) ||
            combined.contains("ContentDirectory", ignoreCase = true) ||
            combined.contains("rootdevice", ignoreCase = true) ||
            combined.isBlank()
        ) {
            location
        } else {
            null
        }
    }

    fun fetchAndParseDevice(locationUrl: String): UpnpDevice? {
        if (!locationUrl.startsWith("http://", ignoreCase = true) &&
            !locationUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        val req = Request.Builder().url(locationUrl).get().build()
        return runCatching {
            probeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    logDebug("GET $locationUrl -> HTTP ${resp.code}")
                    return null
                }
                val body = resp.body.string()
                UpnpXmlParser.parseDeviceDescription(body, locationUrl)
            }
        }.onFailure { err ->
            logDebug("GET $locationUrl failed: ${err.message}")
        }.getOrNull()
    }

    private fun activeMulticastInterfaces(): List<NetworkInterface> {
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { iface ->
                iface.isUp && !iface.isLoopback && iface.supportsMulticast() &&
                    iface.inetAddresses.toList().any { it is Inet4Address }
            }
        }.getOrDefault(emptyList())
    }

    private fun logDebug(msg: String) {
        runCatching { android.util.Log.d(TAG, msg) }
    }
}
