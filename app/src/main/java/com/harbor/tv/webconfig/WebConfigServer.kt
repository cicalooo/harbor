package com.harbor.tv.webconfig

import com.harbor.tv.HarborApplication
import com.harbor.tv.data.db.PlaylistEntity
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.host
import io.ktor.server.request.receiveParameters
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class WebConfigState(
    val isRunning: Boolean = false,
    val url: String = "",
    val pin: String = "",
    val lastEvent: String? = null,
    val error: String? = null,
)

/**
 * Lightweight on-demand Ktor CIO HTTP server started only while the user opens Settings -> Web Config,
 * allowing phone/laptop browsers on the LAN to configure TMDB keys, SMB/UPnP sources, and Playlists.
 */
class WebConfigServer(
    private val app: HarborApplication,
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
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

    private val failedAttempts = AtomicInteger(0)
    private val lockoutUntilMs = AtomicLong(0L)

    fun start() {
        desiredRunning = true
        val pin = (100000 + secureRandom.nextInt(900000)).toString()
        val ip = resolveLanIpv4() ?: "127.0.0.1"
        failedAttempts.set(0)
        lockoutUntilMs.set(0L)

        lifecycleScope.launch {
            lifecycleMutex.withLock {
                stopLocked()
                if (!desiredRunning) return@withLock

                var startedPort: Int? = null
                var startedServer: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
                var lastErr: Throwable? = null

                for (port in 8080..8089) {
                    if (!desiredRunning) break
                    try {
                        val srv = buildServer(port = port, pin = pin)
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
                    val url = "http://$ip:$startedPort/?token=$pin"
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

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.toByteArray(Charsets.UTF_8)
        val bBytes = b.toByteArray(Charsets.UTF_8)
        return aBytes.size == bBytes.size && MessageDigest.isEqual(aBytes, bBytes)
    }

    private fun isSameOrigin(call: ApplicationCall): Boolean {
        val originHeader = call.request.headers[HttpHeaders.Origin]
            ?: call.request.headers[HttpHeaders.Referrer]
            ?: return true
        val originHost = runCatching { URI(originHeader).host }.getOrNull()?.lowercase() ?: return false
        val requestHost = call.request.host().lowercase()
        return originHost == requestHost
    }

    private suspend fun verifyPostAuth(
        call: ApplicationCall,
        token: String,
        expectedPin: String,
        hasTmdb: Boolean,
    ): Boolean {
        if (!isSameOrigin(call)) {
            call.respondText(
                renderConfigHtml("", hasTmdb, "Cross-origin request rejected.", true),
                ContentType.Text.Html,
                HttpStatusCode.Forbidden,
            )
            return false
        }
        val now = System.currentTimeMillis()
        val lockedUntil = lockoutUntilMs.get()
        if (now < lockedUntil) {
            val waitSec = ((lockedUntil - now + 999L) / 1000L).coerceAtLeast(1L)
            call.respondText(
                renderConfigHtml("", hasTmdb, "Too many failed PIN attempts. Try again in ${waitSec}s.", true),
                ContentType.Text.Html,
                HttpStatusCode.TooManyRequests,
            )
            return false
        }
        if (!constantTimeEquals(token, expectedPin)) {
            val fails = failedAttempts.incrementAndGet()
            if (fails >= 5) {
                lockoutUntilMs.set(now + 30_000L)
                failedAttempts.set(0)
            }
            call.respondText(
                renderConfigHtml("", hasTmdb, "Invalid PIN token. Check the PIN shown on your TV.", true),
                ContentType.Text.Html,
                HttpStatusCode.Forbidden,
            )
            return false
        }
        failedAttempts.set(0)
        return true
    }

    private fun buildServer(
        port: Int,
        pin: String,
    ): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> {
        return embeddedServer(CIO, port = port, host = "0.0.0.0") {
            routing {
                get("/") {
                    val hasTmdb = app.settingsRepository.settingsFlow.first().tmdbApiKey.isNotBlank()
                    val providedToken = call.request.queryParameters["token"].orEmpty()
                    val effectiveToken = if (constantTimeEquals(providedToken, pin)) pin else ""
                    val html = renderConfigHtml(
                        pin = effectiveToken,
                        tmdbConfigured = hasTmdb,
                        statusMessage = null,
                        isError = false,
                    )
                    call.respondText(html, ContentType.Text.Html)
                }

                post("/tmdb") {
                    val params = call.receiveParameters()
                    val token = params["token"].orEmpty().trim()
                    val hasTmdb = app.settingsRepository.settingsFlow.first().tmdbApiKey.isNotBlank()
                    if (!verifyPostAuth(call, token, pin, hasTmdb)) return@post
                    val apiKey = params["apiKey"].orEmpty().trim()
                    if (apiKey.isBlank()) {
                        call.respondText(
                            renderConfigHtml(pin, hasTmdb, "TMDB key cannot be blank.", true),
                            ContentType.Text.Html,
                        )
                        return@post
                    }
                    app.settingsRepository.setTmdbApiKey(apiKey)
                    val msg = "Saved TMDB API key (••••${apiKey.takeLast(4)})."
                    _state.update { it.copy(lastEvent = msg) }
                    call.respondText(renderConfigHtml(pin, true, msg, false), ContentType.Text.Html)
                }

                post("/smb") {
                    val params = call.receiveParameters()
                    val token = params["token"].orEmpty().trim()
                    val hasTmdb = app.settingsRepository.settingsFlow.first().tmdbApiKey.isNotBlank()
                    if (!verifyPostAuth(call, token, pin, hasTmdb)) return@post
                    val name = params["name"].orEmpty().trim()
                    val host = params["host"].orEmpty().trim()
                    val share = params["share"].orEmpty().trim()
                    val user = params["username"].orEmpty().trim()
                    val pass = params["password"].orEmpty()
                    val mac = params["mac"].orEmpty().trim()
                    if (host.isBlank() || share.isBlank()) {
                        call.respondText(
                            renderConfigHtml(pin, hasTmdb, "SMB host and share name are required.", true),
                            ContentType.Text.Html,
                        )
                        return@post
                    }
                    val result = app.sourceRepository.addOrUpdateSmbSource(
                        id = null,
                        name = name,
                        host = host,
                        shareName = share,
                        username = user,
                        password = pass,
                        macAddress = mac,
                    )
                    result.onSuccess { src ->
                        val msg = "Saved SMB share \"${src.name}\"."
                        _state.update { it.copy(lastEvent = msg) }
                        call.respondText(renderConfigHtml(pin, hasTmdb, msg, false), ContentType.Text.Html)
                    }.onFailure { err ->
                        val msg = "SMB connection failed: ${err.message ?: "unreachable"}"
                        _state.update { it.copy(lastEvent = msg) }
                        call.respondText(renderConfigHtml(pin, hasTmdb, msg, true), ContentType.Text.Html)
                    }
                }

                post("/upnp") {
                    val params = call.receiveParameters()
                    val token = params["token"].orEmpty().trim()
                    val hasTmdb = app.settingsRepository.settingsFlow.first().tmdbApiKey.isNotBlank()
                    if (!verifyPostAuth(call, token, pin, hasTmdb)) return@post
                    val url = params["url"].orEmpty().trim()
                    val mac = params["mac"].orEmpty().trim()
                    if (url.isBlank()) {
                        call.respondText(
                            renderConfigHtml(pin, hasTmdb, "UPnP server URL is required.", true),
                            ContentType.Text.Html,
                        )
                        return@post
                    }
                    app.sourceRepository.addUpnpServerByUrl(url, mac)
                        .onSuccess { src ->
                            val msg = "Added UPnP server \"${src.name}\"."
                            _state.update { it.copy(lastEvent = msg) }
                            call.respondText(renderConfigHtml(pin, hasTmdb, msg, false), ContentType.Text.Html)
                        }
                        .onFailure { err ->
                            val msg = "UPnP probe failed: ${err.message ?: "error"}"
                            _state.update { it.copy(lastEvent = msg) }
                            call.respondText(renderConfigHtml(pin, hasTmdb, msg, true), ContentType.Text.Html)
                        }
                }

                post("/playlist") {
                    val params = call.receiveParameters()
                    val token = params["token"].orEmpty().trim()
                    val hasTmdb = app.settingsRepository.settingsFlow.first().tmdbApiKey.isNotBlank()
                    if (!verifyPostAuth(call, token, pin, hasTmdb)) return@post
                    val playlistName = params["playlistName"].orEmpty().trim()
                    val pinToHome = params["pinToHome"] == "on"
                    if (playlistName.isBlank()) {
                        call.respondText(
                            renderConfigHtml(pin, hasTmdb, "Playlist name cannot be blank.", true),
                            ContentType.Text.Html,
                        )
                        return@post
                    }
                    app.database.playlistDao().upsertPlaylist(
                        PlaylistEntity(
                            id = UUID.randomUUID().toString(),
                            name = playlistName,
                            pinnedToHome = pinToHome,
                            createdAtEpoch = System.currentTimeMillis(),
                        ),
                    )
                    val msg = "Created playlist \"$playlistName\"."
                    _state.update { it.copy(lastEvent = msg) }
                    call.respondText(renderConfigHtml(pin, hasTmdb, msg, false), ContentType.Text.Html)
                }
            }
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

        fun escapeHtml(text: String): String = buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&#39;")
                    else -> append(ch)
                }
            }
        }

        fun renderConfigHtml(
            pin: String,
            tmdbConfigured: Boolean,
            statusMessage: String?,
            isError: Boolean,
        ): String {
            val safePin = escapeHtml(pin)
            val bannerHtml = statusMessage?.let { msg ->
                val cls = if (isError) "banner err" else "banner ok"
                """<div class="$cls">${escapeHtml(msg)}</div>"""
            }.orEmpty()
            val tmdbStatus = if (tmdbConfigured) "Configured (key stored securely on TV)" else "Not configured"

            return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Harbor TV — Web Config</title>
  <style>
    :root { color-scheme: dark; }
    body { margin: 0; font-family: system-ui, -apple-system, sans-serif; background: #0c1018; color: #eef2f6; padding: 20px; }
    .wrap { max-width: 640px; margin: 0 auto; display: flex; flex-direction: column; gap: 16px; }
    h1 { margin: 0; font-size: 22px; color: #24b9fa; }
    .sub { color: #9aa7b8; font-size: 14px; margin: 0; }
    .card { background: #141b27; border: 1px solid #243044; border-radius: 12px; padding: 16px; display: flex; flex-direction: column; gap: 10px; }
    .card h2 { margin: 0; font-size: 16px; color: #eef2f6; }
    label { font-size: 13px; color: #9aa7b8; display: flex; flex-direction: column; gap: 4px; }
    input[type=text], input[type=password] { padding: 10px 12px; border-radius: 8px; border: 1px solid #2d3c54; background: #0c1018; color: #eef2f6; font-size: 15px; }
    .row { display: flex; align-items: center; gap: 8px; font-size: 14px; color: #cbd5e1; }
    button { align-self: flex-start; padding: 10px 16px; border: none; border-radius: 8px; background: #24b9fa; color: #05131f; font-weight: 700; font-size: 14px; cursor: pointer; }
    .banner { padding: 12px 14px; border-radius: 10px; font-size: 14px; }
    .ok { background: #103227; border: 1px solid #34d399; color: #a7f3d0; }
    .err { background: #3b141c; border: 1px solid #f43f5e; color: #fecdd3; }
  </style>
</head>
<body>
  <div class="wrap">
    <div>
      <h1>Harbor TV Web Config</h1>
      <p class="sub">Changes save directly into Harbor on your TV. TMDB status: $tmdbStatus</p>
    </div>
    $bannerHtml
    <form class="card" method="post" action="/tmdb">
      <h2>TMDB API Key / Read Token</h2>
      <label>PIN (from TV screen)<input type="text" name="token" value="$safePin" required /></label>
      <label>v3 API Key or v4 Bearer Token<input type="password" name="apiKey" placeholder="Paste TMDB key or token" required /></label>
      <button type="submit">Save TMDB Key</button>
    </form>

    <form class="card" method="post" action="/smb">
      <h2>Add SMB / NAS Share</h2>
      <label>PIN<input type="text" name="token" value="$safePin" required /></label>
      <label>Display Name<input type="text" name="name" placeholder="NAS Movies" /></label>
      <label>Host / IP<input type="text" name="host" placeholder="172.16.1.2" required /></label>
      <label>Share Name<input type="text" name="share" placeholder="media" required /></label>
      <label>Username (blank = guest)<input type="text" name="username" /></label>
      <label>Password<input type="password" name="password" /></label>
      <label>MAC Address (optional Wake-on-LAN)<input type="text" name="mac" placeholder="AA:BB:CC:DD:EE:FF" /></label>
      <button type="submit">Test &amp; Save SMB Share</button>
    </form>

    <form class="card" method="post" action="/upnp">
      <h2>Add UPnP / DLNA Server</h2>
      <label>PIN<input type="text" name="token" value="$safePin" required /></label>
      <label>Server URL or rootDesc.xml<input type="text" name="url" placeholder="http://172.16.1.2:8322/" required /></label>
      <label>MAC Address (optional Wake-on-LAN)<input type="text" name="mac" placeholder="AA:BB:CC:DD:EE:FF" /></label>
      <button type="submit">Connect &amp; Save UPnP</button>
    </form>

    <form class="card" method="post" action="/playlist">
      <h2>Create Playlist</h2>
      <label>PIN<input type="text" name="token" value="$safePin" required /></label>
      <label>Playlist Name<input type="text" name="playlistName" placeholder="Friday Night 4K" required /></label>
      <label class="row"><input type="checkbox" name="pinToHome" /> Pin to Home</label>
      <button type="submit">Create Playlist</button>
    </form>
  </div>
</body>
</html>
            """.trimIndent()
        }
    }
}
