package com.harbor.tv.cast

import android.util.Log
import androidx.media3.common.MimeTypes
import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.fingerprint.MediaFingerprint
import com.harbor.tv.player.PlayerUiState
import com.harbor.tv.sources.upnp.DidlVideoItem
import com.harbor.tv.sources.upnp.SsdpDiscoveryClient
import com.harbor.tv.sources.upnp.UpnpXmlParser
import com.harbor.tv.sources.upnp.escapeXml
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.method
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val CAST_PREFIX = "cast:"

/** Sent by a phone, so it isn't in the library and leaves no watch history. */
val MediaItemEntity.isCast: Boolean get() = fingerprint.startsWith(CAST_PREFIX)

/** What a phone can see and do on this TV. */
internal interface CastPlayer {
    /** Null while no player is open. */
    suspend fun state(): PlayerUiState?
    suspend fun start(item: MediaItemWithDetails)
    suspend fun play()
    suspend fun pause()
    suspend fun stop()
    suspend fun seek(positionMs: Long)
}

/** A refusal in UPnP's own terms, such as 701 for "not possible right now". */
internal class UpnpError(val code: Int, message: String) : Exception(message)

private class Cast(val uri: String, val metadata: String)

private class Subscriber(val service: String, val callback: String, @Volatile var expiresAtMs: Long) {
    var sequence = 0L
    var lastSent: String? = null
    var failures = 0
}

/** The DLNA side of casting: answers a phone's commands and tells it when the player changes. */
internal class DlnaRenderer(private val player: CastPlayer, http: OkHttpClient) {
    private val http = http.newBuilder().callTimeout(3, TimeUnit.SECONDS).build()

    @Volatile
    private var pending: Cast? = null

    @Volatile
    private var current: Cast? = null
    private val subscribers = ConcurrentHashMap<String, Subscriber>()

    /** Runs one action and returns its results, in the order the service description lists them. */
    suspend fun handle(service: String, action: String, args: Map<String, String>): Map<String, String> =
        when ("$service.$action") {
            "AVTransport.SetAVTransportURI" -> {
                val uri = args["CurrentURI"].orEmpty()
                if (uri.isNotEmpty() && uri.substringBefore("://").lowercase() !in setOf("http", "https", "rtsp")) {
                    throw UpnpError(716, "Resource not found")
                }
                pending = if (uri.isEmpty()) null else Cast(uri, args["CurrentURIMetaData"].orEmpty())
                emptyMap()
            }
            "AVTransport.Play" -> {
                val next = pending
                val state = player.state()
                if (next == null && state != null && !state.finished && state.error == null) {
                    player.play()
                } else {
                    val cast = next ?: current ?: throw UpnpError(701, "Transition not available")
                    pending = null
                    current = cast
                    player.start(castItem(cast))
                }
                emptyMap()
            }
            "AVTransport.Pause" -> {
                requirePlayer()
                player.pause()
                emptyMap()
            }
            "AVTransport.Stop" -> {
                player.stop()
                emptyMap()
            }
            "AVTransport.Seek" -> {
                if (args["Unit"] !in setOf("REL_TIME", "ABS_TIME")) throw UpnpError(710, "Seek mode not supported")
                val target = UpnpXmlParser.parseDurationMs(args["Target"]) ?: throw UpnpError(711, "Illegal seek target")
                requirePlayer()
                player.seek(target)
                emptyMap()
            }
            "AVTransport.Next", "AVTransport.Previous" -> emptyMap()
            "AVTransport.GetTransportInfo" -> transportInfo() + ("CurrentSpeed" to "1")
            "AVTransport.GetPositionInfo" -> {
                val state = player.state()
                val position = formatUpnpTime(state?.positionMs ?: 0L)
                mapOf(
                    "Track" to if (current == null) "0" else "1",
                    "TrackDuration" to formatUpnpTime(state?.durationMs ?: 0L),
                    "TrackMetaData" to current?.metadata.orEmpty(),
                    "TrackURI" to current?.uri.orEmpty(),
                    "RelTime" to position,
                    "AbsTime" to position,
                    "RelCount" to "2147483647",
                    "AbsCount" to "2147483647",
                )
            }
            "AVTransport.GetMediaInfo" -> {
                val cast = pending ?: current
                mapOf(
                    "NrTracks" to if (cast == null) "0" else "1",
                    "MediaDuration" to formatUpnpTime(player.state()?.durationMs ?: 0L),
                    "CurrentURI" to cast?.uri.orEmpty(),
                    "CurrentURIMetaData" to cast?.metadata.orEmpty(),
                    "NextURI" to "",
                    "NextURIMetaData" to "",
                    "PlayMedium" to "NETWORK",
                    "RecordMedium" to "NOT_IMPLEMENTED",
                    "WriteStatus" to "NOT_IMPLEMENTED",
                )
            }
            "AVTransport.GetTransportSettings" -> mapOf("PlayMode" to "NORMAL", "RecQualityMode" to "NOT_IMPLEMENTED")
            "AVTransport.GetDeviceCapabilities" ->
                mapOf("PlayMedia" to "NETWORK", "RecMedia" to "NOT_IMPLEMENTED", "RecQualityModes" to "NOT_IMPLEMENTED")
            "RenderingControl.ListPresets" -> mapOf("CurrentPresetNameList" to "FactoryDefaults")
            "RenderingControl.SelectPreset" -> emptyMap()
            "ConnectionManager.GetProtocolInfo" -> mapOf("Source" to "", "Sink" to SINK_PROTOCOLS)
            "ConnectionManager.GetCurrentConnectionIDs" -> mapOf("ConnectionIDs" to "0")
            "ConnectionManager.GetCurrentConnectionInfo" -> mapOf(
                "RcsID" to "0",
                "AVTransportID" to "0",
                "ProtocolInfo" to "",
                "PeerConnectionManager" to "",
                "PeerConnectionID" to "-1",
                "Direction" to "Input",
                "Status" to "OK",
            )
            else -> throw UpnpError(401, "Invalid Action")
        }

