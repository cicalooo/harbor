package com.harbor.tv.sources.upnp

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class LiveBeaconIntegrationTest {

    @Test
    fun probesAndBrowsesLocalBeaconServerIfReachable() = runBlocking {
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        val cdClient = ContentDirectoryClient(client)
        val device = cdClient.probeServer("http://192.0.2.10:8322/")
        assumeTrue("Local Beacon server not reachable; skipping live check", device != null)

        assertNotNull(device)
        val root = cdClient.browseAll(device!!, "0")
        assertTrue("Expected root containers on Beacon", root.containers.isNotEmpty())

        val firstContainer = root.containers.first()
        val child = cdClient.browseAll(device, firstContainer.id)
        val firstVideo = child.items.firstOrNull()
        assertNotNull("Expected at least one video item in ${firstContainer.title}", firstVideo)
        assertFalse(firstVideo!!.videoUrl.isBlank())

        // Verify direct HTTP media URL responds cleanly to Range GET (bytes=0-1023)
        val mediaReq = Request.Builder()
            .url(firstVideo.videoUrl)
            .header("Range", "bytes=0-1023")
            .get()
            .build()
        client.newCall(mediaReq).execute().use { resp ->
            assertTrue(
                "Expected 200 or 206 from Beacon media stream, got ${resp.code}",
                resp.code == 200 || resp.code == 206,
            )
        }
    }
}
