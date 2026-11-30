package com.harbor.tv.sources.upnp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UpnpXmlParserTest {

    @Test
    fun parsesBeaconRootDescription() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
    <friendlyName>Beacon</friendlyName>
    <modelName>Beacon DLNA MediaServer</modelName>
    <UDN>uuid:8c6625b6-31ad-4aec-82ea-95622a194c82</UDN>
    <serviceList>
      <service>
        <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
        <controlURL>/ctl/ContentDirectory</controlURL>
      </service>
    </serviceList>
  </device>
</root>"""

        val dev = UpnpXmlParser.parseDeviceDescription(xml, "http://192.0.2.10:8322/rootDesc.xml")
        assertNotNull(dev)
        assertEquals("Beacon", dev!!.friendlyName)
        assertEquals("uuid:8c6625b6-31ad-4aec-82ea-95622a194c82", dev.udn)
        assertEquals("http://192.0.2.10:8322/ctl/ContentDirectory", dev.controlUrl)
    }

    @Test
    fun parsesSoapBrowseWithBeaconVideoAndSidecarSubtitles() {
        val soap = """<?xml version="1.0" encoding="UTF-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
  <s:Body>
    <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
      <Result>&lt;DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:sec="http://www.sec.co.kr/"&gt;&lt;container id="dir1" parentID="0" childCount="4"&gt;&lt;dc:title&gt;Movies&lt;/dc:title&gt;&lt;/container&gt;&lt;item id="item1" parentID="dir1"&gt;&lt;dc:title&gt;Avengers.Endgame.2026&lt;/dc:title&gt;&lt;upnp:albumArtURI&gt;http://192.0.2.10:8322/thumb/item1&lt;/upnp:albumArtURI&gt;&lt;res protocolInfo="http-get:*:video/x-matroska:*" size="19943485111" duration="3:04:50" resolution="3840x2160"&gt;http://192.0.2.10:8322/media/item1&lt;/res&gt;&lt;res protocolInfo="http-get:*:text/srt:*"&gt;http://192.0.2.10:8322/sub/item1.srt&lt;/res&gt;&lt;sec:CaptionInfoEx sec:type="srt"&gt;http://192.0.2.10:8322/sub/item1_sec.srt&lt;/sec:CaptionInfoEx&gt;&lt;/item&gt;&lt;/DIDL-Lite&gt;</Result>
      <NumberReturned>2</NumberReturned>
      <TotalMatches>2</TotalMatches>
    </u:BrowseResponse>
  </s:Body>
</s:Envelope>"""

        val result = UpnpXmlParser.parseSoapBrowseResponse(soap)
        assertEquals(1, result.containers.size)
        assertEquals("Movies", result.containers[0].title)
        assertEquals(1, result.items.size)

        val item = result.items[0]
        assertEquals("http://192.0.2.10:8322/media/item1", item.videoUrl)
        assertEquals("http://192.0.2.10:8322/thumb/item1", item.thumbUrl)
        assertEquals(19943485111L, item.sizeBytes)
        assertEquals(((3 * 3600 + 4 * 60 + 50) * 1000L), item.durationMs)
        assertEquals("3840x2160", item.resolution)
        assertEquals(2, item.subtitleTracks.size)
        assertEquals("http://192.0.2.10:8322/sub/item1.srt", item.subtitleTracks[0].url)
        assertEquals("http://192.0.2.10:8322/sub/item1_sec.srt", item.subtitleTracks[1].url)
    }
}