    private suspend fun requirePlayer() {
        if (player.state() == null) throw UpnpError(701, "Transition not available")
    }

    private suspend fun transportInfo(): Map<String, String> {
        val state = player.state()
        return mapOf(
            "CurrentTransportState" to when {
                state == null -> if (current == null && pending == null) "NO_MEDIA_PRESENT" else "STOPPED"
                state.finished || state.error != null -> "STOPPED"
                state.isPlaying -> "PLAYING"
                state.isBuffering || state.wakingStatus != null -> "TRANSITIONING"
                else -> "PAUSED_PLAYBACK"
            },
            "CurrentTransportStatus" to if (state?.error != null) "ERROR_OCCURRED" else "OK",
        )
    }

    private suspend fun castItem(cast: Cast): MediaItemWithDetails {
        // Phones may leave the description out or send a broken one; the link alone is enough to play
        val described = runCatching { UpnpXmlParser.parseDidlLite(cast.metadata) }.getOrNull()?.items?.firstOrNull()
        val title = UpnpXmlParser.parseDidlTitle(cast.metadata)?.ifBlank { null } ?: titleFromLink(cast.uri)
        return MediaItemWithDetails(
            item = MediaItemEntity(
                fingerprint = CAST_PREFIX + UUID.nameUUIDFromBytes(cast.uri.toByteArray()),
                sourceId = "",
                objectId = "",
                parentId = "",
                uri = cast.uri,
                title = title,
                normalizedTitle = MediaFingerprint.normalizeTitle(title),
                durationMs = described?.durationMs ?: 0L,
                fileSizeBytes = described?.sizeBytes ?: 0L,
                container = streamType(cast.uri, described),
                thumbUrl = described?.thumbUrl.orEmpty(),
                sidecarSubtitlesJson = Json.encodeToString(described?.subtitleTracks.orEmpty()),
            ),
            metadata = null,
            playbackState = null,
        )
    }

    /** The player needs telling when a link is a stream rather than a file. Empty for a file. */
    private suspend fun streamType(uri: String, described: DidlVideoItem?): String {
        val label = described?.mimeType.orEmpty().lowercase()
        val path = uri.substringBefore('?').substringBefore('#').lowercase()
        return when {
            uri.startsWith("rtsp", ignoreCase = true) -> ""
            "mpegurl" in label || path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
            "dash+xml" in label || path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            "sstr+xml" in label || SMOOTH_STREAMING_PATH.containsMatchIn(path) -> MimeTypes.APPLICATION_SS
            else -> streamTypeFromContent(uri)
        }
    }

    private suspend fun streamTypeFromContent(uri: String): String = withContext(Dispatchers.IO) {
        val start = runCatching {
            http.newCall(Request.Builder().url(uri).build()).execute().use { response ->
                val source = response.body.source()
                source.request(PROBE_BYTES)
                source.buffer.snapshot(minOf(source.buffer.size, PROBE_BYTES).toInt()).utf8()
            }
        }.getOrDefault("").trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        when {
            start.startsWith("#EXTM3U") -> MimeTypes.APPLICATION_M3U8
            start.startsWith("<") && "<MPD" in start -> MimeTypes.APPLICATION_MPD
            start.startsWith("<") && "<SmoothStreamingMedia" in start -> MimeTypes.APPLICATION_SS
            else -> ""
        }
    }

