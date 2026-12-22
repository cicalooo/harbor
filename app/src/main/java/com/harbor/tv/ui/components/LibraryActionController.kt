package com.harbor.tv.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistRemove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.ShowSummary
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.metadata.FilenameParser
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.TmdbRatingTarget
import kotlinx.coroutines.launch

sealed interface RescrapeTarget {
    data class Movie(val item: MediaItemWithDetails) : RescrapeTarget
    data class Show(val show: ShowSummary) : RescrapeTarget
    data class Episode(val item: MediaItemWithDetails) : RescrapeTarget
}

sealed interface RenameTarget {
    data class Movie(val item: MediaItemWithDetails) : RenameTarget
    data class Show(val show: ShowSummary) : RenameTarget
    data class Episode(val item: MediaItemWithDetails) : RenameTarget
    data class SmbFile(val source: MediaSourceEntity, val item: MediaItemWithDetails) : RenameTarget
}

sealed interface RemoveConfirmTarget {
    data class LibraryItem(val item: MediaItemWithDetails) : RemoveConfirmTarget
    data class LibraryShow(val show: ShowSummary) : RemoveConfirmTarget
    data class SmbFile(val source: MediaSourceEntity, val item: MediaItemWithDetails) : RemoveConfirmTarget
}

data class MediaMenuContext(
    val item: MediaItemWithDetails,
    val queue: List<MediaItemWithDetails>,
    val customPlaylistId: String? = null,
    val smbSource: MediaSourceEntity? = null,
    val inContinueWatching: Boolean = false,
    val onPlayOverride: ((Boolean) -> Unit)? = null,
)

data class ShowMenuContext(
    val show: ShowSummary,
    val onOpenShow: () -> Unit,
)

@Stable
class LibraryActionState {
    var mediaMenuContext by mutableStateOf<MediaMenuContext?>(null)
    var showMenuContext by mutableStateOf<ShowMenuContext?>(null)
    var detailContext by mutableStateOf<MediaMenuContext?>(null)
    var rescrapeTarget by mutableStateOf<RescrapeTarget?>(null)
    var renameTarget by mutableStateOf<RenameTarget?>(null)
    var ratingTarget by mutableStateOf<TmdbRatingTarget?>(null)
    var removeTarget by mutableStateOf<RemoveConfirmTarget?>(null)

    val hasActiveDialog: Boolean
        get() = mediaMenuContext != null ||
            showMenuContext != null ||
            detailContext != null ||
            rescrapeTarget != null ||
            renameTarget != null ||
            ratingTarget != null ||
            removeTarget != null

    fun openDetails(
        item: MediaItemWithDetails,
        queue: List<MediaItemWithDetails>,
        customPlaylistId: String? = null,
        smbSource: MediaSourceEntity? = null,
        onPlayOverride: ((Boolean) -> Unit)? = null,
    ) {
        detailContext = MediaMenuContext(
            item = item,
            queue = queue,
            customPlaylistId = customPlaylistId,
            smbSource = smbSource,
            onPlayOverride = onPlayOverride,
        )
    }

    fun openMediaMenu(
        item: MediaItemWithDetails,
        queue: List<MediaItemWithDetails>,
        customPlaylistId: String? = null,
        smbSource: MediaSourceEntity? = null,
        inContinueWatching: Boolean = false,
        onPlayOverride: ((Boolean) -> Unit)? = null,
    ) {
        mediaMenuContext = MediaMenuContext(
            item = item,
            queue = queue,
            customPlaylistId = customPlaylistId,
            smbSource = smbSource,
            inContinueWatching = inContinueWatching,
            onPlayOverride = onPlayOverride,
        )
    }

    fun openShowMenu(show: ShowSummary, onOpenShow: () -> Unit) {
        showMenuContext = ShowMenuContext(show = show, onOpenShow = onOpenShow)
    }
}

@Composable
fun rememberLibraryActionState(): LibraryActionState = remember { LibraryActionState() }

