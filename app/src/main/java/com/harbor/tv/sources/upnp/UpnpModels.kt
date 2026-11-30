package com.harbor.tv.sources.upnp

import kotlinx.serialization.Serializable

@Serializable
data class SubtitleResource(
    val url: String,
    val mimeType: String = "application/x-subrip",
    val language: String = "",
    val label: String = "",
)

data class UpnpDevice(
    val udn: String,
    val friendlyName: String,
    val modelName: String,
    val baseUrl: String,
    val controlUrl: String,
    val locationUrl: String,
)

data class DidlContainer(
    val id: String,
    val parentId: String,
    val title: String,
    val childCount: Int,
)

data class DidlVideoItem(
    val id: String,
    val parentId: String,
    val title: String,
    val videoUrl: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val resolution: String,
    val thumbUrl: String,
    val subtitleTracks: List<SubtitleResource>,
    val date: String,
)

data class BrowseResult(
    val containers: List<DidlContainer>,
    val items: List<DidlVideoItem>,
    val totalMatches: Int,
    val numberReturned: Int,
)
