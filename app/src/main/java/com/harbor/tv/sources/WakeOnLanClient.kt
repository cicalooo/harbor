package com.harbor.tv.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Wake-on-LAN helper for waking sleeping NAS / media servers before retrying browse or playback.
 */
object WakeOnLanClient {

    private val MAC_HEX_REGEX = Regex("^[0-9A-Fa-f]{12}$")

    fun normalizeMac(raw: String?): String? {
        val hex = raw.orEmpty().trim().replace(":", "").replace("-", "").replace(".", "")
        if (!MAC_HEX_REGEX.matches(hex)) return null
        return hex.uppercase().chunked(2).joinToString(":")
    }

    fun buildMagicPacket(mac: String): ByteArray {
        val normalized = normalizeMac(mac) ?: error("Invalid MAC address: $mac")
        val macBytes = normalized.split(':').map { it.toInt(16).toByte() }.toByteArray()
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) {
            packet[i] = 0xFF.toByte()
        }
        for (rep in 0 until 16) {
            System.arraycopy(macBytes, 0, packet, 6 + rep * 6, 6)
        }
        return packet
    }

    suspend fun sendMagicPacket(mac: String): Boolean = withContext(Dispatchers.IO) {
        val payload = runCatching { buildMagicPacket(mac) }.getOrNull() ?: return@withContext false
        val targets = linkedSetOf<Pair<InetAddress, Int>>()
        runCatching { targets += InetAddress.getByName("255.255.255.255") to 9 }
        runCatching { targets += InetAddress.getByName("255.255.255.255") to 7 }
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.interfaceAddresses) {
                    val bcast = addr.broadcast
                    if (bcast is Inet4Address) {
                        targets += bcast to 9
                    }
                }
            }
        }
        var sentAny = false
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                for ((addr, port) in targets) {
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, addr, port))
                        sentAny = true
                    }
                }
            }
        }
        sentAny
    }

    suspend fun isHostReachable(host: String, port: Int, timeoutMs: Int = 2_000): Boolean = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank() || port <= 0) return@withContext false
        runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(cleanHost, port), timeoutMs)
            }
            true
        }.getOrDefault(false)
    }

    fun isNetworkReachabilityError(t: Throwable?): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is IOException) return true
            val name = cur.javaClass.name
            if (name.contains("TransportException") || name.contains("Timeout", ignoreCase = true)) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }
}
