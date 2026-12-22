package com.harbor.tv.data.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

object SyncKind {
    const val SETTINGS = "settings"
    const val TMDB = "tmdb"
    const val PLAYBACK = "playback"
    const val PLAYLIST = "playlist"
    const val FOLDER = "folder"
}

data class SyncKey(val kind: String, val key: String)

// The audio offset is not here: it corrects for one TV's speakers.
@Serializable
data class SyncPlayback(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watched: Boolean = false,
    val lastPlayedEpoch: Long = 0L,
    val audioTrackId: String? = null,
    val subtitleTrackId: String? = null,
    val subtitleOffsetMs: Long = 0L,
)

@Serializable
data class SyncPlaylist(
    val name: String,
    val pinned: Boolean = false,
    val createdAtEpoch: Long = 0L,
    val entries: List<String> = emptyList(),
)

@Serializable
data class SyncFolder(
    val sourceId: String,
    val folderId: String,
    val sourceName: String = "",
    val folderPath: String = "",
    val contentType: String,
)

internal val syncJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Rewrites a value from Beacon the way this version of Harbor would write it, or null if it makes no sense here.
 * Comparing rewritten values keeps two TVs on different Harbor versions from answering each other forever.
 */
internal fun normalizeSyncValue(kind: String, value: JsonElement): String? = runCatching {
    when (kind) {
        SyncKind.SETTINGS, SyncKind.TMDB -> (value as JsonPrimitive).toString()
        SyncKind.PLAYBACK -> syncJson.encodeToString(syncJson.decodeFromJsonElement(SyncPlayback.serializer(), value))
        SyncKind.PLAYLIST -> syncJson.encodeToString(syncJson.decodeFromJsonElement(SyncPlaylist.serializer(), value))
        SyncKind.FOLDER -> syncJson.encodeToString(syncJson.decodeFromJsonElement(SyncFolder.serializer(), value))
        else -> null
    }
}.getOrNull()

/** What one sync round does. A null value is a deletion. */
data class SyncPlan(
    val apply: Map<SyncKey, String?>,
    val push: Map<SyncKey, String?>,
)

/**
 * Three-way merge. [base] is what this TV and Beacon last agreed on, so a difference from it shows who changed
 * what, without trusting any TV's clock.
 *
 * - Changed on one side only: that side wins.
 * - Watch history changed on both: the most recently played wins.
 * - Anything else changed on both: this TV wins, unless it never shared the value before. A TV that joins
 *   takes over the existing shared settings instead of overwriting them.
 *
 * A missing watch-history row is never sent as a deletion: rows also go away when a source is removed here.
 */
fun planSync(
    local: Map<SyncKey, String>,
    base: Map<SyncKey, String>,
    remote: Map<SyncKey, String?>,
): SyncPlan {
    val apply = LinkedHashMap<SyncKey, String?>()
    val push = LinkedHashMap<SyncKey, String?>()
    for (key in local.keys + base.keys + remote.keys) {
        val here = local[key]
        val agreed = base[key]
        val there = if (key in remote) remote[key] else agreed
        if (here == there) continue
        val isHistory = key.kind == SyncKind.PLAYBACK
        val changedHere = here != agreed && (here != null || !isHistory)
        val changedThere = there != agreed
        when {
            changedHere && !changedThere -> push[key] = here
            changedThere && !changedHere -> apply[key] = there
            !changedHere -> Unit
            isHistory -> if (lastPlayed(here) > lastPlayed(there)) push[key] = here else apply[key] = there
            agreed == null -> apply[key] = there
            else -> push[key] = here
        }
    }
    return SyncPlan(apply, push)
}

private fun lastPlayed(value: String?): Long =
    value?.let { syncJson.decodeFromString<SyncPlayback>(it).lastPlayedEpoch } ?: Long.MIN_VALUE
