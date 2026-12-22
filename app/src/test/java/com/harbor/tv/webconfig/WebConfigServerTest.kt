package com.harbor.tv.webconfig

import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

class WebConfigServerTest {
    private val page = File("src/main/assets/web_config.html").readText()
    private val handled = mutableListOf<String>()
    private val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
        webConfigModule(page, PinGate("123456")) { path, body ->
            handled += path
            if (path == "explain") throw WebConfigException("Enter a name.")
            if (path == "crash") error("secret detail")
            JsonObject(mapOf("echo" to (body["q"] ?: JsonPrimitive(""))))
        }
    }
    private var port = 0

    @Before
    fun start() {
        server.start(wait = false)
        port = runBlocking { server.engine.resolvedConnectors().first().port }
    }

    @After
    fun stop() = server.stop(0, 0)

    private fun send(path: String, pin: String?, body: String = "{}", referer: String? = null, method: String = "POST"): Pair<Int, String> {
        val c = URI("http://127.0.0.1:$port$path").toURL().openConnection() as HttpURLConnection
        c.requestMethod = method
        pin?.let { c.setRequestProperty("X-Harbor-Pin", it) }
        referer?.let { c.setRequestProperty("Referer", it) }
        if (method == "POST") {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        return code to (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
    }

    @Test
    fun nothingIsHandledWithoutTheRightPin() {
        assertEquals(403, send("/api/state", null).first)
        assertEquals(403, send("/api/source/remove", "654321").first)
        assertEquals(403, send("/api/state", "123456", referer = "http://evil.example/").first)
        assertTrue(send("/api/state", "123456", method = "GET").first >= 400)
        assertEquals(emptyList<String>(), handled)

        assertEquals(200 to """{"echo":"café"}""", send("/api/playlist/add", "123456", """{"q":"café"}"""))
        assertEquals(listOf("playlist/add"), handled)
    }

    @Test
    fun problemsAreExplainedWithoutLeakingDetails() {
        assertEquals(400 to """{"error":"Enter a name."}""", send("/api/explain", "123456"))
        val (code, body) = send("/api/crash", "123456")
        assertEquals(500, code)
        assertFalse(body.contains("secret detail"))
        assertEquals(500, send("/api/state", "123456", "not json").first)
    }

    @Test
    fun pageIsServedWithoutThePinAndNeedsNothingFromOutside() {
        val (code, html) = send("/", null, method = "GET")
        assertEquals(200, code)
        assertFalse(html.contains("123456"))
        assertFalse(Regex("""(src|href)=|innerHTML|insertAdjacentHTML""").containsMatchIn(html))
    }

    @Test
    fun fiveWrongPinsBlockEverybodyForThirtySeconds() {
        val gate = PinGate("123456")
        repeat(5) { assertEquals(403, gate.refusal("000000", nowMs = 1_000).let { it!!.first.value }) }
        assertEquals(429, gate.refusal("123456", nowMs = 30_999)!!.first.value)
        assertNull(gate.refusal("123456", nowMs = 31_000))
        // A right PIN clears earlier slips
        repeat(4) { gate.refusal("000000", nowMs = 40_000) }
        assertNull(gate.refusal("123456", nowMs = 40_000))
        assertEquals(403, gate.refusal("000000", nowMs = 40_000)!!.first.value)
        assertNull(gate.refusal("123456", nowMs = 40_000))
    }
}
