package com.harbor.tv.cast

import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.player.PlayerUiState
import com.harbor.tv.sources.upnp.SubtitleResource
import com.harbor.tv.sources.upnp.UpnpXmlParser
import com.harbor.tv.sources.upnp.escapeXml
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.method
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import javax.xml.parsers.DocumentBuilderFactory

class DlnaRendererTest {
    private class FakePlayer : CastPlayer {
        var now: PlayerUiState? = null
        val calls = CopyOnWriteArrayList<String>()
        var item: MediaItemWithDetails? = null
        override suspend fun state() = now
        override suspend fun start(item: MediaItemWithDetails) {
            calls += "start"
            this.item = item
            now = PlayerUiState(isPlaying = true, isBuffering = false)
        }
        override suspend fun play() { calls += "play" }
        override suspend fun pause() { calls += "pause" }
        override suspend fun stop() { calls += "stop" }
        override suspend fun seek(positionMs: Long) { calls += "seek $positionMs" }
    }

    private val player = FakePlayer()
    private val http = OkHttpClient()
    private val renderer = DlnaRenderer(player, http)
    private val files = listOf("device", "AVTransport", "RenderingControl", "ConnectionManager")
        .associate { "$it.xml" to File("src/main/assets/dlna/$it.xml").readText() }
    private val events = CopyOnWriteArrayList<Pair<String?, String>>()
    private val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") { dlnaModule(renderer, files) }

