package com.harbor.tv.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import coil3.SingletonImageLoader
import com.harbor.tv.HarborApplication
import com.harbor.tv.data.db.ExcludedLibraryItemEntity
import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.HarborDatabase
import com.harbor.tv.data.db.LibraryContentType
import com.harbor.tv.data.db.LibraryFolderEntity
import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.MetadataEntity
import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.PlaylistEntity
import com.harbor.tv.data.db.PlaylistEntryEntity
import com.harbor.tv.data.db.PlaylistWithCount
import com.harbor.tv.data.db.ShowSummary
import com.harbor.tv.data.db.TitleName
import com.harbor.tv.data.db.SortOrder
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.db.ViewPreferenceEntity
import com.harbor.tv.data.db.escapeSqlLikeQuery
import com.harbor.tv.data.db.sanitizeFts4Query
import com.harbor.tv.data.settings.AppSettings
import com.harbor.tv.data.settings.AudioOption
import com.harbor.tv.data.settings.AudioOutputKind
import com.harbor.tv.data.settings.HarborThemePreset
import com.harbor.tv.data.settings.HomeHeroStyle
import com.harbor.tv.data.settings.HomeRowCardStyle
import com.harbor.tv.data.settings.RatingDisplayMode
import com.harbor.tv.data.settings.SpotlightTransition
import com.harbor.tv.metadata.FilenameParser
import com.harbor.tv.metadata.TmdbAuthToken
import com.harbor.tv.metadata.TmdbScraper
import com.harbor.tv.metadata.TmdbSearchCandidate
import com.harbor.tv.player.AspectZoomMode
import com.harbor.tv.player.AudioOutput
import com.harbor.tv.sources.BrowseNode
import com.harbor.tv.sources.WakeOnLanClient
import com.harbor.tv.sources.usb.UsbVolumeInfo
import com.harbor.tv.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class PlaybackRequest(
    val queue: List<MediaItemWithDetails>,
    val startIndex: Int,
    val resume: Boolean = true,
    /** A film leads on to the next title only in a playlist. */
    val isPlaylist: Boolean = false,
    val nonce: Long = System.nanoTime(),
)

/** Queues the whole show in order, so a finished season carries on into the next. Specials stay separate. */
internal fun episodeRequest(episodes: List<MediaItemWithDetails>, item: MediaItemWithDetails, resume: Boolean): PlaybackRequest? {
    fun isSpecial(e: MediaItemWithDetails) = (e.item.seasonNumber ?: 0) == 0
    val queue = episodes.filter { isSpecial(it) == isSpecial(item) }
    val idx = queue.indexOfFirst { it.item.fingerprint == item.item.fingerprint }
    return if (idx >= 0) PlaybackRequest(queue, idx, resume) else null
}

/** Films or episodes in one search row. Together they stay under SQLite's limit of 999 values in a query. */
private const val SEARCH_ROW_LIMIT = 150

/** [query] is what these results answer, so the page can tell "nothing found" from "still looking". */
data class SearchResults(
    val query: String = "",
    val films: List<MediaItemWithDetails> = emptyList(),
    val shows: List<ShowSummary> = emptyList(),
    val episodes: List<MediaItemWithDetails> = emptyList(),
) {
    val isEmpty get() = films.isEmpty() && shows.isEmpty() && episodes.isEmpty()
}

data class PendingShow(val showKey: String, val fromSearch: Boolean)

sealed interface TmdbRatingTarget {
    data class Movie(val item: MediaItemWithDetails) : TmdbRatingTarget
    data class Show(
        val showKey: String,
        val showTitle: String,
        val tmdbShowId: Int,
        val releaseYear: Int?,
        val currentUserRating: Float?,
        val tmdbRating: Float,
    ) : TmdbRatingTarget
    data class Episode(val item: MediaItemWithDetails) : TmdbRatingTarget
}

/** A file TMDB could not match is asked about again after this long (titles get added to TMDB over time). */
private const val RETRY_UNMATCHED_AFTER_MS = 7L * 24 * 60 * 60 * 1000

private const val AUTO_SCAN_INTERVAL_MS = 30L * 60 * 1000

/** Home "Recently Added" card: a movie, or a whole series (never a single episode, whose still could spoil it). */
sealed interface HomeRecentEntry {
    val addedEpoch: Long

    data class Movie(val item: MediaItemWithDetails) : HomeRecentEntry {
        override val addedEpoch: Long get() = item.item.dateAddedEpoch
    }

    data class Series(val show: ShowSummary) : HomeRecentEntry {
        override val addedEpoch: Long get() = show.latestAddedEpoch
    }
}

internal fun mergeHomeRecent(movies: List<MediaItemWithDetails>, shows: List<ShowSummary>, limit: Int = 24): List<HomeRecentEntry> =
    (movies.map(HomeRecentEntry::Movie) + shows.map(HomeRecentEntry::Series))
        .sortedByDescending { it.addedEpoch }
        .take(limit)

