package com.harbor.tv.sources.upnp

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test

class ContentDirectoryPagingTest {

    private fun soapPage(didlItems: String, returned: Int, total: Int): String {
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">$didlItems</DIDL-Lite>"""
        val escaped = didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<?xml version="1.0" encoding="UTF-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
<u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
<Result>$escaped</Result><NumberReturned>$returned</NumberReturned><TotalMatches>$total</TotalMatches>
</u:BrowseResponse></s:Body></s:Envelope>"""
    }

    private fun photo(id: String) =
        """<item id="$id" parentID="cam"><dc:title>$id</dc:title><upnp:class>object.item.imageItem.photo</upnp:class><res protocolInfo="http-get:*:image/jpeg:*">http://192.0.2.10/$id.jpg</res></item>"""

    private fun video(id: String) =
        """<item id="$id" parentID="cam"><dc:title>$id</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:video/mp4:*" size="1000">http://192.0.2.10/$id.mp4</res></item>"""

    @Test
    fun keepsPagingPastAPageWithOnlyPhotos() = runTest {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            val xml = if ("<StartingIndex>0</StartingIndex>" in body) {
                soapPage(photo("IMG_1") + photo("IMG_2") + photo("IMG_3"), returned = 3, total = 5)
            } else {
                soapPage(video("VID_1") + video("VID_2"), returned = 2, total = 5)
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(xml.toResponseBody("text/xml".toMediaType()))
                .build()
        }.build()
        val device = UpnpDevice(
            udn = "uuid:test",
            friendlyName = "Test",
            modelName = "",
            baseUrl = "http://192.0.2.10",
            controlUrl = "http://192.0.2.10/ctl",
            locationUrl = "http://192.0.2.10/rootDesc.xml",
        )

        val result = ContentDirectoryClient(http).browseAll(device, objectId = "cam", pageSize = 3)

        assertEquals(listOf("VID_1", "VID_2"), result.items.map { it.id })
    }
}
