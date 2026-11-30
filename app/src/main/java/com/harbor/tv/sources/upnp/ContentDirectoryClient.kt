package com.harbor.tv.sources.upnp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ContentDirectoryClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    private val discoveryHelper = SsdpDiscoveryClient(httpClient = httpClient)

    suspend fun probeServer(urlInput: String): UpnpDevice? = withContext(Dispatchers.IO) {
        val clean = urlInput.trim().let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
        }
        val candidates = if (clean.endsWith(".xml", ignoreCase = true)) {
            listOf(clean)
        } else {
            val base = clean.trimEnd('/')
            listOf(
                "$base/rootDesc.xml",
                "$base/DeviceDescription.xml",
                "$base/description.xml",
                "$base/desc.xml",
            )
        }
        for (candidate in candidates) {
            val dev = discoveryHelper.fetchAndParseDevice(candidate)
            if (dev != null) return@withContext dev
        }
        null
    }

    suspend fun browse(
        device: UpnpDevice,
        objectId: String = "0",
        startingIndex: Int = 0,
        requestedCount: Int = 200,
    ): BrowseResult = withContext(Dispatchers.IO) {
        val escapedId = escapeXml(objectId)
        val soapEnvelope = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
      <ObjectID>$escapedId</ObjectID>
      <BrowseFlag>BrowseDirectChildren</BrowseFlag>
      <Filter>*</Filter>
      <StartingIndex>$startingIndex</StartingIndex>
      <RequestedCount>$requestedCount</RequestedCount>
      <SortCriteria></SortCriteria>
    </u:Browse>
  </s:Body>
</s:Envelope>"""

        val request = Request.Builder()
            .url(device.controlUrl)
            .header("SOAPACTION", "\"urn:schemas-upnp-org:service:ContentDirectory:1#Browse\"")
            .post(soapEnvelope.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("UPnP Browse failed: HTTP ${response.code}")
            }
            val body = response.body.string()
            UpnpXmlParser.parseSoapBrowseResponse(body, baseUrl = device.baseUrl)
        }
    }

    suspend fun browseAll(
        device: UpnpDevice,
        objectId: String = "0",
        pageSize: Int = 200,
    ): BrowseResult = withContext(Dispatchers.IO) {
        val allContainers = mutableListOf<DidlContainer>()
        val allItems = mutableListOf<DidlVideoItem>()
        val seenContainerIds = HashSet<String>()
        val seenItemIds = HashSet<String>()
        var index = 0
        var totalMatches = Int.MAX_VALUE
        var pagesFetched = 0

        while (index < totalMatches && pagesFetched < 200) {
            pagesFetched++
            val page = browse(device, objectId, startingIndex = index, requestedCount = pageSize)
            var addedNew = 0
            for (c in page.containers) {
                if (seenContainerIds.add(c.id)) {
                    allContainers += c
                    addedNew++
                }
            }
            for (it in page.items) {
                if (seenItemIds.add(it.id)) {
                    allItems += it
                    addedNew++
                }
            }
            totalMatches = page.totalMatches
            val returned = (page.containers.size + page.items.size).coerceAtLeast(page.numberReturned)
            if (returned <= 0 || addedNew == 0) break
            index += returned
        }

        BrowseResult(
            containers = allContainers,
            items = allItems,
            totalMatches = allContainers.size + allItems.size,
            numberReturned = allContainers.size + allItems.size,
        )
    }

    private fun escapeXml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