    /** Returns the subscription's ID, or null when [callback] isn't a link on the phone that asked. */
    fun subscribe(service: String, callback: String, phoneAddress: String): String? {
        val uri = runCatching { URI(callback) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) || uri.host != phoneAddress) return null
        val sid = "uuid:${UUID.randomUUID()}"
        subscribers[sid] = Subscriber(service, callback, System.currentTimeMillis() + SUBSCRIPTION_SECONDS * 1000L)
        return sid
    }

    fun renew(sid: String): Boolean {
        val subscriber = subscribers[sid] ?: return false
        subscriber.expiresAtMs = System.currentTimeMillis() + SUBSCRIPTION_SECONDS * 1000L
        return true
    }

    fun unsubscribe(sid: String): Boolean = subscribers.remove(sid) != null

    /** Tells each phone what changed since it was last told, which for a new one is everything. */
    suspend fun notifySubscribers() {
        for ((sid, subscriber) in subscribers) {
            if (System.currentTimeMillis() > subscriber.expiresAtMs) {
                subscribers.remove(sid)
                continue
            }
            val event = event(subscriber.service)
            if (event == subscriber.lastSent) continue
            val request = Request.Builder().url(subscriber.callback)
                .method("NOTIFY", event.toRequestBody(XML_UTF8))
                .header("NT", "upnp:event")
                .header("NTS", "upnp:propchange")
                .header("SID", sid)
                .header("SEQ", subscriber.sequence.toString())
                .build()
            val delivered = withContext(Dispatchers.IO) {
                runCatching { http.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
            }
            if (delivered) {
                subscriber.lastSent = event
                subscriber.sequence++
                subscriber.failures = 0
            } else if (++subscriber.failures >= 3) {
                subscribers.remove(sid)
            }
        }
    }

    private suspend fun event(service: String): String {
        val properties = when (service) {
            "AVTransport" -> {
                val info = transportInfo()
                val values = mapOf(
                    "TransportState" to info.getValue("CurrentTransportState"),
                    "TransportStatus" to info.getValue("CurrentTransportStatus"),
                    "AVTransportURI" to current?.uri.orEmpty(),
                    "CurrentTrackURI" to current?.uri.orEmpty(),
                )
                mapOf("LastChange" to lastChange("AVT", values))
            }
            "RenderingControl" -> mapOf("LastChange" to lastChange("RCS", mapOf("PresetNameList" to "FactoryDefaults")))
            else -> mapOf("SourceProtocolInfo" to "", "SinkProtocolInfo" to SINK_PROTOCOLS, "CurrentConnectionIDs" to "0")
        }
        return properties.entries.joinToString(
            separator = "",
            prefix = "$XML_HEADER<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\">",
            postfix = "</e:propertyset>",
        ) { (name, value) -> "<e:property><$name>${escapeXml(value)}</$name></e:property>" }
    }

    private fun lastChange(schema: String, values: Map<String, String>): String = values.entries.joinToString(
        separator = "",
        prefix = "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/$schema/\"><InstanceID val=\"0\">",
        postfix = "</InstanceID></Event>",
    ) { (name, value) -> "<$name val=\"${escapeXml(value)}\"/>" }
}

internal const val SUBSCRIPTION_SECONDS = 1800
private const val PROBE_BYTES = 512L
private const val XML_HEADER = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
private val XML_UTF8 = "text/xml; charset=\"utf-8\"".toMediaType()
private val SMOOTH_STREAMING_PATH = Regex("""\.isml?(/manifest(\(.*\))?)?$""")

/** Phones offer only what is listed here, so anything the player opens has to be in it. */
private val SINK_PROTOCOLS = listOf(
    "video/mp4", "video/x-m4v", "video/quicktime", "video/3gpp", "video/x-matroska", "video/x-mkv", "video/webm",
    "video/mpeg", "video/mp2t", "video/vnd.dlna.mpeg-tts", "video/mp2p", "video/x-flv", "video/avi", "video/x-msvideo",
    "video/msvideo", "video/divx", "video/x-divx", "application/octet-stream",
    "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl",
    "application/dash+xml", "application/vnd.ms-sstr+xml",
).joinToString(",") { "http-get:*:$it:*" } + ",rtsp-rtp-udp:*:*:*"

internal fun formatUpnpTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000L
    return "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
}

private fun titleFromLink(uri: String): String {
    val name = uri.substringAfter("://").substringBefore('?').substringBefore('#').substringAfter('/', "")
        .trimEnd('/').substringAfterLast('/')
    return runCatching { URLDecoder.decode(name, "UTF-8") }.getOrDefault(name).ifBlank { "Cast video" }
}

