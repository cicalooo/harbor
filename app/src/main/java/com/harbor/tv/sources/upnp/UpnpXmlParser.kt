package com.harbor.tv.sources.upnp

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

object UpnpXmlParser {

    private fun newDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder().apply {
        setEntityResolver { _, _ -> InputSource(StringReader("")) }
    }

    fun parseDeviceDescription(xml: String, locationUrl: String): UpnpDevice? {
        val doc = runCatching {
            newDocumentBuilder().parse(InputSource(StringReader(xml.trim())))
        }.onFailure { err ->
            runCatching { android.util.Log.w("HarborSSDP", "XML parse failed for $locationUrl: ${err.message}") }
        }.getOrNull() ?: return null

        val explicitUrlBase = firstTagText(doc.documentElement, "URLBase").orEmpty().trim()
        val urlBase = explicitUrlBase.ifBlank {
            runCatching {
                val uri = URI(locationUrl)
                "${uri.scheme}://${uri.authority}"
            }.getOrDefault(locationUrl)
        }

        val services = doc.getElementsByTagNameNS("*", "service")
        var controlUrl = ""
        var owningDevice: Element = doc.documentElement
        for (i in 0 until services.length) {
            val svc = services.item(i) as? Element ?: continue
            val svcType = firstTagText(svc, "serviceType").orEmpty()
            if (svcType.contains("ContentDirectory", ignoreCase = true)) {
                val rawControl = firstTagText(svc, "controlURL").orEmpty().trim()
                if (rawControl.isNotBlank()) {
                    controlUrl = resolveUrl(locationUrl, explicitUrlBase, rawControl)
                    val parentDevice = svc.parentNode?.parentNode as? Element
                    if (parentDevice != null && (parentDevice.localName ?: parentDevice.nodeName).endsWith("device", ignoreCase = true)) {
                        owningDevice = parentDevice
                    }
                    break
                }
            }
        }
        if (controlUrl.isBlank()) return null

        val friendlyName = (firstTagText(owningDevice, "friendlyName")
            ?: firstTagText(doc.documentElement, "friendlyName")).orEmpty().ifBlank { "UPnP Media Server" }
        val udn = (firstTagText(owningDevice, "UDN")
            ?: firstTagText(doc.documentElement, "UDN")).orEmpty().ifBlank { locationUrl }
        val modelName = (firstTagText(owningDevice, "modelName")
            ?: firstTagText(doc.documentElement, "modelName")).orEmpty()

        return UpnpDevice(
            udn = udn,
            friendlyName = friendlyName,
            modelName = modelName,
            baseUrl = urlBase.trimEnd('/'),
            controlUrl = controlUrl,
            locationUrl = locationUrl,
        )
    }

    /** The action another device asks for and its arguments, or null when [xml] isn't a SOAP request. */
    fun parseSoapAction(xml: String): Pair<String, Map<String, String>>? {
        val doc = runCatching { newDocumentBuilder().parse(InputSource(StringReader(xml.trim()))) }.getOrNull() ?: return null
        val action = doc.getElementsByTagNameNS("*", "Body").item(0)?.childElements()?.firstOrNull() ?: return null
        return action.localName to action.childElements().associate { it.localName to it.textContent.orEmpty().trim() }
    }

    fun parseDidlTitle(didlXml: String): String? =
        runCatching { newDocumentBuilder().parse(InputSource(StringReader(didlXml.trim()))) }.getOrNull()
            ?.let { firstTagText(it.documentElement, "title") }