    /** Stands in for the phone and the websites it casts from. */
    private val phone = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
        routing {
            get("/hidden-stream") { call.respondText("\uFEFF#EXTM3U\n#EXT-X-VERSION:3\n", ContentType.Video.MP4) }
            get("/hidden-dash") { call.respondText("<?xml version=\"1.0\"?>\n<MPD xmlns=\"urn:mpeg:dash\"/>", ContentType.Text.Plain) }
            get("/film") { call.respondText("....ftypisom", ContentType.Video.MP4) }
            get("/slow") {
                delay(20_000L)
                call.respondText("#EXTM3U")
            }
            route("/event") {
                method(HttpMethod("NOTIFY")) {
                    handle {
                        events += call.request.headers["SEQ"] to call.receiveText()
                        call.respond(HttpStatusCode.OK)
                    }
                }
            }
        }
    }
    private var port = 0
    private var phonePort = 0

    @Before
    fun start() {
        server.start(wait = false)
        phone.start(wait = false)
        runBlocking {
            port = server.engine.resolvedConnectors().first().port
            phonePort = phone.engine.resolvedConnectors().first().port
        }
    }

    @After
    fun stop() {
        server.stop(0, 0)
        phone.stop(0, 0)
    }

    private fun soap(action: String, vararg args: Pair<String, String>, service: String = "AVTransport", header: Boolean = true): Pair<Int, String> {
        val arguments = args.joinToString("") { (k, v) -> "<$k>${escapeXml(v)}</$k>" }
        val body = "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
            "<u:$action xmlns:u=\"urn:schemas-upnp-org:service:$service:1\"><InstanceID>0</InstanceID>$arguments</u:$action></s:Body></s:Envelope>"
        val request = Request.Builder().url("http://127.0.0.1:$port/control/$service").post(body.toRequestBody())
        if (header) request.header("SOAPACTION", "\"urn:schemas-upnp-org:service:$service:1#$action\"")
        return http.newCall(request.build()).execute().use { it.code to it.body.string() }
    }

    private fun cast(uri: String, metadata: String = ""): MediaItemWithDetails {
        assertEquals(200, soap("SetAVTransportURI", "CurrentURI" to uri, "CurrentURIMetaData" to metadata).first)
        assertEquals(200, soap("Play", "Speed" to "1").first)
        return checkNotNull(player.item)
    }

    private fun didl(protocol: String, title: String = "Big &amp; Loud", extra: String = "") =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:sec=\"http://www.sec.co.kr/\"><item id=\"1\" parentID=\"0\">" +
            "<dc:title>$title</dc:title><upnp:class>object.item.videoItem.movie</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$protocol:*\" duration=\"1:02:03.000\">http://127.0.0.1/x</res>$extra</item></DIDL-Lite>"

    @Test
    fun aCastPlaysWithItsTitleAndSubtitlesAndPlayThenResumesIt() {
        val item = cast(
            "http://127.0.0.1:$phonePort/film?a=1&b=2",
            didl("video/mp4", extra = "<sec:CaptionInfoEx sec:type=\"srt\">http://127.0.0.1/x.srt</sec:CaptionInfoEx>"),
        )
        assertEquals("http://127.0.0.1:$phonePort/film?a=1&b=2", item.item.uri)
        assertEquals("Big & Loud", item.displayTitle)
        assertEquals(3_723_000L, item.item.durationMs)
        assertEquals("", item.item.container)
        assertTrue(item.item.isCast)
        val subtitles = Json.decodeFromString<List<SubtitleResource>>(item.item.sidecarSubtitlesJson)
        assertEquals(listOf("http://127.0.0.1/x.srt"), subtitles.map { it.url })

        player.now = PlayerUiState(isPlaying = false, isBuffering = false)
        soap("Play", "Speed" to "1")
        assertEquals(listOf("start", "play"), player.calls)

        player.now = null
        soap("Play", "Speed" to "1")
        assertEquals("a closed player starts the last cast again", listOf("start", "play", "start"), player.calls)
    }

    @Test
    fun aLinkPlaysWithoutAUsableDescription() {
        assertEquals("My Film.mkv", cast("http://127.0.0.1:1/dir/My%20Film.mkv").displayTitle)
        assertEquals("b.avi", cast("http://127.0.0.1:1/b.avi?token=x", "<DIDL-Lite><broken").displayTitle)
        assertEquals("Cast video", cast("http://127.0.0.1:1/").displayTitle)
        assertEquals("No link inside", cast("http://127.0.0.1:1/c", "<DIDL-Lite><item><title>No link inside</title></item></DIDL-Lite>").displayTitle)
    }

    @Test
    fun streamsAreRecognisedByLabelThenLinkThenContent() {
        val hls = "application/x-mpegURL"
        assertEquals(hls, cast("http://127.0.0.1:1/a", didl("application/vnd.apple.mpegurl")).item.container)
        assertEquals(hls, cast("http://127.0.0.1:1/a", didl("audio/mpegurl")).item.container)
        assertEquals(hls, cast("http://127.0.0.1:1/live/index.M3U8?token=1", didl("video/mp4")).item.container)
        assertEquals("application/dash+xml", cast("http://127.0.0.1:1/a.mpd").item.container)
        assertEquals("application/vnd.ms-sstr+xml", cast("http://127.0.0.1:1/a.ism/Manifest").item.container)
        assertEquals(hls, cast("http://127.0.0.1:$phonePort/hidden-stream", didl("video/mp4")).item.container)
        assertEquals("application/dash+xml", cast("http://127.0.0.1:$phonePort/hidden-dash").item.container)
        assertEquals("", cast("http://127.0.0.1:$phonePort/film").item.container)
        assertEquals("", cast("rtsp://127.0.0.1/camera").item.container)
        assertEquals("a slow server is played as a file", "", cast("http://127.0.0.1:$phonePort/slow").item.container)
    }

    @Test
    fun onlyNetworkLinksAndRealDlnaRequestsAreAccepted() {
        for (uri in listOf("smb://nas/films/a.mkv", "file:///data/data/x", "content://x", "/etc/hosts")) {
            val (code, body) = soap("SetAVTransportURI", "CurrentURI" to uri, "CurrentURIMetaData" to "")
            assertEquals(uri, 500, code)
            assertTrue(uri, "<errorCode>716</errorCode>" in body)
        }
        assertEquals(400, soap("Stop", header = false).first)
        assertTrue("<errorCode>401</errorCode>" in soap("Explode").second)
        assertTrue("<errorCode>701</errorCode>" in soap("Play", "Speed" to "1").second)
        assertTrue("<errorCode>701</errorCode>" in soap("Pause").second)
        assertEquals(emptyList<String>(), player.calls)
    }

    @Test
    fun thePhoneSeesWhatThePlayerIsDoing() {
        fun state() = soap("GetTransportInfo").second.substringAfter("<CurrentTransportState>").substringBefore('<')
        assertEquals("NO_MEDIA_PRESENT", state())
        val idle = PlayerUiState(isPlaying = false, isBuffering = false)
        for ((expected, now) in listOf(
            "PLAYING" to idle.copy(isPlaying = true),
            "TRANSITIONING" to idle.copy(isBuffering = true),
            "PAUSED_PLAYBACK" to idle,
            "STOPPED" to idle.copy(finished = true),
            "STOPPED" to idle.copy(error = "Playback failed"),
        )) {
            player.now = now
            assertEquals(expected, state())
        }
        player.now = idle.copy(positionMs = 3_723_900L, durationMs = 36_000_000L)
        val position = soap("GetPositionInfo").second
        assertTrue(position, "<RelTime>1:02:03</RelTime>" in position && "<TrackDuration>10:00:00</TrackDuration>" in position)
    }

    @Test
    fun seekingUnderstandsTimesAndRefusesTheRest() {
        player.now = PlayerUiState()
        soap("Seek", "Unit" to "REL_TIME", "Target" to "01:02:03")
        soap("Seek", "Unit" to "ABS_TIME", "Target" to "0:00:01.500")
        assertEquals(listOf("seek 3723000", "seek 1500"), player.calls)
        assertTrue("<errorCode>710</errorCode>" in soap("Seek", "Unit" to "TRACK_NR", "Target" to "2").second)
        assertTrue("<errorCode>711</errorCode>" in soap("Seek", "Unit" to "REL_TIME", "Target" to "soon").second)
    }

    private fun subscribe(callback: String): Pair<Int, String?> {
        val request = Request.Builder().url("http://127.0.0.1:$port/event/AVTransport").method("SUBSCRIBE", null)
            .header("CALLBACK", "<$callback>").header("NT", "upnp:event").header("TIMEOUT", "Second-300").build()
        return http.newCall(request).execute().use { it.code to it.header("SID") }
    }

    @Test
    fun aSubscribedPhoneHearsEachChangeOnce() = runBlocking {
        val (code, sid) = subscribe("http://127.0.0.1:$phonePort/event")
        assertEquals(200, code)
        assertNotNull(sid)
        renderer.notifySubscribers()
        renderer.notifySubscribers()
        assertEquals(1, events.size)
        assertTrue(events[0].second, "NO_MEDIA_PRESENT" in events[0].second)

        player.now = PlayerUiState(isPlaying = true, isBuffering = false)
        renderer.notifySubscribers()
        assertEquals(listOf("0", "1"), events.map { it.first })
        assertTrue("PLAYING" in events[1].second)

        assertTrue(renderer.unsubscribe(checkNotNull(sid)))
        player.now = null
        renderer.notifySubscribers()
        assertEquals(2, events.size)
    }

    @Test
    fun eventsGoOnlyToThePhoneThatAsked() {
        assertEquals(412 to null, subscribe("http://192.0.2.1:$phonePort/event"))
        assertEquals(412 to null, subscribe("not a link"))
    }

    /** Phones trust the description files, so each action in them has to work and answer as described. */
    @Test
    fun everyDescribedActionAnswersAsDescribed() = runBlocking {
        val given = mapOf("CurrentURI" to "http://127.0.0.1:1/a.mpd", "Unit" to "REL_TIME", "Target" to "0:00:01")
        for (service in listOf("AVTransport", "RenderingControl", "ConnectionManager")) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(files.getValue("$service.xml").byteInputStream())
            val actions = doc.getElementsByTagName("action")
            assertTrue(actions.length > 0)
            for (i in 0 until actions.length) {
                val action = actions.item(i) as Element
                val name = action.getElementsByTagName("name").item(0).textContent
                val arguments = action.getElementsByTagName("argument")
                val results = (0 until arguments.length).map { arguments.item(it) as Element }
                    .filter { it.getElementsByTagName("direction").item(0).textContent == "out" }
                    .map { it.getElementsByTagName("name").item(0).textContent }
                player.now = PlayerUiState()
                assertEquals("$service.$name", results, renderer.handle(service, name, given).keys.toList())
            }
        }
    }

    @Test
    fun searchesForAPlayerAreAnsweredAndOthersIgnored() {
        fun search(target: String) =
            searchReplies("M-SEARCH * HTTP/1.1\r\nMAN: \"ssdp:discover\"\r\nST: $target\r\n\r\n", "http://tv/device.xml", "id")
        val reply = search("urn:schemas-upnp-org:device:MediaRenderer:1").single()
        assertTrue(reply, "LOCATION: http://tv/device.xml\r\n" in reply)
        assertTrue(reply, "USN: uuid:id::urn:schemas-upnp-org:device:MediaRenderer:1\r\n" in reply)
        assertEquals(6, search("ssdp:all").size)
        assertEquals(emptyList<String>(), search("urn:schemas-upnp-org:device:MediaServer:1"))
        assertEquals(emptyList<String>(), searchReplies(announcements("http://tv", "id", leaving = false).first(), "http://tv", "id"))
    }

    @Test
    fun aTakenPortMovesOnToTheNext() {
        ServerSocket(0).use { taken ->
            val (moved, used) = checkNotNull(startDlnaServer(renderer, files, taken.localPort..taken.localPort + 5))
            try {
                assertTrue(used > taken.localPort)
                val page = http.newCall(Request.Builder().url("http://127.0.0.1:$used/device.xml").build()).execute().use { it.body.string() }
                assertTrue("MediaRenderer:1" in page)
            } finally {
                moved.stop(0, 0)
            }
        }
    }

    @Test
    fun soapThatIsNotSoapIsRefused() {
        assertNull(UpnpXmlParser.parseSoapAction("hello"))
        assertNull(UpnpXmlParser.parseSoapAction("<a/>"))
        assertNull(UpnpXmlParser.parseSoapAction("<!DOCTYPE a [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><Envelope><Body><a>&x;</a></Body></Envelope>"))
    }
}
