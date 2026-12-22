package com.harbor.tv.webconfig

import androidx.compose.ui.graphics.toArgb
import androidx.room.withTransaction
import com.harbor.tv.HarborApplication
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.PlaylistEntity
import com.harbor.tv.data.db.PlaylistEntryEntity
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.data.db.escapeSqlLikeQuery
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.theme.toPalette
import com.harbor.tv.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

private const val SEARCH_LIMIT = 50

/** What the web page can do. Each change answers with the new state of everything the page shows. */
internal class WebConfigApi(
    private val app: HarborApplication,
    private val viewModel: HarborViewModel,
    /** Shown on the TV as the last thing the page did. */
    private val note: (String) -> Unit,
) {
    private val db get() = app.database

    suspend fun handle(path: String, body: JsonObject): JsonObject {
        when (path) {
            "ping" -> return JsonObject(emptyMap())
            "state" -> Unit
            "library" -> return searchLibrary(body.text("query"))
            "setting" -> changeSetting(body)
            "source/save" -> saveSource(body)
            "source/test" -> return testSource(source(body))
            "source/remove" -> source(body).let { viewModel.deleteSource(it.id).join(); note("Removed ${it.name}") }
            "playlist/create" -> return createPlaylist(body).let { id -> state { put("created", id) } }
            "playlist/rename" -> db.playlistDao().renamePlaylist(playlist(body).id, body.required("name", "Enter a name."))
            "playlist/pin" -> db.playlistDao().setPinned(playlist(body).id, body.int("value") == 1)
            "playlist/remove" -> removePlaylist(playlist(body))
            "playlist/add" -> addToPlaylist(playlist(body), body.text("item"))
            "playlist/take" -> db.playlistDao().removeEntry(playlist(body).id, body.text("item"))
            "playlist/move" -> movePlaylistEntry(playlist(body), body.text("item"), body.int("by"))
            "tmdb/save" -> {
                app.settingsRepository.setTmdbApiKey(body.required("key", "Paste a key first."))
                note("Saved the TMDB key")
            }
            "tmdb/test" -> return message(
                app.tmdbScraper.testApiKey(app.settingsRepository.settingsFlow.first().tmdbApiKey).orExplain("TMDB refused the key"),
            )
            "scan" -> {
                if (db.libraryFolderDao().getAll().isEmpty()) {
                    throw WebConfigException("No folders are marked yet. On the TV, open a source and mark a folder first.")
                }
                viewModel.scanAndScrapeAllLibraryFolders()
                return message("Scan started on the TV")
            }
            else -> throw WebConfigException("This page is out of date. Reload it.")
        }
        return state()
    }

    /** Passwords and the full TMDB key are left out on purpose: the page isn't encrypted. */
    private suspend fun state(extra: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val settings = app.settingsRepository.settingsFlow.first()
        val sources = db.mediaSourceDao().getAll().sortedBy { it.name.lowercase() }
            .map { it to db.mediaItemDao().getFingerprintsBySource(it.id).size }
        val playlists = db.playlistDao().observePlaylistsWithCount().first().map { it.playlist }
            .map { it to db.playlistDao().observeEntries(it.id).first() }
        return buildJsonObject {
            putJsonObject("theme") {
                val palette = settings.themePreset.toPalette()
                mapOf(
                    "bg" to palette.bg, "surface" to palette.surface, "raised" to palette.surfaceElevated,
                    "high" to palette.surfaceHighlight, "line" to palette.border, "accent" to palette.accent,
                    "on-accent" to palette.onAccent, "container" to palette.primaryContainer,
                ).forEach { (name, color) -> put(name, "#%06X".format(color.toArgb() and 0xFFFFFF)) }
            }
            putJsonArray("sources") {
                sources.forEach { (source, videos) ->
                    addJsonObject {
                        put("id", source.id)
                        put("kind", source.type)
                        put("name", source.name)
                        put("host", source.host)
                        put("share", source.shareName)
                        put("user", source.username)
                        put("address", source.baseUrl)
                        put("mac", source.macAddress)
                        put("videos", videos)
                    }
                }
            }
            putJsonArray("playlists") {
                playlists.forEach { (playlist, entries) ->
                    addJsonObject {
                        put("id", playlist.id)
                        put("name", playlist.name)
                        put("pinned", playlist.pinnedToHome)
                        putJsonArray("items") {
                            entries.forEach { addTitle(it.toMediaItemWithDetails()) }
                        }
                    }
                }
            }
            putJsonArray("settings") {
                WEB_SETTINGS.forEach { (group, rows) ->
                    addJsonObject {
                        put("group", group)
                        putJsonArray("rows") {
                            rows.forEach { row ->
                                addJsonObject {
                                    put("title", row.title)
                                    put("help", row.help)
                                    putJsonArray("options") { row.options.forEach { add(it) } }
                                    put("value", row.read(settings))
                                }
                            }
                        }
                    }
                }
            }
            put("tmdbKeyEnd", settings.tmdbApiKey.takeLast(4))
            extra()
        }
    }

    private suspend fun changeSetting(body: JsonObject) {
        val row = WEB_SETTINGS[body.text("group")]?.find { it.title == body.text("title") }
        val value = body.int("value")
        if (row == null || value !in 0..maxOf(row.options.lastIndex, if (row.options.isEmpty()) 1 else 0)) {
            throw WebConfigException("This page is out of date. Reload it.")
        }
        row.write(viewModel, value).join()
        note("Changed ${row.title}")
    }

    private suspend fun source(body: JsonObject): MediaSourceEntity =
        db.mediaSourceDao().getById(body.text("id")) ?: throw WebConfigException("That source is no longer on the TV.")

    private suspend fun saveSource(body: JsonObject) {
        val old = if (body.text("id").isEmpty()) null else source(body)
        val mac = body.text("mac")
        val saved = when (old?.type ?: body.text("kind")) {
            SourceType.SMB -> {
                val user = body.text("user")
                app.sourceRepository.addOrUpdateSmbSource(
                    id = old?.id,
                    name = body.text("name"),
                    host = body.required("host", "Enter the host or IP address."),
                    shareName = body.required("share", "Enter the share name."),
                    username = user,
                    password = body.raw("password").ifEmpty { if (user.isEmpty()) "" else old?.password.orEmpty() },
                    domain = old?.domain.orEmpty(),
                    port = old?.port?.takeIf { it > 0 } ?: 445,
                    macAddress = mac,
                ).orExplain("The TV couldn't open that share")
            }
            // Harbor follows a DLNA server by its ID, so once it's saved only the wake-up address can change
            SourceType.UPNP -> old ?: app.sourceRepository
                .addUpnpServerByUrl(body.required("address", "Enter the server address."), mac)
                .orExplain("The TV couldn't reach that server")
            else -> throw WebConfigException("USB drives are managed on the TV.")
        }
        if (old != null && mac != saved.macAddress) {
            app.sourceRepository.updateSourceMacAddress(saved.id, mac).orExplain("Check the MAC address")
        }
        note("Saved ${saved.name}")
    }

    private suspend fun testSource(source: MediaSourceEntity): JsonObject {
        val reached = when (source.type) {
            SourceType.SMB -> app.smbClientManager.testConnection(source).isSuccess
            SourceType.UPNP -> suspendRunCatching { app.contentDirectoryClient.probeServer(source.baseUrl) }.getOrNull() != null
            else -> throw WebConfigException("USB drives are managed on the TV.")
        }
        if (!reached) throw WebConfigException("The TV can't reach ${source.name}. Check that it's on, and that the details here are right.")
        return message("The TV can reach ${source.name}.")
    }

    private suspend fun playlist(body: JsonObject): PlaylistEntity =
        db.playlistDao().getAllPlaylists().find { it.id == body.text("id") }
            ?: throw WebConfigException("That playlist is no longer on the TV.")

    private suspend fun createPlaylist(body: JsonObject): String {
        val name = body.required("name", "Enter a name.")
        val id = UUID.randomUUID().toString()
        db.playlistDao().upsertPlaylist(PlaylistEntity(id = id, name = name, createdAtEpoch = System.currentTimeMillis()))
        note("Created playlist $name")
        return id
    }

    private suspend fun removePlaylist(playlist: PlaylistEntity) {
        db.withTransaction {
            db.playlistDao().clearEntries(playlist.id)
            db.playlistDao().deletePlaylist(playlist.id)
        }
        note("Removed playlist ${playlist.name}")
    }

    private suspend fun addToPlaylist(playlist: PlaylistEntity, fingerprint: String) = db.withTransaction {
        if (db.mediaItemDao().getByFingerprint(fingerprint) == null) {
            throw WebConfigException("That title is no longer in your library.")
        }
        val dao = db.playlistDao()
        if (dao.getEntriesByFingerprint(fingerprint).none { it.playlistId == playlist.id }) {
            dao.upsertEntry(PlaylistEntryEntity(playlist.id, fingerprint, dao.nextSortOrder(playlist.id)))
        }
    }

    private suspend fun movePlaylistEntry(playlist: PlaylistEntity, fingerprint: String, by: Int) = db.withTransaction {
        val dao = db.playlistDao()
        val visible = dao.observeEntries(playlist.id).first().map { it.item.fingerprint }.toSet()
        dao.upsertEntries(moveEntry(dao.getAllEntries().filter { it.playlistId == playlist.id }, visible, fingerprint, by))
    }

    private suspend fun searchLibrary(query: String): JsonObject = buildJsonObject {
        val found = if (query.isEmpty()) emptyList() else db.mediaItemDao().searchLibrary(escapeSqlLikeQuery(query), SEARCH_LIMIT)
        putJsonArray("items") { found.forEach { addTitle(it) } }
        put("more", found.size == SEARCH_LIMIT)
    }
}