    private fun Node.childElements(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    fun parseSoapBrowseResponse(soapXml: String, baseUrl: String = ""): BrowseResult {
        val doc = newDocumentBuilder().parse(InputSource(StringReader(soapXml.trim())))
        val resultText = firstTagText(doc.documentElement, "Result").orEmpty()
        val numReturned = firstTagText(doc.documentElement, "NumberReturned")?.toIntOrNull() ?: 0
        val totalMatches = firstTagText(doc.documentElement, "TotalMatches")?.toIntOrNull() ?: 0
        if (resultText.isBlank()) {
            return BrowseResult(emptyList(), emptyList(), totalMatches, numReturned)
        }
        return parseDidlLite(
            didlXml = resultText,
            totalMatches = totalMatches,
            numberReturned = numReturned,
            baseUrl = baseUrl,
        )
    }

    fun parseDidlLite(
        didlXml: String,
        totalMatches: Int = 0,
        numberReturned: Int = 0,
        baseUrl: String = "",
    ): BrowseResult {
        val doc = newDocumentBuilder().parse(InputSource(StringReader(didlXml.trim())))
        val root = doc.documentElement
        val containers = mutableListOf<DidlContainer>()
        val items = mutableListOf<DidlVideoItem>()

        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val el = node as Element
            val local = el.localName ?: el.nodeName.substringAfter(':')
            when (local) {
                "container" -> {
                    val id = el.getAttribute("id")
                    val parentId = el.getAttribute("parentID")
                    val title = firstTagText(el, "title").orEmpty().ifBlank { id }
                    val childCount = el.getAttribute("childCount").toIntOrNull() ?: 0
                    containers += DidlContainer(
                        id = id,
                        parentId = parentId,
                        title = title,
                        childCount = childCount,
                    )
                }

                "item" -> {
                    parseItemElement(el, baseUrl)?.let { items += it }
                }
            }
        }

        return BrowseResult(
            containers = containers,
            items = items,
            totalMatches = totalMatches.coerceAtLeast(containers.size + items.size),
            numberReturned = numberReturned.coerceAtLeast(containers.size + items.size),
        )
    }

    private fun parseItemElement(el: Element, baseUrl: String): DidlVideoItem? {
        val upnpClass = firstTagText(el, "class").orEmpty().lowercase()
        if (upnpClass.startsWith("object.item.audioitem") ||
            upnpClass.startsWith("object.item.imageitem")
        ) {
            return null
        }

        val id = el.getAttribute("id")
        val parentId = el.getAttribute("parentID")
        val title = firstTagText(el, "title").orEmpty().ifBlank { id }
        val date = firstTagText(el, "date").orEmpty()
        val albumArt = resolveMediaUrl(baseUrl, firstTagText(el, "albumArtURI").orEmpty())

        var videoUrl = ""
        var videoMime = "video/x-matroska"
        var sizeBytes = 0L
        var durationMs = 0L
        var resolution = ""
        var imageThumbUrl = albumArt
        val subtitles = mutableListOf<SubtitleResource>()

        val resNodes = el.getElementsByTagNameNS("*", "res")
        for (j in 0 until resNodes.length) {
            val res = resNodes.item(j) as? Element ?: continue
            val rawUrl = res.textContent?.trim().orEmpty()
            if (rawUrl.isBlank()) continue
            val url = resolveMediaUrl(baseUrl, rawUrl)
            val protocolInfo = res.getAttribute("protocolInfo").lowercase()
            val mime = extractMimeFromProtocolInfo(protocolInfo)
            // m3u8 video often carries an audio label
            val isVideo = mime.startsWith("video/") || ("mpegurl" in mime && upnpClass.startsWith("object.item.videoitem"))

            when {
                isSubtitleResource(protocolInfo, url) -> {
                    subtitles += SubtitleResource(
                        url = url,
                        mimeType = subtitleMimeFor(protocolInfo, url),
                        language = res.getAttribute("lang").ifBlank { "" },
                        label = res.getAttribute("name").ifBlank { "External" },
                    )
                }

                mime.startsWith("image/") || protocolInfo.contains("image/") -> {
                    if (imageThumbUrl.isBlank()) imageThumbUrl = url
                }

                mime.startsWith("audio/") && !isVideo -> {
                    // Never import audio tracks as videos
                }

                isVideo || (videoUrl.isBlank() && !protocolInfo.contains("audio/")) -> {
                    if (videoUrl.isBlank() || isVideo) {
                        videoUrl = url
                        if (mime.isNotBlank()) videoMime = mime
                        res.getAttribute("size").toLongOrNull()?.let { sizeBytes = it }
                        parseDurationMs(res.getAttribute("duration"))?.let { durationMs = it }
                        res.getAttribute("resolution").takeIf { it.isNotBlank() }?.let { resolution = it }
                    }
                }
            }
        }

        // Samsung/DLNA sec:CaptionInfoEx, sec:CaptionInfo, pv:subtitleFileUri
        for (tag in listOf("CaptionInfoEx", "CaptionInfo", "subtitleFileUri")) {
            val subNodes = el.getElementsByTagNameNS("*", tag)
            for (j in 0 until subNodes.length) {
                val sEl = subNodes.item(j) as? Element ?: continue
                val rawUrl = sEl.textContent?.trim().orEmpty()
                val url = resolveMediaUrl(baseUrl, rawUrl)
                if (url.isNotBlank() && subtitles.none { it.url == url }) {
                    val typeAttr = sEl.getAttribute("type").ifBlank {
                        sEl.getAttributeNS("http://www.sec.co.kr/", "type")
                    }
                    subtitles += SubtitleResource(
                        url = url,
                        mimeType = subtitleMimeFor(typeAttr, url),
                    )
                }
            }
        }

        if (videoUrl.isBlank()) return null

        return DidlVideoItem(
            id = id,
            parentId = parentId,
            title = title,
            videoUrl = videoUrl,
            mimeType = videoMime,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            resolution = resolution,
            thumbUrl = imageThumbUrl,
            subtitleTracks = subtitles,
            date = date,
        )
    }

