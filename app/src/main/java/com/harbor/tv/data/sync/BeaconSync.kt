package com.harbor.tv.data.sync

import androidx.room.withTransaction
import com.harbor.tv.data.db.HarborDatabase
import com.harbor.tv.data.db.LibraryFolderEntity
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.PlaylistEntity
import com.harbor.tv.data.db.PlaylistEntryEntity
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.data.db.SyncBaseEntity
import com.harbor.tv.data.fingerprint.MediaFingerprint
import com.harbor.tv.data.settings.AppSettings
import com.harbor.tv.data.settings.SettingsRepository
import com.harbor.tv.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import java.text.DateFormat
import java.util.Date

private const val POLL_MS = 60_000L
private const val SETTLE_MS = 3_000L
private const val PUSH_BATCH = 500

// shortcut: a value over Beacon's 256 KiB limit (a playlist of ~3,500 titles) is not shared, split it if that happens
private const val MAX_VALUE_CHARS = 200_000

/** Keeps this TV's settings, watch history, playlists and library folders in step with other TVs through Beacon. */
class BeaconSync(
    private val databaseProvider: () -> HarborDatabase,
    private val settings: SettingsRepository,
    http: OkHttpClient,
) {
    @Serializable
    private data class Cursor(val serverId: String, val state: SyncState, val kinds: Set<String>)

    private val client = BeaconSyncClient(http)
    private val mutex = Mutex()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db get() = databaseProvider()

    private val _status = MutableStateFlow("Not synced yet")
    val status: StateFlow<String> = _status.asStateFlow()

    /** Syncs after local changes and once a minute for changes from other TVs. Runs until cancelled. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run() = coroutineScope {
        val changed = Channel<Unit>(Channel.CONFLATED)
        launch {
            merge(
                settings.settingsFlow.map { },
                HarborDatabase.dbEpoch.flatMapLatest {
                    db.invalidationTracker.createFlow("playback_state", "playlists", "playlist_entries", "library_folders")
                }.map { },
            ).collect { changed.trySend(Unit) }
        }
        while (true) {
            withTimeoutOrNull(POLL_MS) { changed.receive() }
            delay(SETTLE_MS)
            syncIfEnabled()
        }
    }

    /** One last sync when Harbor leaves the screen, after the player has saved its position. */
    fun flush() {
        appScope.launch {
            delay(1_500L)
            syncIfEnabled()
        }
    }

    /** [everything] asks Beacon for all records again instead of only the new ones. */
    suspend fun syncIfEnabled(everything: Boolean = false) {
        val current = settings.settingsFlow.first()
        if (!current.syncEnabled) return
        mutex.withLock {
            _status.value = suspendRunCatching { syncOnce(enabledKinds(current), everything) }.fold(
                onSuccess = { name -> "Synced with $name at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())}" },
                onFailure = { "Could not sync: ${it.message ?: it.javaClass.simpleName}" },
            )
        }
    }

    /**
     * Runs [block] with no sync in flight. Removing a source here also removes its history and playlist entries;
     * the block must clear the sync state with it, or those removals would travel to the other TVs.
     */
    suspend fun <T> whilePaused(block: suspend () -> T): T = mutex.withLock { block() }

    private fun enabledKinds(s: AppSettings): Set<String> = buildSet {
        if (s.syncSettings) add(SyncKind.SETTINGS)
        if (s.syncTmdb) add(SyncKind.TMDB)
        if (s.syncHistory) add(SyncKind.PLAYBACK)
        if (s.syncPlaylists) add(SyncKind.PLAYLIST)
        if (s.syncFolders) add(SyncKind.FOLDER)
    }

    private suspend fun syncOnce(kinds: Set<String>, everything: Boolean): String {
        val upnp = db.mediaSourceDao().getAll().filter { it.type == SourceType.UPNP && it.baseUrl.isNotBlank() }
        // Stay with the Beacon used last time; otherwise every TV picks the same one by id.
        val known = readCursor()?.serverId
        val candidates = upnp.filter { it.id == known }.ifEmpty { upnp.sortedBy { it.id } }
        var failure: Throwable = IllegalStateException("no Beacon server found. Add it in Files & Sources.")
        for (server in candidates) {
            val result = suspendRunCatching { syncWith(server, kinds, everything) }
            if (result.isSuccess) return server.name
            failure = result.exceptionOrNull() ?: failure
        }
        throw failure
    }

    private suspend fun syncWith(server: MediaSourceEntity, kinds: Set<String>, everything: Boolean) {
        repeat(4) {
            val saved = readCursor()?.takeIf { it.serverId == server.id }
            // A kind that was just switched on has older records this TV skipped
            val since = saved?.takeIf { !everything && it.kinds == kinds }?.state?.rev ?: 0L
            var (state, records) = client.pull(server.baseUrl, since)
            // A lower revision means Beacon's database was put back from a backup
            val sameHistory = saved != null && saved.state.epoch == state.epoch && state.rev >= saved.state.rev
            if (!sameHistory && since > 0L) records = client.pull(server.baseUrl, 0L).also { state = it.first }.second

            val push = mergeRemote(server.id, state, kinds, records, keepBase = sameHistory)
            try {
                push.entries.chunked(PUSH_BATCH).forEach { batch ->
                    val sent = batch.associate { it.key to it.value }
                    state = client.push(server.baseUrl, state, sent)
                    saveAgreed(sent, Cursor(server.id, state, kinds))
                }
                return
            } catch (_: SyncConflictException) {
                // Another TV wrote in between: pull its changes and merge again
            }
        }
        throw SyncConflictException()
    }

    /** Applies what other TVs changed and returns what this TV has to send. */
    private suspend fun mergeRemote(
        serverId: String,
        state: SyncState,
        kinds: Set<String>,
        records: Map<SyncKey, JsonElement>,
        keepBase: Boolean,
    ): Map<SyncKey, String?> {
        val remote = HashMap<SyncKey, String?>()
        for ((key, value) in records) {
            if (key.kind !in kinds) continue
            if (value is JsonNull) remote[key] = null else normalizeSyncValue(key.kind, value)?.let { remote[key] = it }
        }
        val localSettings = settingsSnapshot(kinds)
        val plan = db.withTransaction {
            if (!keepBase) db.syncBaseDao().clear()
            val base = db.syncBaseDao().getAll()
                .filter { it.kind in kinds }
                .associate { SyncKey(it.kind, it.key) to it.value }
            val plan = planSync(localSettings + databaseSnapshot(kinds), base, remote)
            applyToDatabase(plan.apply)
            // Values both sides already share count as agreed too
            saveAgreed(remote - plan.push.keys, Cursor(serverId, state, kinds))
            plan
        }
        applyToSettings(plan.apply)
        return plan.push.filterValues { it == null || it.length <= MAX_VALUE_CHARS }
    }

    private suspend fun settingsSnapshot(kinds: Set<String>): Map<SyncKey, String> = buildMap {
        if (SyncKind.SETTINGS in kinds) settings.exportSynced().forEach { (k, v) -> put(SyncKey(SyncKind.SETTINGS, k), v.toString()) }
        if (SyncKind.TMDB in kinds) settings.exportTmdb().forEach { (k, v) -> put(SyncKey(SyncKind.TMDB, k), v.toString()) }
    }

    private suspend fun databaseSnapshot(kinds: Set<String>): Map<SyncKey, String> = buildMap {
        if (SyncKind.PLAYBACK in kinds) {
            db.playbackStateDao().getAll().forEach {
                val value = SyncPlayback(
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    watched = it.watched,
                    lastPlayedEpoch = it.lastPlayedEpoch,
                    audioTrackId = it.selectedAudioTrackId,
                    subtitleTrackId = it.selectedSubtitleTrackId,
                    subtitleOffsetMs = it.subtitleOffsetMs,
                )
                put(SyncKey(SyncKind.PLAYBACK, it.fingerprint), syncJson.encodeToString(value))
            }
        }
        if (SyncKind.PLAYLIST in kinds) {
            val entries = db.playlistDao().getAllEntries().groupBy({ it.playlistId }, { it.fingerprint })
            db.playlistDao().getAllPlaylists().forEach {
                val value = SyncPlaylist(it.name, it.pinnedToHome, it.createdAtEpoch, entries[it.id].orEmpty())
                put(SyncKey(SyncKind.PLAYLIST, it.id), syncJson.encodeToString(value))
            }
        }
        if (SyncKind.FOLDER in kinds) {
            sharedFolders().forEach {
                val value = SyncFolder(it.sourceId, it.folderId, it.sourceName, it.folderPath, it.contentType)
                put(SyncKey(SyncKind.FOLDER, folderKey(it)), syncJson.encodeToString(value))
            }
        }
    }

    // SMB and USB folders need a login or a drive that other TVs may not have
    private suspend fun sharedFolders(): List<LibraryFolderEntity> =
        db.libraryFolderDao().getAll().filter { it.sourceId.startsWith("upnp:") }

    private fun folderKey(f: LibraryFolderEntity) = MediaFingerprint.sha256Hex("${f.sourceId}|${f.folderId}")

    private suspend fun applyToDatabase(changes: Map<SyncKey, String?>) {
        val folders = if (changes.keys.any { it.kind == SyncKind.FOLDER }) sharedFolders().associateBy(::folderKey) else emptyMap()
        for ((key, value) in changes) {
            when (key.kind) {
                SyncKind.PLAYBACK -> if (value != null) {
                    val v = syncJson.decodeFromString<SyncPlayback>(value)
                    db.playbackStateDao().upsert(
                        PlaybackStateEntity(
                            fingerprint = key.key,
                            positionMs = v.positionMs,
                            durationMs = v.durationMs,
                            watched = v.watched,
                            lastPlayedEpoch = v.lastPlayedEpoch,
                            selectedAudioTrackId = v.audioTrackId,
                            selectedSubtitleTrackId = v.subtitleTrackId,
                            subtitleOffsetMs = v.subtitleOffsetMs,
                            audioOffsetMs = db.playbackStateDao().getByFingerprint(key.key)?.audioOffsetMs ?: 0L,
                        ),
                    )
                }
                SyncKind.PLAYLIST -> {
                    db.playlistDao().clearEntries(key.key)
                    if (value == null) {
                        db.playlistDao().deletePlaylist(key.key)
                    } else {
                        val v = syncJson.decodeFromString<SyncPlaylist>(value)
                        db.playlistDao().upsertPlaylist(PlaylistEntity(key.key, v.name, v.pinned, v.createdAtEpoch))
                        db.playlistDao().upsertEntries(v.entries.mapIndexed { i, fp -> PlaylistEntryEntity(key.key, fp, i) })
                    }
                }
                SyncKind.FOLDER -> {
                    val existing = folders[key.key]
                    if (value == null) {
                        existing?.let { db.libraryFolderDao().delete(it.sourceId, it.folderId) }
                    } else {
                        val v = syncJson.decodeFromString<SyncFolder>(value)
                        db.libraryFolderDao().upsert(
                            LibraryFolderEntity(
                                v.sourceId, v.folderId, v.sourceName, v.folderPath, v.contentType,
                                lastScannedEpoch = existing?.lastScannedEpoch ?: 0L,
                            ),
                        )
                    }
                }
            }
        }
    }

    private suspend fun applyToSettings(changes: Map<SyncKey, String?>) {
        val values = changes
            .filterKeys { it.kind == SyncKind.SETTINGS || it.kind == SyncKind.TMDB }
            .map { (k, v) -> k.key to v?.let { syncJson.parseToJsonElement(it).jsonPrimitive } }
            .toMap<String, JsonPrimitive?>()
        if (values.isEmpty()) return
        val before = settings.settingsFlow.first()
        settings.importSynced(values)
        val after = settings.settingsFlow.first()
        // Each screen remembers its own view, so a new default has to reach those too (as when it is changed here)
        suspend fun <T> followDefault(pattern: String, default: (AppSettings) -> T, id: (T) -> String) {
            if (default(before) != default(after)) db.viewPreferenceDao().updateViewModeByPattern(pattern, id(default(after)))
        }
        followDefault("movies", { it.defaultMoviesViewMode }, { it.id })
        followDefault("show:%", { it.defaultTvEpisodesViewMode }, { it.id })
        followDefault("source:%", { it.defaultSourcesViewMode }, { it.id })
        followDefault("playlist:%", { it.defaultPlaylistsViewMode }, { it.id })
    }

    private suspend fun saveAgreed(values: Map<SyncKey, String?>, cursor: Cursor) {
        db.withTransaction {
            val (deleted, stored) = values.entries.partition { it.value == null }
            deleted.forEach { db.syncBaseDao().delete(it.key.kind, it.key.key) }
            db.syncBaseDao().upsertAll(
                stored.map { SyncBaseEntity(it.key.kind, it.key.key, it.value.orEmpty()) } +
                    SyncBaseEntity(CURSOR_KIND, "", syncJson.encodeToString(cursor)),
            )
        }
    }

    private suspend fun readCursor(): Cursor? = db.syncBaseDao().getAll()
        .firstOrNull { it.kind == CURSOR_KIND }
        ?.let { runCatching { syncJson.decodeFromString<Cursor>(it.value) }.getOrNull() }

    private companion object {
        const val CURSOR_KIND = "_cursor"
    }
}