/**
 * Swaps an entry with the next one the page shows in that direction. Entries whose file is missing are hidden on
 * the page, so they're stepped over and stay in the playlist.
 */
internal fun moveEntry(
    entries: List<PlaylistEntryEntity>,
    visible: Set<String>,
    fingerprint: String,
    by: Int,
): List<PlaylistEntryEntity> {
    val from = entries.indexOfFirst { it.fingerprint == fingerprint }
    val step = if (by < 0) -1 else 1
    val to = generateSequence(from + step) { it + step }.takeWhile { it in entries.indices }
        .firstOrNull { entries[it].fingerprint in visible }
    if (from < 0 || to == null) return entries
    val moved = entries.toMutableList().apply { this[from] = entries[to]; this[to] = entries[from] }
    return moved.mapIndexed { i, entry -> entry.copy(sortOrder = i) }
}

internal fun webTitle(item: MediaItemWithDetails): String =
    if (item.item.mediaType == MediaKind.EPISODE) {
        listOfNotNull(item.effectiveShowTitle, item.episodeTag, item.displayTitle.takeIf { it != item.effectiveShowTitle }).joinToString(" ")
    } else {
        item.displayTitle + item.displayYear?.let { " ($it)" }.orEmpty()
    }

private fun kotlinx.serialization.json.JsonArrayBuilder.addTitle(item: MediaItemWithDetails) = addJsonObject {
    put("id", item.item.fingerprint)
    put("title", webTitle(item))
}

private fun message(text: String) = JsonObject(mapOf("message" to JsonPrimitive(text)))

private fun <T> Result<T>.orExplain(problem: String): T =
    getOrElse { throw WebConfigException("$problem: ${it.message ?: "no answer"}") }

private fun JsonObject.raw(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
private fun JsonObject.text(key: String): String = raw(key).trim()
private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
private fun JsonObject.required(key: String, problem: String): String = text(key).ifEmpty { throw WebConfigException(problem) }
