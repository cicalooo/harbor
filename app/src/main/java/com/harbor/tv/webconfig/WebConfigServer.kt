package com.harbor.tv.webconfig

import android.util.Log
import com.harbor.tv.HarborApplication
import com.harbor.tv.ui.HarborViewModel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.host
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom

data class WebConfigState(
    val isRunning: Boolean = false,
    val url: String = "",
    val pin: String = "",
    val lastEvent: String? = null,
    val error: String? = null,
)

/**
 * Lightweight on-demand Ktor CIO HTTP server started only while the user opens Settings -> Web Config,
 * so a phone or laptop on the LAN can manage sources, playlists and settings.
 */
class WebConfigServer(
    private val app: HarborApplication,
    private val viewModel: HarborViewModel,
) {
    private val _state = MutableStateFlow(WebConfigState())
    val state: StateFlow<WebConfigState> = _state.asStateFlow()

    private val lifecycleScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val secureRandom = SecureRandom()

    @Volatile
    private var desiredRunning: Boolean = false

    @Volatile
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    fun start() {
        desiredRunning = true
        val pin = (100000 + secureRandom.nextInt(900000)).toString()
        val ip = resolveLanIpv4() ?: "127.0.0.1"

        lifecycleScope.launch {
            lifecycleMutex.withLock {
                stopLocked()
                if (!desiredRunning) return@withLock

                val page = app.assets.open("web_config.html").bufferedReader().use { it.readText() }
                val api = WebConfigApi(app, viewModel) { msg -> _state.update { it.copy(lastEvent = msg) } }

                var startedPort: Int? = null
                var startedServer: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
                var lastErr: Throwable? = null

                for (port in 8080..8089) {
                    if (!desiredRunning) break
                    try {
                        val srv = embeddedServer(CIO, port = port, host = "0.0.0.0") {
                            webConfigModule(page, PinGate(pin), api::handle)
                        }
                        srv.start(wait = false)
                        if (!desiredRunning) {
                            runCatching { srv.stop(100, 300) }
                            return@withLock
                        }
                        startedServer = srv
                        startedPort = port
                        break
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        lastErr = t
                    }
                }

                if (!desiredRunning) {
                    startedServer?.let { runCatching { it.stop(100, 300) } }
                    return@withLock
                }

                if (startedPort != null && startedServer != null) {
                    server = startedServer
                    val url = "http://$ip:$startedPort/#$pin"
                    _state.value = WebConfigState(
                        isRunning = true,
                        url = url,
                        pin = pin,
                        lastEvent = "Ready on $ip:$startedPort",
                    )
                } else {
                    _state.value = WebConfigState(
                        isRunning = false,
                        error = lastErr?.message ?: "Could not bind HTTP ports 8080-8089",
                    )
                }
            }
        }
    }

    private fun stopLocked() {
        val active = server
        server = null
        _state.update { it.copy(isRunning = false) }
        if (active != null) {
            runCatching { active.stop(100, 500) }
        }
    }

    fun stop() {
        desiredRunning = false
        _state.update { it.copy(isRunning = false) }
        lifecycleScope.launch {
            lifecycleMutex.withLock {
                if (!desiredRunning) {
                    stopLocked()
                }
            }
        }
    }

    companion object {
        fun resolveLanIpv4(): String? {
            var fallback: String? = null
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (addr.isSiteLocalAddress) return host
                            if (fallback == null) fallback = host
                        }
                    }
                }
            }
            return fallback
        }
    }
}

/** A problem worth showing on the page as it is. */
class WebConfigException(message: String) : Exception(message)

/** Checks the PIN. Five wrong ones block everybody for 30 seconds, so it can't be guessed. */
internal class PinGate(private val pin: String) {
    private var failures = 0
    private var blockedUntilMs = 0L

    /** Returns why the request is refused, or null when the PIN is right. */
    @Synchronized
    fun refusal(given: String, nowMs: Long = System.currentTimeMillis()): Pair<HttpStatusCode, String>? {
        if (nowMs < blockedUntilMs) {
            val seconds = (blockedUntilMs - nowMs + 999L) / 1000L
            return HttpStatusCode.TooManyRequests to "Too many wrong PINs. Try again in $seconds seconds."
        }
        if (!MessageDigest.isEqual(given.toByteArray(), pin.toByteArray())) {
            if (++failures >= 5) {
                failures = 0
                blockedUntilMs = nowMs + 30_000L
            }
            return HttpStatusCode.Forbidden to "That PIN isn't right. Check the one on your TV."
        }
        failures = 0
        return null
    }
}

private fun isSameOrigin(call: ApplicationCall): Boolean {
    val origin = call.request.headers[HttpHeaders.Origin]
        ?: call.request.headers[HttpHeaders.Referrer]
        ?: return true
    val originHost = runCatching { URI(origin).host }.getOrNull() ?: return false
    return originHost.equals(call.request.host(), ignoreCase = true)
}

/** The page, plus one way in for everything it can do, so no request can skip the PIN. */
internal fun Application.webConfigModule(
    page: String,
    gate: PinGate,
    handle: suspend (path: String, body: JsonObject) -> JsonObject,
) {
    suspend fun ApplicationCall.reply(status: HttpStatusCode, json: JsonObject) {
        response.header(HttpHeaders.CacheControl, "no-store")
        respondText(json.toString(), ContentType.Application.Json, status)
    }
    suspend fun ApplicationCall.fail(status: HttpStatusCode, message: String) =
        reply(status, JsonObject(mapOf("error" to JsonPrimitive(message))))

    routing {
        get("/") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.response.header(
                "Content-Security-Policy",
                "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; " +
                    "base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
            )
            call.respondText(page, ContentType.Text.Html)
        }
        post("/api/{path...}") {
            if (!isSameOrigin(call)) {
                return@post call.fail(HttpStatusCode.Forbidden, "Requests from other sites are refused.")
            }
            gate.refusal(call.request.headers["X-Harbor-Pin"].orEmpty())?.let { (status, message) ->
                return@post call.fail(status, message)
            }
            try {
                val body = Json.parseToJsonElement(call.receiveText().ifBlank { "{}" }).jsonObject
                call.reply(HttpStatusCode.OK, handle(call.parameters.getAll("path").orEmpty().joinToString("/"), body))
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: WebConfigException) {
                call.fail(HttpStatusCode.BadRequest, e.message.orEmpty())
            } catch (e: Exception) {
                Log.w("WebConfig", "Request failed", e)
                call.fail(HttpStatusCode.InternalServerError, "The TV couldn't do that. Try again.")
            }
        }
    }
}
