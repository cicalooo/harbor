package com.harbor.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.SortOrder
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.db.ViewPreferenceEntity
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.components.HarborTextField
import com.harbor.tv.ui.components.HeaderAction
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.LibraryFilter
import com.harbor.tv.ui.components.LibraryFilterDialog
import com.harbor.tv.ui.components.LibraryHeader
import com.harbor.tv.ui.components.MediaLibraryView
import com.harbor.tv.ui.components.allGenres
import com.harbor.tv.ui.components.icon
import com.harbor.tv.ui.components.parseNames
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors

@Composable
fun MoviesScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val screenKey = "movies"
    val allMovies by viewModel.movies.collectAsState()
    val searchQuery by viewModel.moviesSearchQuery.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val prefOrNull by remember(screenKey, settings.defaultMoviesViewMode) {
        viewModel.observeViewPref(screenKey, settings.defaultMoviesViewMode)
    }.collectAsState(initial = null)
    val prefLoaded = prefOrNull != null
    val pref = prefOrNull ?: ViewPreferenceEntity(screenKey, viewMode = settings.defaultMoviesViewMode.id)

    var filter by remember { mutableStateOf(LibraryFilter()) }
    var showFilterDialog by remember { mutableStateOf(false) }
    val libraryActions = rememberLibraryActionState()
    var showSearchDialog by remember { mutableStateOf(false) }

    val headerFocusRequester = remember { FocusRequester() }
    val libraryFocusRequester = primaryFocusRequester

    val genresByFingerprint = remember(allMovies) {
        allMovies.associate { it.item.fingerprint to parseNames(it.metadata?.genresJson) }
    }
    val availableGenres = remember(genresByFingerprint) { allGenres(genresByFingerprint.values) }

    val availableYears = remember(allMovies) {
        allMovies.mapNotNull { it.displayYear }.distinct().sortedDescending()
    }

    val viewMode = ViewMode.fromId(pref.viewMode)
    val sortOrder = SortOrder.fromId(pref.sortOrder)

    val filtered = remember(allMovies, genresByFingerprint, filter, sortOrder) {
        allMovies
            .filter {
                filter.matches(
                    it.isWatched, genresByFingerprint[it.item.fingerprint].orEmpty(), it.displayYear,
                    it.item.resolution, it.item.hdrFormat,
                )
            }
            .let { list ->
                when (sortOrder) {
                    SortOrder.TITLE_ASC -> list.sortedBy { it.displayTitle.lowercase() }
                    SortOrder.DATE_ADDED_DESC -> list.sortedByDescending { it.item.dateAddedEpoch }
                    SortOrder.YEAR_DESC -> list.sortedByDescending { it.displayYear ?: 0 }
                    SortOrder.RATING_DESC -> list.sortedByDescending { it.metadata?.rating ?: 0f }
                    // Unknown lengths go last
                    SortOrder.LENGTH_ASC -> list.sortedBy { it.effectiveDurationMs.takeIf { ms -> ms > 0L } ?: Long.MAX_VALUE }
                    SortOrder.LAST_WATCHED_DESC -> list.sortedByDescending { it.playbackState?.lastPlayedEpoch ?: 0L }
                }
            }
    }

    var initialFocusApplied by remember { mutableStateOf(false) }
    var focusRequestNonce by remember { mutableStateOf(0) }
    LaunchedEffect(prefLoaded, filtered.isNotEmpty()) {
        if (prefLoaded && filtered.isNotEmpty() && !initialFocusApplied) {
            initialFocusApplied = true
            focusRequestNonce++
        }
    }

    val ambient = (filtered.getOrNull(pref.lastFocusedIndex) ?: filtered.firstOrNull())?.effectiveBackdropUrl
    LaunchedEffect(prefLoaded, ambient) {
        if (prefLoaded && ambient != null) viewModel.ambientArtwork.value = ambient
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val narrowed = filter.isActive || searchQuery.isNotBlank()
        LibraryHeader(
            title = "Movies",
            detail = filter.describe(filtered.size, searchQuery),
            actionsFocusRequester = headerFocusRequester,
            hasContentBelow = filtered.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 10.dp),
            actions = listOf(
                HeaderAction(
                    Icons.Default.Search, "Search", active = searchQuery.isNotBlank(),
                    // With nothing to show, the highlight goes where the user can change that
                    focusRequester = libraryFocusRequester.takeIf { filtered.isEmpty() && searchQuery.isNotBlank() },
                ) { showSearchDialog = true },
                HeaderAction(
                    Icons.Default.FilterList, "Genre & filters", active = filter.isActive,
                    focusRequester = libraryFocusRequester.takeIf { filtered.isEmpty() && filter.isActive && searchQuery.isBlank() },
                ) { showFilterDialog = true },
                HeaderAction(Icons.AutoMirrored.Filled.Sort, "Sort: ${sortOrder.label}") {
                    viewModel.updateSortOrder(screenKey, SortOrder.entries[(sortOrder.ordinal + 1) % SortOrder.entries.size])
                },
                HeaderAction(viewMode.icon, "View: ${viewMode.label}") {
                    viewModel.updateViewMode(screenKey, ViewMode.entries[(viewMode.ordinal + 1) % ViewMode.entries.size])
                },
                HeaderAction(
                    Icons.Default.Sync, "Scan & scrape all folders",
                    focusRequester = libraryFocusRequester.takeIf { filtered.isEmpty() && !narrowed },
                ) { viewModel.scanAndScrapeAllLibraryFolders() },
            ),
        )

        MediaLibraryView(
            items = filtered,
            viewMode = viewMode,
            initialFocusIndex = pref.lastFocusedIndex,
            onFocusIndexChanged = { if (prefLoaded) viewModel.updateFocusIndex(screenKey, it) },
            onItemClick = { _, item -> libraryActions.openDetails(item, filtered) },
            onItemLongClick = { item -> libraryActions.openMediaMenu(item, filtered) },
            ratingDisplayMode = settings.ratingDisplayMode,
            targetFocusIndex = pref.lastFocusedIndex,
            targetItemFocusRequester = if (filtered.isNotEmpty()) libraryFocusRequester else null,
            focusRequestNonce = focusRequestNonce,
            upFocusTarget = headerFocusRequester,
            emptyText = if (narrowed) "Nothing matches this search or filter" else "No items here yet",
            modifier = Modifier.weight(1f),
        )
    }

    if (showFilterDialog) {
        LibraryFilterDialog(
            filter = filter,
            genres = availableGenres,
            years = availableYears,
            showPicture = true,
            matchCount = filtered.size,
            onChange = { filter = it },
            onDismiss = { showFilterDialog = false },
        )
    }

    if (showSearchDialog) {
        MovieSearchDialog(
            initialQuery = searchQuery,
            onApply = { q ->
                viewModel.moviesSearchQuery.value = q
                showSearchDialog = false
            },
            onClear = {
                viewModel.moviesSearchQuery.value = ""
                showSearchDialog = false
            },
            onDismiss = { showSearchDialog = false },
        )
    }

    LibraryActionHost(
        state = libraryActions,
        viewModel = viewModel,
        onPlay = onPlay,
        onAddToPlaylistRequest = onAddToPlaylistRequest,
    )
}

@Composable
private fun MovieSearchDialog(
    initialQuery: String,
    onApply: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 420.dp, max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Search Movies", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            HarborTextField(
                value = query,
                onValueChange = { query = it },
                label = "Title, codec, or HDR tag",
                modifier = Modifier.focusRequester(firstFocus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { onApply(query.trim()) }) { Text("Apply") }
                OutlinedButton(onClick = onClear) { Text("Clear") }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}