@Composable
fun LibraryActionHost(
    state: LibraryActionState,
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsState()
    val isSignedIn = settings.tmdbSessionId.isNotBlank()

    fun triggerPlay(ctx: MediaMenuContext, resume: Boolean) {
        val override = ctx.onPlayOverride
        if (override != null) {
            override(resume)
        } else {
            scope.launch {
                onPlay(viewModel.buildContextualPlaybackRequest(ctx.item, fallbackQueue = ctx.queue, resume = resume))
            }
        }
    }

    fun openRescrapeFor(item: MediaItemWithDetails) {
        state.rescrapeTarget = if (item.item.mediaType == MediaKind.EPISODE) {
            RescrapeTarget.Episode(item)
        } else {
            RescrapeTarget.Movie(item)
        }
    }

    fun openRateFor(item: MediaItemWithDetails) {
        state.ratingTarget = if (item.item.mediaType == MediaKind.EPISODE) {
            TmdbRatingTarget.Episode(item)
        } else {
            TmdbRatingTarget.Movie(item)
        }
    }

    // 1. Media Item Hold Action Menu (Movie / Episode / Playlist / File Browser Item)
    state.mediaMenuContext?.let { ctx ->
        val item = ctx.item
        val isEpisode = item.item.mediaType == MediaKind.EPISODE
        val isScraped = item.metadata != null
        val isSmbFile = ctx.smbSource?.type == SourceType.SMB
        val isFileBrowserMode = ctx.smbSource != null || !isScraped

        val actions = buildList {
            add(
                HoldMenuAction(
                    id = "play",
                    label = if (item.hasResume) "Resume Playback" else "Play",
                    icon = Icons.Default.PlayArrow,
                    onClick = { triggerPlay(ctx, item.hasResume) },
                ),
            )
            add(
                HoldMenuAction(
                    id = "details",
                    label = "Details",
                    icon = Icons.Default.Info,
                    onClick = { state.detailContext = ctx },
                ),
            )
            add(
                HoldMenuAction(
                    id = "watched",
                    label = if (item.isWatched) "Mark Unwatched" else "Mark Watched",
                    icon = Icons.Default.CheckCircle,
                    onClick = { viewModel.toggleWatched(item) },
                ),
            )
            if (ctx.inContinueWatching) {
                add(
                    HoldMenuAction(
                        id = "remove_from_continue_watching",
                        label = "Remove from Continue Watching",
                        icon = Icons.Default.PlaylistRemove,
                        onClick = { viewModel.removeFromContinueWatching(item.item) },
                    ),
                )
            }
            if (ctx.customPlaylistId != null) {
                add(
                    HoldMenuAction(
                        id = "remove_from_playlist",
                        label = "Remove from Playlist",
                        icon = Icons.Default.PlaylistRemove,
                        onClick = { viewModel.removeFromPlaylist(ctx.customPlaylistId, item.item.fingerprint) },
                    ),
                )
            } else {
                add(
                    HoldMenuAction(
                        id = "add_to_playlist",
                        label = "Add to Playlist",
                        icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                        onClick = { onAddToPlaylistRequest(item) },
                    ),
                )
            }
            if (isScraped) {
                add(
                    HoldMenuAction(
                        id = "rate",
                        label = if (item.myRating != null) "Update TMDB Rating" else "Rate on TMDB",
                        subtitle = if (isEpisode) "Rates this episode on TMDB" else "Rates this movie on TMDB",
                        badge = item.myRating?.let { "★ $it" },
                        icon = Icons.Default.Star,
                        onClick = { openRateFor(item) },
                    ),
                )
                if (isEpisode) {
                    add(
                        HoldMenuAction(
                            id = "rate_show",
                            label = "Rate Series on TMDB",
                            subtitle = item.effectiveShowTitle,
                            badge = item.metadata?.showUserRating?.let { "★ $it" },
                            icon = Icons.Default.Star,
                            onClick = {
                                state.ratingTarget = TmdbRatingTarget.Show(
                                    showKey = item.item.showKey,
                                    showTitle = item.effectiveShowTitle,
                                    tmdbShowId = item.metadata?.tmdbShowId ?: 0,
                                    releaseYear = item.displayYear,
                                    currentUserRating = item.metadata?.showUserRating,
                                    tmdbRating = item.metadata?.showRating ?: item.tmdbRating,
                                )
                            },
                        ),
                    )
                }
            }
            add(
                HoldMenuAction(
                    id = "rescrape",
                    label = if (isScraped) "Rescrape (Match Title...)" else "Scrape / Match on TMDB",
                    subtitle = "Search TMDB to pick the exact movie or show",
                    icon = Icons.Default.Search,
                    onClick = { openRescrapeFor(item) },
                ),
            )
            if (isScraped && !isSmbFile) {
                add(
                    HoldMenuAction(
                        id = "rename_library",
                        label = if (isEpisode) "Rename Episode" else "Rename Title",
                        subtitle = if (item.metadata?.isTitleLocked == true) "Custom name locked against rescrapes" else "Locks name against future rescrapes",
                        icon = Icons.Default.Edit,
                        onClick = {
                            state.renameTarget = if (isEpisode) RenameTarget.Episode(item) else RenameTarget.Movie(item)
                        },
                    ),
                )
            }
            if (isSmbFile && ctx.smbSource != null) {
                add(
                    HoldMenuAction(
                        id = "rename_smb",
                        label = "Rename File on SMB",
                        subtitle = item.item.relativePath.substringAfterLast('/'),
                        icon = Icons.Default.Edit,
                        onClick = { state.renameTarget = RenameTarget.SmbFile(ctx.smbSource, item) },
                    ),
                )
                add(
                    HoldMenuAction(
                        id = "delete_smb",
                        label = "Delete File from SMB",
                        subtitle = "Permanently deletes from network share",
                        icon = Icons.Default.Delete,
                        destructive = true,
                        onClick = { state.removeTarget = RemoveConfirmTarget.SmbFile(ctx.smbSource, item) },
                    ),
                )
            }
            if (isScraped && !isFileBrowserMode) {
                add(
                    HoldMenuAction(
                        id = "remove_library",
                        label = "Remove from Library",
                        subtitle = "Hides from library & excludes from future scans",
                        icon = Icons.Default.VisibilityOff,
                        destructive = true,
                        onClick = { state.removeTarget = RemoveConfirmTarget.LibraryItem(item) },
                    ),
                )
            }
        }

        val subtitle = buildString {
            if (isEpisode) {
                append(item.effectiveShowTitle)
                if (item.item.seasonNumber != null && item.item.episodeNumber != null) {
                    append(" • S${item.item.seasonNumber}E${item.item.episodeNumber}")
                }
            } else {
                item.displayYear?.let { append(it) }
                if (item.item.resolution.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(item.item.resolution)
                }
            }
        }.ifBlank { null }

        HoldActionMenuDialog(
            title = item.displayTitle,
            subtitle = subtitle,
            actions = actions,
            onDismiss = { state.mediaMenuContext = null },
        )
    }

    // 2. TV Show Card Hold Action Menu
    state.showMenuContext?.let { ctx ->
        val show = ctx.show
        val allWatched = show.episodeCount > 0 && show.watchedCount >= show.episodeCount
        val actions = listOf(
            HoldMenuAction(
                id = "open_show",
                label = "Open Show",
                icon = Icons.Default.FolderOpen,
                onClick = ctx.onOpenShow,
            ),
            HoldMenuAction(
                id = "mark_show_watched",
                label = if (allWatched) "Mark Show Unwatched" else "Mark Show Watched",
                subtitle = "${show.watchedCount} / ${show.episodeCount} episode(s) watched",
                icon = Icons.Default.CheckCircle,
                onClick = { viewModel.markShowWatched(show.showKey, !allWatched) },
            ),
            HoldMenuAction(
                id = "rate_show",
                label = if (show.userRating != null) "Update TMDB Rating" else "Rate Show on TMDB",
                badge = show.userRating?.let { "★ $it" },
                icon = Icons.Default.Star,
                onClick = {
                    state.ratingTarget = TmdbRatingTarget.Show(
                        showKey = show.showKey,
                        showTitle = show.showTitle,
                        tmdbShowId = show.tmdbShowId,
                        releaseYear = show.releaseYear,
                        currentUserRating = show.userRating,
                        tmdbRating = show.rating,
                    )
                },
            ),
            HoldMenuAction(
                id = "rescrape_show",
                label = "Rescrape Show (Match Series...)",
                subtitle = "Search TMDB & remap all ${show.episodeCount} episode(s)",
                icon = Icons.Default.Search,
                onClick = { state.rescrapeTarget = RescrapeTarget.Show(show) },
            ),
            HoldMenuAction(
                id = "rename_show",
                label = "Rename Show",
                subtitle = if (show.isTitleLocked) "Custom name locked against rescrapes" else "Locks show name against future rescrapes",
                icon = Icons.Default.Edit,
                onClick = { state.renameTarget = RenameTarget.Show(show) },
            ),
            HoldMenuAction(
                id = "remove_show",
                label = "Remove Show from Library",
                subtitle = "Removes & excludes ${show.episodeCount} episode(s) from scans",
                icon = Icons.Default.VisibilityOff,
                destructive = true,
                onClick = { state.removeTarget = RemoveConfirmTarget.LibraryShow(show) },
            ),
        )

        HoldActionMenuDialog(
            title = show.showTitle,
            subtitle = "${show.episodeCount} episode(s)" + (show.releaseYear?.let { " • $it" } ?: ""),
            actions = actions,
            onDismiss = { state.showMenuContext = null },
        )
    }

    // 3. Media Detail Dialog (opened via regular OK click or "Details" action)
    state.detailContext?.let { ctx ->
        val liveItem by remember(ctx.item.item.fingerprint) {
            viewModel.observeMediaItem(ctx.item.item.fingerprint)
        }.collectAsState(initial = ctx.item)
        val displayedItem = liveItem ?: ctx.item
        MediaDetailDialog(
            item = displayedItem,
            onPlay = { resume ->
                state.detailContext = null
                triggerPlay(ctx.copy(item = displayedItem), resume)
            },
            onToggleWatched = { viewModel.toggleWatched(displayedItem) },
            onAddToPlaylist = {
                state.detailContext = null
                onAddToPlaylistRequest(displayedItem)
            },
            onRescrape = {
                state.detailContext = null
                openRescrapeFor(displayedItem)
            },
            onRate = if (displayedItem.metadata != null) {
                {
                    state.detailContext = null
                    openRateFor(displayedItem)
                }
            } else {
                null
            },
            onDismiss = { state.detailContext = null },
        )
    }

    // 4. Interactive Close-Match Rescrape Dialog
    state.rescrapeTarget?.let { target ->
        when (target) {
            is RescrapeTarget.Movie -> {
                val parsed = remember(target.item.item.fingerprint) { FilenameParser.parse(target.item.item.title) }
                val initialQ = target.item.item.parsedTitle.ifBlank { parsed.title }.ifBlank { target.item.displayTitle }
                RescrapeMatchDialog(
                    initialQuery = initialQ,
                    initialMediaType = "movie",
                    allowMediaTypeToggle = true,
                    showScopeToggle = false,
                    onSearch = { q, type -> viewModel.searchTmdbCandidates(q, type) },
                    onSelectCandidate = { cand, _ ->
                        if (cand.mediaType == "tv") {
                            viewModel.applyRescrapeEpisode(target.item, cand, applyToWholeShow = false)
                        } else {
                            viewModel.applyRescrapeMovie(target.item, cand)
                        }
                    },
                    onDismiss = { state.rescrapeTarget = null },
                )
            }
            is RescrapeTarget.Show -> {
                RescrapeMatchDialog(
                    initialQuery = target.show.showTitle,
                    initialMediaType = "tv",
                    allowMediaTypeToggle = false,
                    showScopeToggle = false,
                    onSearch = { q, _ -> viewModel.searchTmdbCandidates(q, "tv") },
                    onSelectCandidate = { cand, _ -> viewModel.applyRescrapeShow(target.show.showKey, cand) },
                    onDismiss = { state.rescrapeTarget = null },
                )
            }
            is RescrapeTarget.Episode -> {
                RescrapeMatchDialog(
                    initialQuery = target.item.effectiveShowTitle,
                    initialMediaType = "tv",
                    allowMediaTypeToggle = true,
                    showScopeToggle = target.item.item.showKey.isNotBlank(),
                    onSearch = { q, type -> viewModel.searchTmdbCandidates(q, type) },
                    onSelectCandidate = { cand, wholeShow ->
                        if (cand.mediaType == "movie") {
                            viewModel.applyRescrapeMovie(target.item, cand)
                        } else {
                            viewModel.applyRescrapeEpisode(target.item, cand, applyToWholeShow = wholeShow)
                        }
                    },
                    onDismiss = { state.rescrapeTarget = null },
                )
            }
        }
    }

    // 5. Rename Dialog (Library title w/ backend lock, or SMB file stem w/ extension lock)
    state.renameTarget?.let { target ->
        when (target) {
            is RenameTarget.Movie -> {
                RenameItemDialog(
                    title = "Rename Movie",
                    subtitle = "Custom names stay locked if you rescrape later.",
                    initialValue = target.item.displayTitle,
                    isTitleLocked = target.item.metadata?.isTitleLocked == true,
                    onSave = { newName -> viewModel.renameMovie(target.item, newName) },
                    onResetToScraped = { viewModel.resetMovieTitle(target.item) },
                    onDismiss = { state.renameTarget = null },
                )
            }
            is RenameTarget.Show -> {
                RenameItemDialog(
                    title = "Rename TV Show",
                    subtitle = "Custom show names stay locked across rescrapes.",
                    initialValue = target.show.showTitle,
                    isTitleLocked = target.show.isTitleLocked,
                    onSave = { newName -> viewModel.renameShow(target.show.showKey, newName) },
                    onResetToScraped = { viewModel.resetShowTitle(target.show.showKey) },
                    onDismiss = { state.renameTarget = null },
                )
            }
            is RenameTarget.Episode -> {
                RenameItemDialog(
                    title = "Rename Episode",
                    subtitle = "Custom episode names stay locked across rescrapes.",
                    initialValue = target.item.displayTitle,
                    isTitleLocked = target.item.metadata?.isTitleLocked == true,
                    onSave = { newName -> viewModel.renameEpisode(target.item, newName) },
                    onResetToScraped = { viewModel.resetEpisodeTitle(target.item) },
                    onDismiss = { state.renameTarget = null },
                )
            }
            is RenameTarget.SmbFile -> {
                val leaf = target.item.item.relativePath.substringAfterLast('/')
                val dotIdx = leaf.lastIndexOf('.')
                val stem = if (dotIdx > 0) leaf.substring(0, dotIdx) else leaf
                val ext = if (dotIdx > 0) leaf.substring(dotIdx) else ""
                RenameItemDialog(
                    title = "Rename File on SMB",
                    subtitle = "//${target.source.host}/${target.source.shareName}/${target.item.item.relativePath}",
                    initialValue = stem,
                    lockedSuffix = ext,
                    onSave = { newStem ->
                        val fullName = if (ext.isNotBlank()) "$newStem$ext" else newStem
                        viewModel.renameSmbFile(target.source, target.item, fullName)
                    },
                    onDismiss = { state.renameTarget = null },
                )
            }
        }
    }

    // 6. TMDB Account Rating Dialog (with inline QR sign-in when needed)
    state.ratingTarget?.let { target ->
        val (title, tmdbScore, initialUserRating) = when (target) {
            is TmdbRatingTarget.Movie -> Triple(target.item.displayTitle, target.item.tmdbRating, target.item.myRating)
            is TmdbRatingTarget.Show -> Triple(target.showTitle, target.tmdbRating, target.currentUserRating)
            is TmdbRatingTarget.Episode -> Triple(
                "${target.item.effectiveShowTitle} • ${target.item.displayTitle}",
                target.item.tmdbRating,
                target.item.myRating,
            )
        }
        TmdbRatingDialog(
            title = title,
            tmdbScore = tmdbScore,
            initialUserRating = initialUserRating,
            isSignedIn = isSignedIn,
            viewModel = viewModel,
            onLoadLiveRating = { viewModel.loadCurrentTmdbRating(target) },
            onSubmitRating = { value -> viewModel.submitTmdbRating(target, value) },
            onRemoveRating = { viewModel.removeTmdbRating(target) },
            onDismiss = { state.ratingTarget = null },
        )
    }

    // 7. Destructive / Removal Confirmations
    state.removeTarget?.let { target ->
        when (target) {
            is RemoveConfirmTarget.LibraryItem -> {
                ConfirmActionDialog(
                    title = "Remove from Library?",
                    message = "\"${target.item.displayTitle}\" will be removed from Harbor's library and skipped on future scans (the file on your server/drive is NOT deleted). You can restore it in Settings -> Library.",
                    confirmLabel = "Remove",
                    destructive = true,
                    defaultFocusCancel = false,
                    onConfirm = { viewModel.removeItemFromLibrary(target.item) },
                    onDismiss = { state.removeTarget = null },
                )
            }
            is RemoveConfirmTarget.LibraryShow -> {
                ConfirmActionDialog(
                    title = "Remove Show from Library?",
                    message = "\"${target.show.showTitle}\" (${target.show.episodeCount} episode(s)) will be removed from Harbor's library and excluded from future scans (files on your server/drive are NOT deleted).",
                    confirmLabel = "Remove Show",
                    destructive = true,
                    defaultFocusCancel = false,
                    onConfirm = { viewModel.removeShowFromLibrary(target.show) },
                    onDismiss = { state.removeTarget = null },
                )
            }
            is RemoveConfirmTarget.SmbFile -> {
                ConfirmActionDialog(
                    title = "Permanently Delete SMB File?",
                    message = "This will permanently delete \"${target.item.item.relativePath}\" from //${target.source.host}/${target.source.shareName}. This cannot be undone.",
                    confirmLabel = "Delete File",
                    destructive = true,
                    defaultFocusCancel = true,
                    onConfirm = { viewModel.deleteSmbFile(target.source, target.item) },
                    onDismiss = { state.removeTarget = null },
                )
            }
        }
    }
}