    private fun resolveMediaUrl(baseUrl: String, rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        if (baseUrl.isBlank()) return trimmed
        return resolveUrl(baseUrl, baseUrl, trimmed)
    }

    private fun extractMimeFromProtocolInfo(protocolInfo: String): String {
        val parts = protocolInfo.split(':')
        return if (parts.size >= 3) parts[2] else ""
    }

    private fun isSubtitleResource(protocolInfo: String, url: String): Boolean {
        val lowerUrl = url.lowercase().substringBefore('?')
        return protocolInfo.contains("text/") ||
            protocolInfo.contains("subrip") ||
            protocolInfo.contains("smi") ||
            lowerUrl.endsWith(".srt") ||
            lowerUrl.endsWith(".ass") ||
            lowerUrl.endsWith(".ssa") ||
            lowerUrl.endsWith(".vtt")
    }

    private fun subtitleMimeFor(hint: String, url: String): String {
        val lower = "${hint.lowercase()} ${url.lowercase()}"
        return when {
            lower.contains(".ass") || lower.contains(".ssa") || lower.contains("x-ass") -> "text/x-ssa"
            lower.contains(".vtt") || lower.contains("vtt") -> "text/vtt"
            else -> "application/x-subrip"
        }
    }

    fun parseDurationMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split(':')
        return when (parts.size) {
            3 -> {
                val hours = parts[0].toLongOrNull() ?: return null
                val mins = parts[1].toLongOrNull() ?: return null
                val secParts = parts[2].split('.')
                val secs = secParts[0].toLongOrNull() ?: return null
                val millis = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
                ((hours * 3600L) + (mins * 60L) + secs) * 1000L + millis
            }

            2 -> {
                val mins = parts[0].toLongOrNull() ?: return null
                val secs = parts[1].substringBefore('.').toLongOrNull() ?: return null
                ((mins * 60L) + secs) * 1000L
            }

            else -> null
        }
    }

    private fun firstTagText(root: Element, localName: String): String? {
        val list = root.getElementsByTagNameNS("*", localName)
        if (list.length > 0) return list.item(0).textContent?.trim()
        val fallback = root.getElementsByTagName(localName)
        if (fallback.length > 0) return fallback.item(0).textContent?.trim()
        return null
    }

    private fun resolveUrl(locationUrl: String, urlBase: String, relativeOrAbs: String): String {
        if (relativeOrAbs.startsWith("http://") || relativeOrAbs.startsWith("https://")) {
            return relativeOrAbs
        }
        return runCatching {
            val base = URI(urlBase.ifBlank { locationUrl })
            base.resolve(relativeOrAbs).toString()
        }.getOrElse {
            "${urlBase.trimEnd('/')}/${relativeOrAbs.trimStart('/')}"
        }
    }
}