data class SourcesUiState(
    val activeSource: MediaSourceEntity? = null,
    val folderStack: List<Pair<String, String>> = emptyList(), // (id/path, display label)
    val nodes: List<BrowseNode> = emptyList(),
    val usbVolumes: List<UsbVolumeInfo> = emptyList(),
    val isScanningUpnp: Boolean = false,
    val isBrowsing: Boolean = false,
    val wakingStatus: String? = null,
    val error: String? = null,
    val browseGeneration: Long = 0L,
    val folderFocusMemory: Map<String, String> = emptyMap(),
    val pendingRestoreNodeId: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HarborViewModel(application: Application) : AndroidViewModel(application) {

    private val app: HarborApplication get() = getApplication()
    private val db get() = app.database

    val settings: StateFlow<AppSettings> = app.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val sources: StateFlow<List<MediaSourceEntity>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaSourceDao().observeAll() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val libraryFolders: StateFlow<List<LibraryFolderEntity>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.libraryFolderDao().observeAll() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val resumeLastWatched: StateFlow<MediaItemWithDetails?> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observeResumeLastWatched() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val continueWatching: StateFlow<List<MediaItemWithDetails>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observeContinueWatching(20) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pinnedPlaylists: StateFlow<List<PlaylistEntity>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.playlistDao().observePinnedPlaylists() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val moviesSearchQuery = MutableStateFlow("")
    val movies: StateFlow<List<MediaItemWithDetails>> = combine(HarborDatabase.dbEpoch, moviesSearchQuery) { _, q -> q }
        .flatMapLatest { q ->
            val trimmed = q.trim()
            if (trimmed.isBlank()) {
                db.mediaItemDao().observeMovies()
            } else {
                val fts = sanitizeFts4Query(trimmed)
                val like = escapeSqlLikeQuery(trimmed)
                val searchFlow = if (fts.isBlank()) {
                    db.mediaItemDao().searchMoviesByLike(like)
                } else {
                    db.mediaItemDao().searchMoviesCombined(fts, like)
                }
                searchFlow.catch { emit(emptyList()) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val shows: StateFlow<List<ShowSummary>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observeShowSummaries() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAdded: StateFlow<List<HomeRecentEntry>> = combine(
        HarborDatabase.dbEpoch.flatMapLatest { db.mediaItemDao().observeRecentlyAddedMovies(24) },
        shows,
    ) { movies, showList -> mergeHomeRecent(movies, showList) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchQuery = MutableStateFlow("")

    /** Every title with its [searchKey], worked out once instead of at every letter. Null until loaded. */
    private val titleKeys: StateFlow<List<Pair<TitleName, String>>?> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observeTitleNames() }
        .map { names -> names.map { it to searchKey(it.name) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val searchResults: StateFlow<SearchResults> = searchQuery
        .map { it.trim() }
        .distinctUntilChanged()
        .flatMapLatest { q ->
            if (q.isEmpty()) return@flatMapLatest flowOf(SearchResults())
            delay(150L) // Between key presses
            val key = searchKey(q)
            combine(titleKeys.filterNotNull(), shows) { titles, allShows ->
                val hits = titles.mapNotNull { (title, titleKey) -> searchRank(titleKey, key)?.let { Triple(it, titleKey, title) } }
                    .sortedWith(compareBy({ it.first }, { it.second }))
                    .map { it.third }
                val (films, episodes) = hits.partition { it.mediaType == MediaKind.MOVIE }
                val foundShows = allShows.mapNotNull { show -> searchRank(searchKey(show.showTitle), key)?.let { it to show } }
                    .sortedBy { it.first }
                    .map { it.second }
                Triple(films.take(SEARCH_ROW_LIMIT), episodes.take(SEARCH_ROW_LIMIT), foundShows)
            }.flatMapLatest { (films, episodes, foundShows) ->
                db.mediaItemDao().observeByFingerprints((films + episodes).map { it.fingerprint }).map { loaded ->
                    val byId = loaded.associateBy { it.item.fingerprint }
                    SearchResults(q, films.mapNotNull { byId[it.fingerprint] }, foundShows, episodes.mapNotNull { byId[it.fingerprint] })
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchResults())

    /** Show to open when TV Shows is entered next (set by a series card on Home or in Search). */
    private var pendingShow: PendingShow? = null

    fun requestOpenShow(showKey: String, fromSearch: Boolean = false) {
        pendingShow = PendingShow(showKey, fromSearch)
    }

    fun consumePendingShow(): PendingShow? = pendingShow.also { pendingShow = null }

    val playlists: StateFlow<List<PlaylistWithCount>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.playlistDao().observePlaylistsWithCount() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedSmart: StateFlow<List<MediaItemWithDetails>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observeRecentlyPlayed(50) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val unwatchedSmart: StateFlow<List<MediaItemWithDetails>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observeUnwatched(100) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hdr4kSmart: StateFlow<List<MediaItemWithDetails>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.mediaItemDao().observe4kHdrItems(100) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _sourcesUi = MutableStateFlow(SourcesUiState())
    val sourcesUi: StateFlow<SourcesUiState> = _sourcesUi.asStateFlow()
    private var browseJob: Job? = null
    private val scrapeMutex = Mutex()
    private val focusSaveJobs = ConcurrentHashMap<String, Job>()

    val excludedItems: StateFlow<List<ExcludedLibraryItemEntity>> = HarborDatabase.dbEpoch
        .flatMapLatest { db.excludedLibraryItemDao().observeAll() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _imageCacheSizeBytes = MutableStateFlow(0L)
    val imageCacheSizeBytes: StateFlow<Long> = _imageCacheSizeBytes.asStateFlow()

    init {
        refreshUsbVolumes()
        refreshCacheSize()
        viewModelScope.launch {
            if (db.mediaSourceDao().getAll().none { it.type == com.harbor.tv.data.db.SourceType.UPNP }) {
                scanUpnp()
            }
        }
    }

    val syncStatus: StateFlow<String> = app.beaconSync.status

    /** Artwork behind the current screen; screens set it, the app draws it blurred. */
    val ambientArtwork = MutableStateFlow("")

    private var lastAutoScanAt = 0L

    /** Work that runs while Harbor is on screen: catch up with other TVs, look for new media, then stay in sync. */
    suspend fun runWhileVisible() {
        try {
            app.beaconSync.syncIfEnabled()
            autoScanLibrary()
            app.beaconSync.run()
        } finally {
            app.beaconSync.flush()
        }
    }

    /** Scans the marked folders on launch, staying silent unless something new was matched. */
    private suspend fun autoScanLibrary() {
        if (!app.settingsRepository.settingsFlow.first().scanOnLaunch) return
        val now = SystemClock.elapsedRealtime()
        // Android keeps Harbor in memory, so coming back to it counts as a launch, but not every few minutes
        if (lastAutoScanAt != 0L && now - lastAutoScanAt < AUTO_SCAN_INTERVAL_MS) return
        lastAutoScanAt = now
        viewModelScope.launch {
            val added = db.libraryFolderDao().getAll().sumOf { folder ->
                indexThenScrape(folder.folderPath, startStatus = null) { app.sourceRepository.indexLibraryFolder(folder) }
            }
            if (added > 0) showStatus("Added $added new title(s) to your library")
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    private fun showStatus(msg: String) {
        _statusBanner.value = msg
    }

    fun observeViewPref(
        screenKey: String,
        defaultViewMode: ViewMode = ViewMode.POSTER_GRID,
    ): Flow<ViewPreferenceEntity> = HarborDatabase.dbEpoch.flatMapLatest {
        db.viewPreferenceDao().observe(screenKey).map {
            it ?: ViewPreferenceEntity(screenKey = screenKey, viewMode = defaultViewMode.id)
        }
    }

    fun observeFileBrowserViewPref(
        screenKey: String,
        defaultViewMode: FileBrowserViewMode = FileBrowserViewMode.LIST,
    ): Flow<ViewPreferenceEntity> = HarborDatabase.dbEpoch.flatMapLatest {
        db.viewPreferenceDao().observe(screenKey).map {
            it ?: ViewPreferenceEntity(screenKey = screenKey, viewMode = defaultViewMode.id)
        }
    }

    fun updateViewMode(screenKey: String, mode: ViewMode) {
        viewModelScope.launch {
            db.viewPreferenceDao().insertIfAbsent(ViewPreferenceEntity(screenKey = screenKey, viewMode = mode.id))
            db.viewPreferenceDao().updateViewMode(screenKey, mode.id)
        }
    }

    fun updateFileBrowserViewMode(screenKey: String, mode: FileBrowserViewMode) {
        viewModelScope.launch {
            db.viewPreferenceDao().insertIfAbsent(ViewPreferenceEntity(screenKey = screenKey, viewMode = mode.id))
            db.viewPreferenceDao().updateViewMode(screenKey, mode.id)
        }
    }

    fun updateSortOrder(screenKey: String, sort: SortOrder) {
        viewModelScope.launch {
            db.viewPreferenceDao().insertIfAbsent(ViewPreferenceEntity(screenKey = screenKey, sortOrder = sort.id))
            db.viewPreferenceDao().updateSortOrder(screenKey, sort.id)
        }
    }

    fun updateFocusIndex(screenKey: String, index: Int) {
        focusSaveJobs[screenKey]?.cancel()
        focusSaveJobs[screenKey] = viewModelScope.launch {
            delay(250L)
            db.viewPreferenceDao().insertIfAbsent(ViewPreferenceEntity(screenKey = screenKey, lastFocusedIndex = index))
            db.viewPreferenceDao().updateFocusIndex(screenKey, index)
        }
    }

    fun refreshUsbVolumes() {
        viewModelScope.launch {
            val savedTrees = db.mediaSourceDao().getAll().mapNotNull { it.treeUri.takeIf(String::isNotBlank) }
            val vols = withContext(Dispatchers.IO) { app.usbBrowser.listVolumes(savedTrees) }
            _sourcesUi.value = _sourcesUi.value.copy(usbVolumes = vols)
        }
    }

    fun scanUpnp() {
        if (_sourcesUi.value.isScanningUpnp) return
        viewModelScope.launch {
            _sourcesUi.value = _sourcesUi.value.copy(isScanningUpnp = true, error = null)
            val found = suspendRunCatching { app.sourceRepository.scanUpnpServers() }.getOrElse { emptyList() }
            _sourcesUi.value = _sourcesUi.value.copy(isScanningUpnp = false)
            if (found.isEmpty()) {
                showStatus("No UPnP servers answered SSDP multicast. You can add by URL (e.g. http://192.0.2.10:8322/).")
            } else {
                showStatus("Found ${found.size} UPnP server(s): ${found.joinToString { it.name }}")
            }
        }
    }

    fun addUpnpByUrl(url: String, macAddress: String = "") {
        viewModelScope.launch {
            app.sourceRepository.addUpnpServerByUrl(url, macAddress)
                .onSuccess { showStatus("Connected to ${it.name}") }
                .onFailure { showStatus("UPnP error: ${it.message}") }
        }
    }

    fun addSmbSource(name: String, host: String, share: String, user: String, pass: String, macAddress: String = "") {
        viewModelScope.launch {
            app.sourceRepository.addOrUpdateSmbSource(
                id = null,
                name = name,
                host = host,
                shareName = share,
                username = user,
                password = pass,
                macAddress = macAddress,
            ).onSuccess {
                showStatus("Saved SMB share: ${it.name}")
            }.onFailure {
                showStatus("SMB connection failed: ${it.message}")
            }
        }
    }

    fun updateSourceMacAddress(sourceId: String, macAddress: String) {
        viewModelScope.launch {
            app.sourceRepository.updateSourceMacAddress(sourceId, macAddress)
                .onSuccess {
                    if (it.macAddress.isBlank()) showStatus("Cleared Wake-on-LAN MAC for ${it.name}")
                    else showStatus("Saved Wake-on-LAN (${it.macAddress}) for ${it.name}")
                }
                .onFailure { showStatus("Wake-on-LAN error: ${it.message}") }
        }
    }

    fun registerSafTree(uri: Uri, label: String) {
        viewModelScope.launch {
            val entity = app.sourceRepository.registerSafTree(uri.toString(), label)
            refreshUsbVolumes()
            openSource(entity)
        }
    }

    fun deleteSource(sourceId: String): Job {
        return viewModelScope.launch {
            app.beaconSync.whilePaused {
                db.withTransaction {
                    val fps = db.mediaItemDao().getFingerprintsBySource(sourceId)
                    if (fps.isNotEmpty()) {
                        fps.chunked(500).forEach { chunk ->
                            db.metadataDao().deleteByFingerprints(chunk)
                            db.playbackStateDao().deleteByFingerprints(chunk)
                            db.playlistDao().removeEntriesByFingerprints(chunk)
                        }
                    }
                    db.mediaSourceDao().deleteById(sourceId)
                    db.mediaItemDao().deleteBySource(sourceId)
                    db.libraryFolderDao().deleteBySource(sourceId)
                    db.syncBaseDao().clear()
                }
            }
            if (_sourcesUi.value.activeSource?.id == sourceId) {
                closeSourceBrowser()
            }
            refreshUsbVolumes()
            showStatus("Removed source")
        }
    }

    fun openUsbVolume(vol: UsbVolumeInfo) {
        val src = MediaSourceEntity(
            id = vol.id,
            type = com.harbor.tv.data.db.SourceType.USB,
            name = vol.label,
            baseUrl = vol.rootPath.orEmpty(),
            treeUri = vol.treeUri.orEmpty(),
            lastSeenEpoch = System.currentTimeMillis(),
        )
        viewModelScope.launch {
            db.mediaSourceDao().upsert(src)
            openSource(src)
        }
    }

    fun openSource(source: MediaSourceEntity) {
        val current = _sourcesUi.value
        if (current.activeSource?.id == source.id &&
            !current.isBrowsing &&
            current.error == null &&
            current.nodes.isNotEmpty()
        ) {
            return
        }
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            val pref = db.viewPreferenceDao().get("source:${source.id}")
            val rootId = when (source.type) {
                com.harbor.tv.data.db.SourceType.UPNP -> "0"
                com.harbor.tv.data.db.SourceType.SMB -> source.rootPath.trim('/')
                else -> source.treeUri.ifBlank { source.baseUrl }
            }
            val startFolder = pref?.lastFolderId?.takeIf { fid ->
                when (source.type) {
                    // UPnP object IDs (e.g. "0$1$2", "42") do not use slash-delimited prefixes
                    com.harbor.tv.data.db.SourceType.UPNP -> fid.isNotBlank()
                    else -> fid.isNotBlank() && (rootId.isBlank() || fid == rootId || fid.startsWith("$rootId/"))
                }
            } ?: rootId
            val stack = if (startFolder != rootId) {
                listOf(rootId to source.name, startFolder to (pref?.lastFolderPath?.ifBlank { startFolder } ?: startFolder))
            } else {
                listOf(rootId to source.name)
            }
            ensureActive()
            _sourcesUi.value = _sourcesUi.value.copy(
                activeSource = source,
                folderStack = stack,
                pendingRestoreNodeId = null,
            )
            executeFolderBrowse(source, startFolder, fallbackRootId = rootId.takeIf { startFolder != rootId })
        }
    }

    fun openFolder(folderId: String, name: String) {
        val src = _sourcesUi.value.activeSource ?: return
        val parentFolderId = _sourcesUi.value.folderStack.lastOrNull()?.first
        val newStack = _sourcesUi.value.folderStack + (folderId to name)
        val updatedMemory = if (parentFolderId != null) {
            SourcesFocusMemory.recordChild(_sourcesUi.value.folderFocusMemory, src.id, parentFolderId, folderId)
        } else {
            _sourcesUi.value.folderFocusMemory
        }
        _sourcesUi.value = _sourcesUi.value.copy(
            folderStack = newStack,
            folderFocusMemory = updatedMemory,
            pendingRestoreNodeId = null,
        )
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            val key = "source:${src.id}"
            db.viewPreferenceDao().insertIfAbsent(ViewPreferenceEntity(key, lastFolderId = folderId, lastFolderPath = name))
            db.viewPreferenceDao().updateLastFolder(key, folderId, name)
            ensureActive()
            executeFolderBrowse(src, folderId)
        }
    }

    fun navigateUpFolder(): Boolean {
        val src = _sourcesUi.value.activeSource ?: return false
        val stack = _sourcesUi.value.folderStack
        if (stack.size <= 1) {
            closeSourceBrowser()
            return true
        }
        val poppedFolderId = stack.last().first
        val parentStack = stack.dropLast(1)
        val (parentId, parentName) = parentStack.last()
        val updatedMemory = SourcesFocusMemory.recordChild(
            _sourcesUi.value.folderFocusMemory,
            src.id,
            parentId,
            poppedFolderId,
        )
        _sourcesUi.value = _sourcesUi.value.copy(
            folderStack = parentStack,
            folderFocusMemory = updatedMemory,
            pendingRestoreNodeId = poppedFolderId,
        )
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            val key = "source:${src.id}"
            db.viewPreferenceDao().insertIfAbsent(ViewPreferenceEntity(key, lastFolderId = parentId, lastFolderPath = parentName))
            db.viewPreferenceDao().updateLastFolder(key, parentId, parentName)
            ensureActive()
            executeFolderBrowse(src, parentId)
        }
        return true
    }

    fun clearPendingRestoreNodeId() {
        if (_sourcesUi.value.pendingRestoreNodeId != null) {
            _sourcesUi.value = _sourcesUi.value.copy(pendingRestoreNodeId = null)
        }
    }

    fun refreshCurrentFolder() {
        val current = _sourcesUi.value
        val src = current.activeSource ?: return
        val folderId = current.folderStack.lastOrNull()?.first ?: return
        loadCurrentFolder(src, folderId)
    }

    fun closeSourceBrowser() {
        browseJob?.cancel()
        browseJob = null
        _sourcesUi.value = _sourcesUi.value.copy(
            activeSource = null,
            folderStack = emptyList(),
            nodes = emptyList(),
            isBrowsing = false,
            wakingStatus = null,
            error = null,
            pendingRestoreNodeId = null,
        )
    }

    fun cancelWakingBrowse() {
        browseJob?.cancel()
        browseJob = null
        _sourcesUi.value = _sourcesUi.value.copy(
            isBrowsing = false,
            wakingStatus = null,
            error = "Cancelled waking server",
            browseGeneration = _sourcesUi.value.browseGeneration + 1L,
        )
    }

    private fun loadCurrentFolder(source: MediaSourceEntity, folderId: String) {
        browseJob?.cancel()
        browseJob = viewModelScope.launch {
            executeFolderBrowse(source, folderId)
        }
    }

    private suspend fun executeFolderBrowse(
        source: MediaSourceEntity,
        folderId: String,
        fallbackRootId: String? = null,
    ) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        _sourcesUi.value = _sourcesUi.value.copy(isBrowsing = true, wakingStatus = null, error = null)
        val initialResult = suspendRunCatching { app.sourceRepository.browseFolder(source, folderId) }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (initialResult.isSuccess) {
            _sourcesUi.value = _sourcesUi.value.copy(
                nodes = initialResult.getOrDefault(emptyList()),
                isBrowsing = false,
                wakingStatus = null,
                browseGeneration = _sourcesUi.value.browseGeneration + 1L,
            )
            return
        }

        val err = initialResult.exceptionOrNull()
        // If a saved non-root folder ID no longer exists on the server (e.g. UPnP restarted), fall back to root
        if (fallbackRootId != null && !WakeOnLanClient.isNetworkReachabilityError(err)) {
            val rootResult = suspendRunCatching { app.sourceRepository.browseFolder(source, fallbackRootId) }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (rootResult.isSuccess) {
                _sourcesUi.value = _sourcesUi.value.copy(
                    folderStack = listOf(fallbackRootId to source.name),
                    nodes = rootResult.getOrDefault(emptyList()),
                    isBrowsing = false,
                    wakingStatus = null,
                    error = null,
                    browseGeneration = _sourcesUi.value.browseGeneration + 1L,
                )
                return
            }
        }

        if (source.macAddress.isNotBlank() && WakeOnLanClient.isNetworkReachabilityError(err)) {
            for (attempt in 1..10) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (attempt == 1 || attempt == 4) {
                    WakeOnLanClient.sendMagicPacket(source.macAddress)
                }
                _sourcesUi.value = _sourcesUi.value.copy(
                    isBrowsing = false,
                    wakingStatus = "Waking ${source.name}... (${attempt * 3}s / 30s)",
                    error = null,
                )
                delay(3_000L)
                val retryResult = suspendRunCatching { app.sourceRepository.browseFolder(source, folderId) }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (retryResult.isSuccess) {
                    _sourcesUi.value = _sourcesUi.value.copy(
                        nodes = retryResult.getOrDefault(emptyList()),
                        isBrowsing = false,
                        wakingStatus = null,
                        error = null,
                        browseGeneration = _sourcesUi.value.browseGeneration + 1L,
                    )
                    return
                }
            }
        }

        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        _sourcesUi.value = _sourcesUi.value.copy(
            isBrowsing = false,
            wakingStatus = null,
            error = err?.message ?: "Browse failed",
            browseGeneration = _sourcesUi.value.browseGeneration + 1L,
        )
    }

    private fun refreshCurrentSourcesMetadataInPlace() {
        val currentNodes = _sourcesUi.value.nodes
        if (currentNodes.none { it is BrowseNode.VideoFile }) return
        viewModelScope.launch {
            val fps = currentNodes.filterIsInstance<BrowseNode.VideoFile>().map { it.item.item.fingerprint }
            if (fps.isEmpty()) return@launch
            val metaMap = HashMap<String, MetadataEntity>(fps.size)
            val playMap = HashMap<String, PlaybackStateEntity>(fps.size)
            fps.chunked(500).forEach { chunk ->
                db.metadataDao().getByFingerprints(chunk).forEach { metaMap[it.fingerprint] = it }
                db.playbackStateDao().getByFingerprints(chunk).forEach { playMap[it.fingerprint] = it }
            }
            val latestNodes = _sourcesUi.value.nodes
            val refreshed = latestNodes.map { node ->
                if (node is BrowseNode.VideoFile) {
                    val fp = node.item.item.fingerprint
                    node.copy(
                        item = node.item.copy(
                            metadata = metaMap[fp],
                            playbackState = playMap[fp],
                        ),
                    )
                } else {
                    node
                }
            }
            _sourcesUi.value = _sourcesUi.value.copy(nodes = refreshed)
        }
    }

    fun markLibraryFolder(
        source: MediaSourceEntity,
        folderId: String,
        folderPath: String,
        contentType: String,
    ) {
        viewModelScope.launch {
            val entity = LibraryFolderEntity(
                sourceId = source.id,
                folderId = folderId,
                sourceName = source.name,
                folderPath = folderPath,
                contentType = contentType,
            )
            db.libraryFolderDao().upsert(entity)
            val label = contentTypeDisplayName(contentType)
            indexThenScrape(
                folderLabel = folderPath,
                startStatus = "Marked \"$folderPath\" as $label — scanning...",
                busyStatus = "Marked \"$folderPath\" as $label (a scan is already running)",
            ) { app.sourceRepository.indexLibraryFolder(entity) }
        }
    }

    fun unmarkLibraryFolder(sourceId: String, folderId: String) {
        viewModelScope.launch {
            db.libraryFolderDao().delete(sourceId, folderId)
            showStatus("Removed folder mark")
        }
    }

    fun indexAndScrapeCurrentFolder() {
        val src = _sourcesUi.value.activeSource ?: return
        val stack = _sourcesUi.value.folderStack
        val folderId = stack.lastOrNull()?.first ?: return
        val folderPath = stack.joinToString(" / ") { it.second }
        viewModelScope.launch {
            val directMark = db.libraryFolderDao().get(src.id, folderId)
            if (directMark != null) {
                indexThenScrape(folderPath, "Scanning \"$folderPath\" as ${contentTypeDisplayName(directMark.contentType)}...") {
                    app.sourceRepository.indexLibraryFolder(directMark)
                }
                return@launch
            }
            val ancestorMark = stack.dropLast(1).reversed().firstNotNullOfOrNull { (id, _) ->
                db.libraryFolderDao().get(src.id, id)
            }
            if (ancestorMark?.contentType == LibraryContentType.TV_SHOWS && stack.size >= 2) {
                val showFolderIdx = stack.indexOfFirst { it.first == ancestorMark.folderId } + 1
                val showHint = stack.getOrNull(showFolderIdx)?.second
                indexThenScrape(folderPath, "Scanning \"$folderPath\" (Show: ${showHint ?: "TV"})...") {
                    app.sourceRepository.indexFolderWithContentType(
                        source = src,
                        folderIdOrPath = folderId,
                        contentType = LibraryContentType.TV_SHOWS,
                        rootFolderName = showHint.orEmpty(),
                    )
                }
            } else if (ancestorMark?.contentType == LibraryContentType.MOVIES) {
                indexThenScrape(folderPath, "Scanning \"$folderPath\" as Films...") {
                    app.sourceRepository.indexFolderWithContentType(
                        source = src,
                        folderIdOrPath = folderId,
                        contentType = LibraryContentType.MOVIES,
                        rootFolderName = stack.last().second,
                    )
                }
            } else {
                indexThenScrape(folderPath, "Indexing ${src.name}...") {
                    app.sourceRepository.indexFolderRecursive(src, folderId)
                }
            }
        }
    }

    /**
     * Every folder scan goes through here: one scan at a time, index, then ask TMDB only about files without metadata.
     * Returns how many files were matched. A null [startStatus] keeps the whole scan silent.
     */
    private suspend fun indexThenScrape(
        folderLabel: String,
        startStatus: String?,
        busyStatus: String = "A library scan/scrape is already in progress.",
        index: suspend () -> List<MediaItemEntity>,
    ): Int {
        val report: (String) -> Unit = { if (startStatus != null) showStatus(it) }
        if (!scrapeMutex.tryLock()) {
            report(busyStatus)
            return 0
        }
        try {
            startStatus?.let(::showStatus)
            val items = suspendRunCatching { index() }.getOrElse { emptyList() }
            val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
            if (key.isBlank()) {
                report("Indexed ${items.size} file(s) from \"$folderLabel\" (add TMDB key in Settings to scrape metadata)")
                return 0
            }
            val withMetadata = HashSet<String>()
            items.map { it.fingerprint }.chunked(500).forEach { chunk ->
                db.metadataDao().getByFingerprints(chunk).mapTo(withMetadata) { it.fingerprint }
            }
            val retryBefore = System.currentTimeMillis() - RETRY_UNMATCHED_AFTER_MS
            val toScrape = items.filter { it.fingerprint !in withMetadata && it.scrapeAttemptEpoch < retryBefore }
            val scraped = scrapeAndRemember(toScrape, key, "Scraping $folderLabel".takeIf { startStatus != null })
            refreshCurrentSourcesMetadataInPlace()
            report("Indexed ${items.size} file(s) from \"$folderLabel\", scraped $scraped with TMDB")
            return scraped
        } finally {
            scrapeMutex.unlock()
        }
    }

    /** Scrapes [items]. Files TMDB found no match for are not asked about again for [RETRY_UNMATCHED_AFTER_MS]. */
    private suspend fun scrapeAndRemember(items: List<MediaItemEntity>, key: String, progressLabel: String?): Int {
        if (items.isEmpty()) return 0
        val outcome = app.tmdbScraper.scrapeUnmatched(items, key) { done, total ->
            if (progressLabel != null) _statusBanner.value = "$progressLabel ($done/$total)..."
        }
        val now = System.currentTimeMillis()
        outcome.unmatchedFingerprints.chunked(500).forEach { db.mediaItemDao().markScrapeAttempted(it, now) }
        return outcome.matched
    }

    /** Fetches every matched title again, so a new TMDB language reaches the whole library. */
    fun refreshMatchedTitles() = viewModelScope.launch {
        val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
        if (key.isBlank()) {
            showStatus("Set your TMDB API key in Settings first.")
            return@launch
        }
        if (!scrapeMutex.tryLock()) {
            showStatus("A library scan/scrape is already in progress.")
            return@launch
        }
        try {
            val items = db.mediaItemDao().getMatched()
            val updated = app.tmdbScraper.refreshMatched(items, key) { done, total ->
                _statusBanner.value = "Refreshing titles ($done/$total)..."
            }
            refreshCurrentSourcesMetadataInPlace()
            showStatus(
                if (updated == items.size) "Refreshed $updated title(s)"
                else "Refreshed $updated of ${items.size} title(s). The others keep the details they had.",
            )
        } finally {
            scrapeMutex.unlock()
        }
    }

    fun scanAndScrapeAllLibraryFolders(contentTypeFilter: String? = null) {
        viewModelScope.launch {
            if (!scrapeMutex.tryLock()) {
                showStatus("A library scan/scrape is already in progress.")
                return@launch
            }
            try {
                val allMarked = db.libraryFolderDao().getAll()
                val targetFolders = if (contentTypeFilter == null) {
                    allMarked
                } else {
                    allMarked.filter {
                        it.contentType == contentTypeFilter || it.contentType == LibraryContentType.AUTO
                    }
                }
                var indexedTotal = 0
                for (folder in targetFolders) {
                    _statusBanner.value = "Scanning ${folder.sourceName} / ${folder.folderPath}..."
                    val items = suspendRunCatching { app.sourceRepository.indexLibraryFolder(folder) }
                        .getOrElse { emptyList() }
                    indexedTotal += items.size
                }
                val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
                if (key.isBlank()) {
                    showStatus(
                        if (targetFolders.isNotEmpty()) {
                            "Scanned ${targetFolders.size} folder(s) ($indexedTotal files). Set your TMDB API key in Settings first."
                        } else {
                            "Set your TMDB API key in Settings first."
                        },
                    )
                    return@launch
                }
                val retryBefore = System.currentTimeMillis() - RETRY_UNMATCHED_AFTER_MS
                val dao = db.mediaItemDao()
                val unmatched = when (contentTypeFilter) {
                    LibraryContentType.MOVIES -> dao.getAllWithoutMetadataByType(MediaKind.MOVIE, retryBefore, limit = 1000)
                    LibraryContentType.TV_SHOWS -> dao.getAllWithoutMetadataByType(MediaKind.EPISODE, retryBefore, limit = 1000)
                    else -> dao.getAllWithoutMetadata(retryBefore, limit = 1000)
                }
                if (unmatched.isEmpty()) {
                    showStatus(
                        if (targetFolders.isNotEmpty()) {
                            "Scanned ${targetFolders.size} folder(s) ($indexedTotal files). Nothing new to scrape (files TMDB could not match are retried weekly)."
                        } else {
                            "No unmatched items. Mark Films / TV folders in Sources first."
                        },
                    )
                    return@launch
                }
                showStatus("Scraping ${unmatched.size} item(s)...")
                val count = scrapeAndRemember(unmatched, key, "Scraping TMDB metadata")
                refreshCurrentSourcesMetadataInPlace()
                showStatus(
                    "Scraped $count / ${unmatched.size} item(s)" +
                        if (targetFolders.isNotEmpty()) " across ${targetFolders.size} folder(s)." else ".",
                )
            } finally {
                scrapeMutex.unlock()
            }
        }
    }

    fun scrapeUnmatchedLibrary() {
        scanAndScrapeAllLibraryFolders(contentTypeFilter = null)
    }

    private fun contentTypeDisplayName(contentType: String): String = when (contentType) {
        LibraryContentType.MOVIES -> "Films"
        LibraryContentType.TV_SHOWS -> "TV Shows"
        else -> "Auto-Sort"
    }

    fun scrapeSingleItem(item: MediaItemWithDetails) {
        viewModelScope.launch {
            val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
            if (key.isBlank()) {
                showStatus("Set your TMDB API key in Settings first.")
                return@launch
            }
            db.mediaItemDao().upsert(item.item)
            val meta = app.tmdbScraper.scrapeItem(item.item, key)
            if (meta != null) showStatus("Matched: ${meta.title}")
            else showStatus("No TMDB match for ${item.item.parsedTitle.ifBlank { item.item.title }}")
        }
    }

    fun cleanUnscrapedEntries() {
        viewModelScope.launch {
            val removed = db.mediaItemDao().deleteUnscrapedOrphans()
            showStatus(
                if (removed > 0) "Cleaned $removed unscraped file entry(s) from library cache."
                else "Library cache already clean.",
            )
        }
    }

    fun removeFromContinueWatching(item: MediaItemEntity) {
        viewModelScope.launch {
            db.playbackStateDao().removeFromContinueWatching(item.fingerprint, item.showKey)
        }
    }

    fun toggleWatched(item: MediaItemWithDetails) {
        viewModelScope.launch {
            val existing = db.playbackStateDao().getByFingerprint(item.item.fingerprint)
            val newWatched = !(existing?.watched ?: false)
            if (existing == null) {
                db.playbackStateDao().upsert(
                    com.harbor.tv.data.db.PlaybackStateEntity(
                        fingerprint = item.item.fingerprint,
                        durationMs = item.effectiveDurationMs,
                        watched = newWatched,
                        lastPlayedEpoch = System.currentTimeMillis(),
                    ),
                )
            } else {
                db.playbackStateDao().updateWatched(item.item.fingerprint, newWatched, System.currentTimeMillis())
            }
            refreshCurrentSourcesMetadataInPlace()
        }
    }

    fun observeShowEpisodes(showKey: String): Flow<List<MediaItemWithDetails>> =
        HarborDatabase.dbEpoch.flatMapLatest { db.mediaItemDao().observeEpisodesForShow(showKey) }

    suspend fun buildContextualPlaybackRequest(
        item: MediaItemWithDetails,
        fallbackQueue: List<MediaItemWithDetails> = emptyList(),
        resume: Boolean = true,
    ): PlaybackRequest {
        if (item.item.mediaType == MediaKind.EPISODE && item.item.showKey.isNotBlank()) {
            episodeRequest(db.mediaItemDao().getEpisodesForShow(item.item.showKey), item, resume)?.let { return it }
        }
        if (fallbackQueue.size > 1) {
            val idx = fallbackQueue.indexOfFirst { it.item.fingerprint == item.item.fingerprint }
            if (idx >= 0) {
                return PlaybackRequest(queue = fallbackQueue, startIndex = idx, resume = resume)
            }
        }
        if (item.item.mediaType == MediaKind.MOVIE) {
            val movieQueue = movies.value
            val idx = movieQueue.indexOfFirst { it.item.fingerprint == item.item.fingerprint }
            if (idx >= 0) {
                return PlaybackRequest(queue = movieQueue, startIndex = idx, resume = resume)
            }
        }
        return PlaybackRequest(queue = listOf(item), startIndex = 0, resume = resume)
    }

    fun observePlaylistEntries(playlistId: String): Flow<List<MediaItemWithDetails>> =
        HarborDatabase.dbEpoch.flatMapLatest {
            db.playlistDao().observeEntries(playlistId).map { list ->
                list.map { it.toMediaItemWithDetails() }
            }
        }

    fun observeMediaItem(fingerprint: String): Flow<MediaItemWithDetails?> =
        HarborDatabase.dbEpoch.flatMapLatest { db.mediaItemDao().observeByFingerprint(fingerprint) }

    fun createPlaylist(
        name: String,
        initialFingerprint: String? = null,
        initialItem: com.harbor.tv.data.db.MediaItemEntity? = null,
    ) {
        viewModelScope.launch {
            if (initialItem != null) {
                db.mediaItemDao().upsert(initialItem)
            }
            val id = UUID.randomUUID().toString()
            db.playlistDao().upsertPlaylist(
                PlaylistEntity(
                    id = id,
                    name = name.trim(),
                    pinnedToHome = false,
                    createdAtEpoch = System.currentTimeMillis(),
                ),
            )
            val fp = initialItem?.fingerprint ?: initialFingerprint
            if (fp != null) {
                db.playlistDao().upsertEntry(PlaylistEntryEntity(id, fp, 0))
            }
            showStatus("Created playlist \"$name\"")
        }
    }

    fun addToPlaylist(playlistId: String, fingerprint: String) {
        viewModelScope.launch {
            val order = db.playlistDao().nextSortOrder(playlistId)
            db.playlistDao().upsertEntry(PlaylistEntryEntity(playlistId, fingerprint, order))
            showStatus("Added to playlist")
        }
    }

    fun addItemToPlaylist(playlistId: String, item: com.harbor.tv.data.db.MediaItemEntity) {
        viewModelScope.launch {
            db.mediaItemDao().upsert(item)
            val order = db.playlistDao().nextSortOrder(playlistId)
            db.playlistDao().upsertEntry(PlaylistEntryEntity(playlistId, item.fingerprint, order))
            showStatus("Added to playlist")
        }
    }

    fun removeFromPlaylist(playlistId: String, fingerprint: String) {
        viewModelScope.launch {
            db.playlistDao().removeEntry(playlistId, fingerprint)
        }
    }

    fun togglePinPlaylist(playlistId: String, pinned: Boolean) {
        viewModelScope.launch {
            db.playlistDao().setPinned(playlistId, pinned)
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        viewModelScope.launch {
            db.playlistDao().renamePlaylist(playlistId, newName.trim())
        }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch {
            db.playlistDao().clearEntries(playlistId)
            db.playlistDao().deletePlaylist(playlistId)
        }
    }

    fun updateTmdbKey(key: String) = viewModelScope.launch { app.settingsRepository.setTmdbApiKey(key) }
    fun testTmdbKey(key: String) {
        viewModelScope.launch {
            app.tmdbScraper.testApiKey(key)
                .onSuccess { showStatus(it) }
                .onFailure { showStatus("TMDB check failed: ${it.message}") }
        }
    }

    fun setEarcPassthrough(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setEarcPassthrough(enabled) }
    fun setAutoFrameRate(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setAutoFrameRate(enabled) }
    fun setHdrSafeOsd(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setHdrSafeOsd(enabled) }
    fun setNextUp(enabled: Boolean) = viewModelScope.launch { app.settingsRepository.setNextUpEnabled(enabled) }
    fun setTmdbLanguage(lang: String) = viewModelScope.launch { app.settingsRepository.setTmdbLanguage(lang) }
    fun setDefaultAudioLanguage(lang: String) = viewModelScope.launch { app.settingsRepository.setDefaultAudioLanguage(lang) }
    fun setDefaultSubtitleLanguage(lang: String) = viewModelScope.launch { app.settingsRepository.setDefaultSubtitleLanguage(lang) }
    fun setSubtitleFontSize(sizeSp: Float) = viewModelScope.launch { app.settingsRepository.setSubtitleFontSizeSp(sizeSp) }
    fun setSubtitleOpacity(opacity: Float) = viewModelScope.launch { app.settingsRepository.setSubtitleOpacity(opacity) }
    fun setSubtitleVerticalOffset(fraction: Float) = viewModelScope.launch {
        app.settingsRepository.setSubtitleVerticalOffsetFraction(fraction)
    }
    fun setSubtitleColor(preset: com.harbor.tv.data.settings.SubtitleColorPreset) = viewModelScope.launch {
        app.settingsRepository.setSubtitleColor(preset)
    }
    fun setSubtitleFont(preset: com.harbor.tv.data.settings.SubtitleFontPreset) = viewModelScope.launch {
        app.settingsRepository.setSubtitleFont(preset)
    }
    fun setSubtitleEdge(preset: com.harbor.tv.data.settings.SubtitleEdgePreset) = viewModelScope.launch {
        app.settingsRepository.setSubtitleEdge(preset)
    }
    fun setOverrideEmbeddedSubtitleStyles(enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setOverrideEmbeddedSubtitleStyles(enabled)
    }

    fun setUltrawideSubtitleShift(enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setUltrawideSubtitleShift(enabled)
    }

    fun setNightModeEnabled(enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setNightModeEnabled(enabled)
    }

    val audioOutputs: StateFlow<List<AudioOutput>> = app.audioOutputs.devices

    fun refreshAudioOutputs() = app.audioOutputs.refresh()

    fun setAudioOutput(output: AudioOutputKind) = viewModelScope.launch { app.settingsRepository.setAudioOutput(output) }

    fun cycleAudioOption(output: AudioOutputKind, option: AudioOption<*>) = viewModelScope.launch {
        app.settingsRepository.updateAudioProfile(output, option::next)
    }

    fun setThemePreset(preset: HarborThemePreset) = viewModelScope.launch {
        app.settingsRepository.setThemePreset(preset)
    }

    fun setDefaultAspectMode(mode: AspectZoomMode) = viewModelScope.launch {
        app.settingsRepository.setDefaultAspectModeId(mode.name)
    }

    fun setDefaultMoviesViewMode(mode: ViewMode) = viewModelScope.launch {
        app.settingsRepository.setDefaultMoviesViewMode(mode)
        db.viewPreferenceDao().updateViewModeByPattern("movies", mode.id)
    }

    fun setDefaultTvEpisodesViewMode(mode: ViewMode) = viewModelScope.launch {
        app.settingsRepository.setDefaultTvEpisodesViewMode(mode)
        db.viewPreferenceDao().updateViewModeByPattern("show:%", mode.id)
    }

    fun setDefaultSourcesViewMode(mode: FileBrowserViewMode) = viewModelScope.launch {
        app.settingsRepository.setDefaultSourcesViewMode(mode)
        db.viewPreferenceDao().updateViewModeByPattern("source:%", mode.id)
    }

    fun setDefaultPlaylistsViewMode(mode: ViewMode) = viewModelScope.launch {
        app.settingsRepository.setDefaultPlaylistsViewMode(mode)
        db.viewPreferenceDao().updateViewModeByPattern("playlist:%", mode.id)
    }

    fun setHomeHeroStyle(style: HomeHeroStyle) = viewModelScope.launch {
        app.settingsRepository.setHomeHeroStyle(style)
    }

    fun setHomeRowCardStyle(style: HomeRowCardStyle) = viewModelScope.launch {
        app.settingsRepository.setHomeRowCardStyle(style)
    }

    fun setHomeShowContinueWatching(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setHomeShowContinueWatching(show)
    }

    fun setHomeShowRecentlyAdded(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setHomeShowRecentlyAdded(show)
    }

    fun setHomeShowPinnedPlaylists(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setHomeShowPinnedPlaylists(show)
    }

    fun setRatingDisplayMode(mode: RatingDisplayMode) = viewModelScope.launch {
        app.settingsRepository.setRatingDisplayMode(mode)
    }

    // --- Library Hold Actions (Rescrape, Rename Lock, Remove & Exclude, Show Watched) ---

    suspend fun searchTmdbCandidates(query: String, mediaType: String): Result<List<TmdbSearchCandidate>> {
        val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
        return app.tmdbScraper.searchCandidates(query, mediaType, key)
    }

    fun applyRescrapeMovie(item: MediaItemWithDetails, candidate: TmdbSearchCandidate) {
        viewModelScope.launch {
            val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
            if (key.isBlank()) {
                showStatus("Set your TMDB API key in Settings first.")
                return@launch
            }
            val normalizedItem = item.item.copy(mediaType = MediaKind.MOVIE, showKey = "")
            db.excludedLibraryItemDao().deleteByFingerprint(normalizedItem.fingerprint)
            db.mediaItemDao().upsert(normalizedItem)
            app.tmdbScraper.scrapeMovieByTmdbId(normalizedItem, candidate.id, key)
                .onSuccess { meta ->
                    val effective = if (meta.isTitleLocked && meta.customTitle.isNotBlank()) meta.customTitle else meta.title
                    refreshCurrentSourcesMetadataInPlace()
                    showStatus("Matched: $effective")
                }
                .onFailure { showStatus("Rescrape failed: ${it.message}") }
        }
    }

    fun applyRescrapeShow(showKey: String, candidate: TmdbSearchCandidate) {
        viewModelScope.launch {
            val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
            if (key.isBlank()) {
                showStatus("Set your TMDB API key in Settings first.")
                return@launch
            }
            val episodes = db.mediaItemDao().getEpisodesForShow(showKey).map { it.item }
            if (episodes.isEmpty()) {
                showStatus("No episodes found for show")
                return@launch
            }
            showStatus("Updating ${episodes.size} episode(s) to \"${candidate.title}\"...")
            app.tmdbScraper.scrapeEpisodesByShowTmdbId(episodes, candidate.id, key) { done, total ->
                _statusBanner.value = "Updating ${candidate.title} ($done/$total)..."
            }.onSuccess { count ->
                showStatus("Updated $count episode(s) to \"${candidate.title}\"")
            }.onFailure {
                showStatus("Show rescrape failed: ${it.message}")
            }
        }
    }

    fun applyRescrapeEpisode(
        item: MediaItemWithDetails,
        candidate: TmdbSearchCandidate,
        applyToWholeShow: Boolean,
    ) {
        if (applyToWholeShow && item.item.showKey.isNotBlank()) {
            applyRescrapeShow(item.item.showKey, candidate)
            return
        }
        viewModelScope.launch {
            val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
            if (key.isBlank()) {
                showStatus("Set your TMDB API key in Settings first.")
                return@launch
            }
            val resolvedShowKey = item.item.showKey.ifBlank { FilenameParser.showKeyOf(candidate.title) }
            val normalizedItem = item.item.copy(
                mediaType = MediaKind.EPISODE,
                showKey = resolvedShowKey,
                seasonNumber = item.item.seasonNumber ?: 1,
                episodeNumber = item.item.episodeNumber ?: 1,
            )
            db.excludedLibraryItemDao().deleteByFingerprint(normalizedItem.fingerprint)
            db.mediaItemDao().upsert(normalizedItem)
            app.tmdbScraper.scrapeEpisodesByShowTmdbId(listOf(normalizedItem), candidate.id, key)
                .onSuccess {
                    refreshCurrentSourcesMetadataInPlace()
                    showStatus("Updated match: ${candidate.title}")
                }
                .onFailure { showStatus("Rescrape failed: ${it.message}") }
        }
    }

    fun renameMovie(item: MediaItemWithDetails, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            db.mediaItemDao().upsert(item.item)
            val existing = db.metadataDao().getByFingerprint(item.item.fingerprint)
            if (existing != null) {
                db.metadataDao().updateCustomTitle(item.item.fingerprint, clean, locked = true)
            } else {
                db.metadataDao().upsert(
                    MetadataEntity(
                        fingerprint = item.item.fingerprint,
                        title = item.displayTitle,
                        customTitle = clean,
                        isTitleLocked = true,
                    ),
                )
            }
            refreshCurrentSourcesMetadataInPlace()
            showStatus("Renamed to \"$clean\" (locked against rescrapes)")
        }
    }

    fun resetMovieTitle(item: MediaItemWithDetails) {
        viewModelScope.launch {
            db.metadataDao().updateCustomTitle(item.item.fingerprint, "", locked = false)
            showStatus("Restored scraped title")
        }
    }

    fun renameShow(showKey: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val eps = db.mediaItemDao().getEpisodesForShow(showKey)
            val fps = eps.map { it.item.fingerprint }
            if (fps.isNotEmpty()) {
                db.metadataDao().updateShowCustomTitle(fps, clean, locked = true)
                showStatus("Renamed show to \"$clean\" (locked against rescrapes)")
            }
        }
    }

    fun resetShowTitle(showKey: String) {
        viewModelScope.launch {
            val eps = db.mediaItemDao().getEpisodesForShow(showKey)
            eps.forEach { ep ->
                val md = ep.metadata ?: return@forEach
                val keepLock = md.customEpisodeTitle.isNotBlank()
                db.metadataDao().upsert(md.copy(customTitle = "", isTitleLocked = keepLock))
            }
            showStatus("Restored scraped show title")
        }
    }

    fun renameEpisode(item: MediaItemWithDetails, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            db.mediaItemDao().upsert(item.item)
            val existing = db.metadataDao().getByFingerprint(item.item.fingerprint)
            if (existing != null) {
                db.metadataDao().updateCustomEpisodeTitle(item.item.fingerprint, clean, locked = true)
            } else {
                db.metadataDao().upsert(
                    MetadataEntity(
                        fingerprint = item.item.fingerprint,
                        title = item.effectiveShowTitle,
                        customEpisodeTitle = clean,
                        isTitleLocked = true,
                    ),
                )
            }
            refreshCurrentSourcesMetadataInPlace()
            showStatus("Renamed episode to \"$clean\" (locked against rescrapes)")
        }
    }

    fun resetEpisodeTitle(item: MediaItemWithDetails) {
        viewModelScope.launch {
            val existing = db.metadataDao().getByFingerprint(item.item.fingerprint) ?: return@launch
            val keepLock = existing.customTitle.isNotBlank()
            db.metadataDao().updateCustomEpisodeTitle(item.item.fingerprint, "", locked = keepLock)
            showStatus("Restored scraped episode title")
        }
    }

    fun removeItemFromLibrary(item: MediaItemWithDetails) {
        viewModelScope.launch {
            val fp = item.item.fingerprint
            db.excludedLibraryItemDao().upsert(
                ExcludedLibraryItemEntity(
                    fingerprint = fp,
                    sourceId = item.item.sourceId,
                    relativePath = item.item.relativePath,
                    displayTitle = item.displayTitle,
                    mediaType = item.item.mediaType,
                    excludedAtEpoch = System.currentTimeMillis(),
                ),
            )
            db.metadataDao().deleteByFingerprint(fp)
            db.playlistDao().removeEntriesByFingerprint(fp)
            db.mediaItemDao().deleteByFingerprint(fp)
            showStatus("Removed \"${item.displayTitle}\" from library (excluded from future scans)")
        }
    }

    fun removeShowFromLibrary(show: ShowSummary) {
        viewModelScope.launch {
            val eps = db.mediaItemDao().getEpisodesForShow(show.showKey)
            if (eps.isEmpty()) return@launch
            val now = System.currentTimeMillis()
            val exclusions = eps.map { ep ->
                ExcludedLibraryItemEntity(
                    fingerprint = ep.item.fingerprint,
                    sourceId = ep.item.sourceId,
                    relativePath = ep.item.relativePath,
                    displayTitle = "${show.showTitle} - ${ep.displayTitle}",
                    mediaType = ep.item.mediaType,
                    excludedAtEpoch = now,
                )
            }
            val fps = eps.map { it.item.fingerprint }
            // Chunked: a long show passes SQLite's 999-variable limit on Android 9-11
            db.withTransaction {
                db.excludedLibraryItemDao().upsertAll(exclusions)
                fps.chunked(500).forEach { chunk ->
                    db.metadataDao().deleteByFingerprints(chunk)
                    db.playlistDao().removeEntriesByFingerprints(chunk)
                    db.mediaItemDao().deleteByFingerprints(chunk)
                }
            }
            showStatus("Removed \"${show.showTitle}\" (${fps.size} episode(s)) from library")
        }
    }

    fun restoreExcludedItem(fingerprint: String) {
        viewModelScope.launch {
            db.excludedLibraryItemDao().deleteByFingerprint(fingerprint)
            showStatus("Restored item — run Scan & Scrape to re-add to library")
        }
    }

    fun clearAllExcludedItems() {
        viewModelScope.launch {
            db.excludedLibraryItemDao().deleteAll()
            showStatus("Cleared all library exclusions")
        }
    }

    fun markShowWatched(showKey: String, watched: Boolean) {
        viewModelScope.launch {
            val eps = db.mediaItemDao().getEpisodesForShow(showKey)
            val now = System.currentTimeMillis()
            eps.forEach { ep ->
                val existing = db.playbackStateDao().getByFingerprint(ep.item.fingerprint)
                if (existing == null) {
                    db.playbackStateDao().upsert(
                        PlaybackStateEntity(
                            fingerprint = ep.item.fingerprint,
                            durationMs = ep.effectiveDurationMs,
                            watched = watched,
                            lastPlayedEpoch = now,
                        ),
                    )
                } else {
                    db.playbackStateDao().updateWatched(ep.item.fingerprint, watched, now)
                }
            }
            showStatus(if (watched) "Marked show as watched" else "Marked show as unwatched")
        }
    }

    // --- TMDB Account Sign-In & Ratings ---

    suspend fun createTmdbAuthToken(): Result<TmdbAuthToken> {
        val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
        return app.tmdbScraper.createAuthToken(key)
    }

    suspend fun completeTmdbSignIn(requestToken: String): Result<String> {
        val key = app.settingsRepository.settingsFlow.first().tmdbApiKey
        return app.tmdbScraper.completeAuthSession(requestToken, key).map { acct ->
            app.settingsRepository.setTmdbAccountSession(acct.sessionId, acct.username)
            showStatus("Signed into TMDB as ${acct.username}")
            acct.username
        }
    }

    fun signOutTmdbAccount() {
        viewModelScope.launch {
            val st = app.settingsRepository.settingsFlow.first()
            if (st.tmdbSessionId.isNotBlank() && st.tmdbApiKey.isNotBlank()) {
                app.tmdbScraper.deleteSession(st.tmdbSessionId, st.tmdbApiKey)
            }
            app.settingsRepository.clearTmdbAccountSession()
            showStatus("Signed out of TMDB account")
        }
    }

    private suspend fun ensureResolvedShowTmdbId(
        showKey: String,
        existingTmdbShowId: Int,
        fallbackTitle: String,
        releaseYear: Int?,
        apiKey: String,
    ): Int {
        if (existingTmdbShowId > 0) return existingTmdbShowId
        val resolved = app.tmdbScraper.resolveShowTmdbId(fallbackTitle, releaseYear, apiKey) ?: 0
        if (resolved > 0 && showKey.isNotBlank()) {
            val fps = db.mediaItemDao().getEpisodesForShow(showKey).map { it.item.fingerprint }
            if (fps.isNotEmpty()) {
                db.metadataDao().updateTmdbShowId(fps, resolved)
            }
        }
        return resolved
    }

    suspend fun loadCurrentTmdbRating(target: TmdbRatingTarget): Result<Float?> {
        val st = app.settingsRepository.settingsFlow.first()
        val key = st.tmdbApiKey
        val sessionId = st.tmdbSessionId
        if (key.isBlank()) return Result.failure(IllegalStateException("Set your TMDB API key in Settings first."))
        if (sessionId.isBlank()) return Result.failure(IllegalStateException("Sign in to TMDB first."))
        return when (target) {
            is TmdbRatingTarget.Movie -> {
                val tmdbId = target.item.metadata?.tmdbId ?: 0
                if (tmdbId <= 0) return Result.failure(IllegalStateException("Scrape this movie on TMDB first."))
                app.tmdbScraper.fetchMovieRating(tmdbId, sessionId, key).onSuccess { r ->
                    db.metadataDao().updateUserRating(target.item.item.fingerprint, r)
                }
            }
            is TmdbRatingTarget.Show -> {
                val showId = ensureResolvedShowTmdbId(
                    showKey = target.showKey,
                    existingTmdbShowId = target.tmdbShowId,
                    fallbackTitle = target.showTitle,
                    releaseYear = target.releaseYear,
                    apiKey = key,
                )
                if (showId <= 0) return Result.failure(IllegalStateException("Could not resolve TMDB show ID. Rescrape show first."))
                app.tmdbScraper.fetchTvShowRating(showId, sessionId, key).onSuccess { r ->
                    val fps = db.mediaItemDao().getEpisodesForShow(target.showKey).map { it.item.fingerprint }
                    if (fps.isNotEmpty()) db.metadataDao().updateShowUserRating(fps, r)
                }
            }
            is TmdbRatingTarget.Episode -> {
                val meta = target.item.metadata
                val showId = ensureResolvedShowTmdbId(
                    showKey = target.item.item.showKey,
                    existingTmdbShowId = meta?.tmdbShowId ?: 0,
                    fallbackTitle = meta?.title?.ifBlank { target.item.effectiveShowTitle } ?: target.item.effectiveShowTitle,
                    releaseYear = target.item.displayYear,
                    apiKey = key,
                )
                if (showId <= 0) return Result.failure(IllegalStateException("Could not resolve TMDB show ID. Rescrape episode first."))
                val season = target.item.item.seasonNumber ?: 1
                val episode = target.item.item.episodeNumber ?: 1
                app.tmdbScraper.fetchEpisodeRating(showId, season, episode, sessionId, key).onSuccess { r ->
                    db.metadataDao().updateUserRating(target.item.item.fingerprint, r)
                }
            }
        }
    }

    suspend fun submitTmdbRating(target: TmdbRatingTarget, value: Float): Result<Unit> {
        val st = app.settingsRepository.settingsFlow.first()
        val key = st.tmdbApiKey
        val sessionId = st.tmdbSessionId
        if (key.isBlank()) return Result.failure(IllegalStateException("Set your TMDB API key in Settings first."))
        if (sessionId.isBlank()) return Result.failure(IllegalStateException("Sign in to TMDB first."))
        val normalized = TmdbScraper.normalizeTmdbRating(value)
        return when (target) {
            is TmdbRatingTarget.Movie -> {
                val tmdbId = target.item.metadata?.tmdbId ?: 0
                if (tmdbId <= 0) return Result.failure(IllegalStateException("Scrape this movie on TMDB first."))
                app.tmdbScraper.submitMovieRating(tmdbId, normalized, sessionId, key).onSuccess {
                    db.metadataDao().updateUserRating(target.item.item.fingerprint, normalized)
                    showStatus("Rated \"${target.item.displayTitle}\" ★ $normalized on TMDB")
                }
            }
            is TmdbRatingTarget.Show -> {
                val showId = ensureResolvedShowTmdbId(
                    showKey = target.showKey,
                    existingTmdbShowId = target.tmdbShowId,
                    fallbackTitle = target.showTitle,
                    releaseYear = target.releaseYear,
                    apiKey = key,
                )
                if (showId <= 0) return Result.failure(IllegalStateException("Could not resolve TMDB show ID. Rescrape show first."))
                app.tmdbScraper.submitTvShowRating(showId, normalized, sessionId, key).onSuccess {
                    val fps = db.mediaItemDao().getEpisodesForShow(target.showKey).map { it.item.fingerprint }
                    if (fps.isNotEmpty()) db.metadataDao().updateShowUserRating(fps, normalized)
                    showStatus("Rated \"${target.showTitle}\" ★ $normalized on TMDB")
                }
            }
            is TmdbRatingTarget.Episode -> {
                val meta = target.item.metadata
                val showId = ensureResolvedShowTmdbId(
                    showKey = target.item.item.showKey,
                    existingTmdbShowId = meta?.tmdbShowId ?: 0,
                    fallbackTitle = meta?.title?.ifBlank { target.item.effectiveShowTitle } ?: target.item.effectiveShowTitle,
                    releaseYear = target.item.displayYear,
                    apiKey = key,
                )
                if (showId <= 0) return Result.failure(IllegalStateException("Could not resolve TMDB show ID. Rescrape episode first."))
                val season = target.item.item.seasonNumber ?: 1
                val episode = target.item.item.episodeNumber ?: 1
                app.tmdbScraper.submitEpisodeRating(showId, season, episode, normalized, sessionId, key).onSuccess {
                    db.metadataDao().updateUserRating(target.item.item.fingerprint, normalized)
                    showStatus("Rated \"${target.item.displayTitle}\" ★ $normalized on TMDB")
                }
            }
        }
    }

    suspend fun removeTmdbRating(target: TmdbRatingTarget): Result<Unit> {
        val st = app.settingsRepository.settingsFlow.first()
        val key = st.tmdbApiKey
        val sessionId = st.tmdbSessionId
        if (key.isBlank()) return Result.failure(IllegalStateException("Set your TMDB API key in Settings first."))
        if (sessionId.isBlank()) return Result.failure(IllegalStateException("Sign in to TMDB first."))
        return when (target) {
            is TmdbRatingTarget.Movie -> {
                val tmdbId = target.item.metadata?.tmdbId ?: 0
                if (tmdbId <= 0) return Result.failure(IllegalStateException("Scrape this movie on TMDB first."))
                app.tmdbScraper.deleteMovieRating(tmdbId, sessionId, key).onSuccess {
                    db.metadataDao().updateUserRating(target.item.item.fingerprint, null)
                    showStatus("Removed rating for \"${target.item.displayTitle}\"")
                }
            }
            is TmdbRatingTarget.Show -> {
                val showId = ensureResolvedShowTmdbId(
                    showKey = target.showKey,
                    existingTmdbShowId = target.tmdbShowId,
                    fallbackTitle = target.showTitle,
                    releaseYear = target.releaseYear,
                    apiKey = key,
                )
                if (showId <= 0) return Result.failure(IllegalStateException("Could not resolve TMDB show ID."))
                app.tmdbScraper.deleteTvShowRating(showId, sessionId, key).onSuccess {
                    val fps = db.mediaItemDao().getEpisodesForShow(target.showKey).map { it.item.fingerprint }
                    if (fps.isNotEmpty()) db.metadataDao().updateShowUserRating(fps, null)
                    showStatus("Removed rating for \"${target.showTitle}\"")
                }
            }
            is TmdbRatingTarget.Episode -> {
                val meta = target.item.metadata
                val showId = ensureResolvedShowTmdbId(
                    showKey = target.item.item.showKey,
                    existingTmdbShowId = meta?.tmdbShowId ?: 0,
                    fallbackTitle = meta?.title?.ifBlank { target.item.effectiveShowTitle } ?: target.item.effectiveShowTitle,
                    releaseYear = target.item.displayYear,
                    apiKey = key,
                )
                if (showId <= 0) return Result.failure(IllegalStateException("Could not resolve TMDB show ID."))
                val season = target.item.item.seasonNumber ?: 1
                val episode = target.item.item.episodeNumber ?: 1
                app.tmdbScraper.deleteEpisodeRating(showId, season, episode, sessionId, key).onSuccess {
                    db.metadataDao().updateUserRating(target.item.item.fingerprint, null)
                    showStatus("Removed rating for \"${target.item.displayTitle}\"")
                }
            }
        }
    }

    // --- SMB File Browser & Source Actions ---

    fun pinSmbFolderAsSource(
        source: MediaSourceEntity,
        folder: BrowseNode.Folder,
        customName: String,
    ) {
        viewModelScope.launch {
            app.sourceRepository.pinSmbFolderAsSource(source, folder.id, customName)
                .onSuccess { pinned -> showStatus("Pinned \"${pinned.name}\" to Sources") }
                .onFailure { showStatus("Could not pin folder: ${it.message}") }
        }
    }

    fun editSmbSource(
        id: String,
        name: String,
        host: String,
        share: String,
        user: String,
        pass: String,
        macAddress: String,
    ) {
        viewModelScope.launch {
            app.sourceRepository.addOrUpdateSmbSource(
                id = id,
                name = name,
                host = host,
                shareName = share,
                username = user,
                password = pass,
                macAddress = macAddress,
            ).onSuccess { updated ->
                if (_sourcesUi.value.activeSource?.id == updated.id) {
                    _sourcesUi.value = _sourcesUi.value.copy(activeSource = updated)
                }
                showStatus("Updated SMB source: ${updated.name}")
            }.onFailure {
                showStatus("SMB update failed: ${it.message}")
            }
        }
    }

    fun renameSmbFile(source: MediaSourceEntity, item: MediaItemWithDetails, newFileName: String) {
        viewModelScope.launch {
            app.sourceRepository.renameSmbFile(source, item.item, newFileName)
                .onSuccess {
                    showStatus("Renamed to $newFileName")
                    refreshCurrentFolder()
                }
                .onFailure { showStatus("Rename failed: ${it.message}") }
        }
    }

    fun renameSmbFolder(source: MediaSourceEntity, folder: BrowseNode.Folder, newFolderName: String) {
        viewModelScope.launch {
            app.sourceRepository.renameSmbFolder(source, folder.id, newFolderName)
                .onSuccess {
                    showStatus("Renamed folder to $newFolderName")
                    refreshCurrentFolder()
                }
                .onFailure { showStatus("Folder rename failed: ${it.message}") }
        }
    }

    fun deleteSmbFile(source: MediaSourceEntity, item: MediaItemWithDetails) {
        viewModelScope.launch {
            app.sourceRepository.deleteSmbFile(source, item.item)
                .onSuccess {
                    showStatus("Deleted ${item.item.title}")
                    refreshCurrentFolder()
                }
                .onFailure { showStatus("Delete failed: ${it.message}") }
        }
    }

    fun deleteSmbFolder(source: MediaSourceEntity, folder: BrowseNode.Folder) {
        viewModelScope.launch {
            app.sourceRepository.deleteSmbFolder(source, folder.id)
                .onSuccess {
                    showStatus("Deleted folder ${folder.name}")
                    refreshCurrentFolder()
                }
                .onFailure { showStatus("Delete folder failed: ${it.message}") }
        }
    }

    fun indexAndScrapeFolder(source: MediaSourceEntity, folderId: String, folderPath: String) {
        viewModelScope.launch {
            val mark = db.libraryFolderDao().get(source.id, folderId)
            if (mark != null) {
                indexThenScrape(folderPath, "Scanning \"$folderPath\" as ${contentTypeDisplayName(mark.contentType)}...") {
                    app.sourceRepository.indexLibraryFolder(mark)
                }
            } else {
                indexThenScrape(folderPath, "Indexing \"$folderPath\"...") {
                    app.sourceRepository.indexFolderRecursive(source, folderId)
                }
            }
        }
    }

    fun setHomeShowHeroBadges(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setHomeShowHeroBadges(show)
    }

    fun setShowNavMovies(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setShowNavMovies(show)
    }

    fun setShowNavTvShows(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setShowNavTvShows(show)
    }

    fun setShowNavPlaylists(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setShowNavPlaylists(show)
    }

    fun setShowNavSources(show: Boolean) = viewModelScope.launch {
        app.settingsRepository.setShowNavSources(show)
    }

    fun setSpotlightTransition(t: SpotlightTransition) = viewModelScope.launch { app.settingsRepository.setSpotlightTransition(t) }
    fun setSpotlightSeconds(seconds: Int) = viewModelScope.launch { app.settingsRepository.setSpotlightSeconds(seconds) }
    fun setSpotlightCount(count: Int) = viewModelScope.launch { app.settingsRepository.setSpotlightCount(count) }
    fun setSpotlightCycleWhileFocused(on: Boolean) = viewModelScope.launch {
        app.settingsRepository.setSpotlightCycleWhileFocused(on)
    }
    fun setAmbientEffects(on: Boolean) = viewModelScope.launch { app.settingsRepository.setAmbientEffects(on) }
    fun setScanOnLaunch(on: Boolean) = viewModelScope.launch { app.settingsRepository.setScanOnLaunch(on) }
    fun setDlnaReceiverEnabled(on: Boolean) = viewModelScope.launch { app.settingsRepository.setDlnaReceiverEnabled(on) }
    fun setPreferHdr10(on: Boolean) = viewModelScope.launch { app.settingsRepository.setPreferHdr10(on) }
    fun setSyncSettings(on: Boolean) = viewModelScope.launch { app.settingsRepository.setSyncSettings(on) }
    fun setSyncHistory(on: Boolean) = viewModelScope.launch { app.settingsRepository.setSyncHistory(on) }
    fun setSyncPlaylists(on: Boolean) = viewModelScope.launch { app.settingsRepository.setSyncPlaylists(on) }
    fun setSyncFolders(on: Boolean) = viewModelScope.launch { app.settingsRepository.setSyncFolders(on) }
    fun setSyncTmdb(on: Boolean) = viewModelScope.launch { app.settingsRepository.setSyncTmdb(on) }
    fun setSyncEnabled(on: Boolean) = viewModelScope.launch {
        app.settingsRepository.setSyncEnabled(on)
        app.beaconSync.syncIfEnabled()
    }
    fun syncNow() = viewModelScope.launch { app.beaconSync.syncIfEnabled(everything = true) }

    fun refreshCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            val imageSize = File(app.cacheDir, "image_cache").walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val thumbSize = File(app.cacheDir, "video_thumbs").walkTopDown().filter { it.isFile }.sumOf { it.length() }
            _imageCacheSizeBytes.value = imageSize + thumbSize
        }
    }

    fun clearImageCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val loader = SingletonImageLoader.get(app)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
                File(app.cacheDir, "image_cache").deleteRecursively()
                File(app.cacheDir, "video_thumbs").deleteRecursively()
            }
            refreshCacheSize()
            showStatus("Image & thumbnail cache cleared")
        }
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            app.backupManager.exportToUri(uri)
                .onSuccess { bytes -> showStatus("Backup exported (${bytes / 1024} KB)") }
                .onFailure { showStatus("Backup export failed: ${it.message}") }
        }
    }

    fun importBackupFromUri(uri: Uri, onBeforeRestore: () -> Unit = {}) {
        viewModelScope.launch {
            onBeforeRestore()
            app.backupManager.importFromUri(uri)
                .onSuccess {
                    closeSourceBrowser()
                    refreshUsbVolumes()
                    showStatus("Database restored from backup")
                }
                .onFailure { showStatus("Restore failed: ${it.message}") }
        }
    }

    fun exportBackupToSmb(source: MediaSourceEntity, remotePath: String) {
        viewModelScope.launch {
            app.backupManager.exportToSmb(source, remotePath)
                .onSuccess { path -> showStatus("Exported to //${source.host}/${source.shareName}/$path") }
                .onFailure { showStatus("SMB export failed: ${it.message}") }
        }
    }

    fun importBackupFromSmb(source: MediaSourceEntity, remotePath: String, onBeforeRestore: () -> Unit = {}) {
        viewModelScope.launch {
            onBeforeRestore()
            app.backupManager.importFromSmb(source, remotePath)
                .onSuccess {
                    closeSourceBrowser()
                    refreshUsbVolumes()
                    showStatus("Database restored from SMB")
                }
                .onFailure { showStatus("SMB restore failed: ${it.message}") }
        }
    }
}
