package com.harbor.tv.cast

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.harbor.tv.HarborApplication
import com.harbor.tv.sources.upnp.SsdpDiscoveryClient.Companion.SSDP_ADDR
import com.harbor.tv.sources.upnp.SsdpDiscoveryClient.Companion.SSDP_PORT
import com.harbor.tv.sources.upnp.escapeXml
import com.harbor.tv.webconfig.WebConfigServer
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.UUID

/** The name to look for on the phone. It carries the TV's own name, to tell two TVs apart. */
fun dlnaDeviceName(context: Context): String {
    val tvName = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
    return "Harbor (${tvName?.ifBlank { null } ?: Build.MODEL})"
}

/** Lets phone apps on the home network find Harbor and play videos in it, for as long as [run] runs. */
internal class DlnaReceiver(private val app: HarborApplication, player: CastPlayer) {
    private val renderer = DlnaRenderer(player, app.okHttpClient)

    // The same every time, so a phone recognises this TV. Hashed, because the network sees it
    @SuppressLint("HardwareIds")
    private val udn = UUID.nameUUIDFromBytes(
        "harbor-dlna:${Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)}".toByteArray(),
    ).toString()

    suspend fun run() = withContext(Dispatchers.IO) {
        val files = FILES.associateWith { name ->
            app.assets.open("dlna/$name").bufferedReader().use { it.readText() }
                .replace("{{name}}", escapeXml(dlnaDeviceName(app)))
                .replace("{{udn}}", udn)
        }
        val (server, port) = startDlnaServer(renderer, files) ?: return@withContext
        try {
            coroutineScope {
                launch {
                    while (true) {
                        delay(500L)
                        renderer.notifySubscribers()
                    }
                }
                launch { beFound(port) }
            }
        } finally {
            withContext(NonCancellable) { runCatching { server.stop(100, 300) } }
        }
    }

    /** Keeps Harbor on the phone's list, including when the network comes up later or changes. */
    private suspend fun beFound(port: Int) {
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("harbor_dlna")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            while (true) {
                val address = WebConfigServer.resolveLanIpv4()
                if (address != null) {
                    try {
                        answerSearches(address, "http://$address:$port/device.xml")
                    } catch (e: IOException) {
                        Log.w(TAG, "Lost the network on $address", e)
                    }
                }
                delay(2_000L)
            }
        } finally {
            runCatching { lock?.release() }
        }
    }

    /** Returns when the TV's address is no longer [address]. */
    private suspend fun answerSearches(address: String, location: String) {
        val group = InetSocketAddress(InetAddress.getByName(SSDP_ADDR), SSDP_PORT)
        val network = NetworkInterface.getByInetAddress(InetAddress.getByName(address)) ?: return
        MulticastSocket(null).use { socket ->
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(SSDP_PORT))
            socket.networkInterface = network
            socket.timeToLive = 4
            socket.soTimeout = 500
            socket.joinGroup(group, network)

            fun send(message: String, to: SocketAddress) {
                val bytes = message.toByteArray()
                socket.send(DatagramPacket(bytes, bytes.size, to))
            }

            val buffer = ByteArray(8192)
            var announced = 0
            var announceAt = 0L
            var checkAt = SystemClock.elapsedRealtime() + ADDRESS_CHECK_MS
            try {
                while (currentCoroutineContext().isActive) {
                    val now = SystemClock.elapsedRealtime()
                    if (now >= announceAt) {
                        announcements(location, udn, leaving = false).forEach { send(it, group) }
                        // Packets get lost, so the first announcement goes out three times
                        announceAt = now + if (++announced < 3) 1_000L else ANNOUNCE_EVERY_MS
                    }
                    if (now >= checkAt) {
                        if (WebConfigServer.resolveLanIpv4() != address) return
                        checkAt = now + ADDRESS_CHECK_MS
                    }
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    // One phone that has just left must not end the search for the others
                    runCatching { searchReplies(text, location, udn).forEach { send(it, packet.socketAddress) } }
                }
            } finally {
                runCatching { announcements(location, udn, leaving = true).forEach { send(it, group) } }
            }
        }
    }

    private companion object {
        const val TAG = "HarborCast"
        const val ANNOUNCE_EVERY_MS = 15 * 60_000L
        const val ADDRESS_CHECK_MS = 10_000L
        val FILES = listOf("device.xml", "AVTransport.xml", "RenderingControl.xml", "ConnectionManager.xml")
    }
}

/** Uses the same port every time if it can, because some phone apps hold on to the old address. */
internal fun startDlnaServer(
    renderer: DlnaRenderer,
    files: Map<String, String>,
    ports: IntRange = 49494..49499,
): Pair<EmbeddedServer<*, *>, Int>? {
    var failure: Throwable? = null
    for (candidate in ports) {
        val server = embeddedServer(CIO, configure = {
            reuseAddress = true
            connector {
                host = "0.0.0.0"
                port = candidate
            }
        }) { dlnaModule(renderer, files) }
        try {
            server.start(wait = false)
            return server to candidate
        } catch (t: Throwable) {
            // Ktor reports a taken port as a cancellation, so that counts as a failure here too
            failure = t
            runCatching { server.stop(0, 0) }
        }
    }
    Log.w("HarborCast", "No free port in $ports", failure)
    return null
}