/** Answers to a phone's search packet, one per thing it asked for. Empty when it wasn't looking for a player. */
internal fun searchReplies(packet: String, location: String, udn: String): List<String> {
    if (!packet.startsWith("M-SEARCH", ignoreCase = true)) return emptyList()
    val wanted = SsdpDiscoveryClient.parseSsdpHeaders(packet)["st"] ?: return emptyList()
    return ssdpTargets(udn).filter { wanted == "ssdp:all" || it.equals(wanted, ignoreCase = true) }.map { target ->
        "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=$SUBSCRIPTION_SECONDS\r\nEXT:\r\nLOCATION: $location\r\n" +
            "SERVER: Android UPnP/1.0 Harbor/1.0\r\nST: $target\r\nUSN: ${usn(udn, target)}\r\n\r\n"
    }
}

internal fun announcements(location: String, udn: String, leaving: Boolean): List<String> = ssdpTargets(udn).map { target ->
    "NOTIFY * HTTP/1.1\r\nHOST: ${SsdpDiscoveryClient.SSDP_ADDR}:${SsdpDiscoveryClient.SSDP_PORT}\r\n" +
        "CACHE-CONTROL: max-age=$SUBSCRIPTION_SECONDS\r\nLOCATION: $location\r\nSERVER: Android UPnP/1.0 Harbor/1.0\r\n" +
        "NT: $target\r\nNTS: ${if (leaving) "ssdp:byebye" else "ssdp:alive"}\r\nUSN: ${usn(udn, target)}\r\n\r\n"
}

private fun ssdpTargets(udn: String) = listOf(
    "upnp:rootdevice",
    "uuid:$udn",
    "urn:schemas-upnp-org:device:MediaRenderer:1",
    "urn:schemas-upnp-org:service:AVTransport:1",
    "urn:schemas-upnp-org:service:RenderingControl:1",
    "urn:schemas-upnp-org:service:ConnectionManager:1",
)

private fun usn(udn: String, target: String) = if (target == "uuid:$udn") target else "uuid:$udn::$target"

/** [files] are the descriptions a phone reads first, by name. */
internal fun Application.dlnaModule(renderer: DlnaRenderer, files: Map<String, String>) {
    val xml = ContentType.Text.Xml.withCharset(Charsets.UTF_8)

    suspend fun ApplicationCall.soap(status: HttpStatusCode, body: String) {
        response.header("EXT", "")
        respondText(
            "$XML_HEADER<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>$body</s:Body></s:Envelope>",
            xml,
            status,
        )
    }
    suspend fun ApplicationCall.fault(code: Int, message: String) = soap(
        HttpStatusCode.InternalServerError,
        "<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>" +
            "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>$code</errorCode>" +
            "<errorDescription>${escapeXml(message)}</errorDescription></UPnPError></detail></s:Fault>",
    )

    routing {
        get("/{file}") {
            val file = files[call.parameters["file"]] ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respondText(file, xml)
        }
        post("/control/{service}") {
            // A web page can't send this header to another site, so it can't start videos here
            if (call.request.headers["SOAPACTION"] == null) return@post call.respond(HttpStatusCode.BadRequest)
            val service = call.parameters["service"].orEmpty()
            val (action, args) = UpnpXmlParser.parseSoapAction(call.receiveText())
                ?: return@post call.respond(HttpStatusCode.BadRequest)
            try {
                val results = renderer.handle(service, action, args).entries
                    .joinToString("") { (name, value) -> "<$name>${escapeXml(value)}</$name>" }
                call.soap(
                    HttpStatusCode.OK,
                    "<u:${action}Response xmlns:u=\"urn:schemas-upnp-org:service:$service:1\">$results</u:${action}Response>",
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: UpnpError) {
                call.fault(e.code, e.message.orEmpty())
            } catch (e: Exception) {
                Log.w("HarborCast", "$action failed", e)
                call.fault(501, "Action Failed")
            }
        }
        route("/event/{service}") {
            method(HttpMethod("SUBSCRIBE")) {
                handle {
                    val renewed = call.request.headers["SID"]
                    val sid = if (renewed != null) {
                        renewed.takeIf { renderer.renew(it) }
                    } else {
                        renderer.subscribe(
                            service = call.parameters["service"].orEmpty(),
                            callback = call.request.headers["CALLBACK"].orEmpty().substringAfter('<').substringBefore('>'),
                            phoneAddress = call.request.origin.remoteAddress,
                        )
                    }
                    if (sid == null) return@handle call.respond(HttpStatusCode.PreconditionFailed)
                    call.response.header("SID", sid)
                    call.response.header("TIMEOUT", "Second-$SUBSCRIPTION_SECONDS")
                    call.respond(HttpStatusCode.OK)
                }
            }
            method(HttpMethod("UNSUBSCRIBE")) {
                handle {
                    val known = renderer.unsubscribe(call.request.headers["SID"].orEmpty())
                    call.respond(if (known) HttpStatusCode.OK else HttpStatusCode.PreconditionFailed)
                }
            }
        }
    }
}
