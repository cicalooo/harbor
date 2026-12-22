package com.harbor.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.ShowSummary
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.db.ViewPreferenceEntity
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.episodeRequest
import com.harbor.tv.ui.components.CastLine
import com.harbor.tv.ui.components.HeaderAction
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.LibraryFilter
import com.harbor.tv.ui.components.LibraryFilterDialog
import com.harbor.tv.ui.components.LibraryHeader
import com.harbor.tv.ui.components.MediaLibraryView
import com.harbor.tv.ui.components.PosterArtwork
import com.harbor.tv.ui.components.RatingBadgePill
import com.harbor.tv.ui.components.allGenres
import com.harbor.tv.ui.components.gridEdgeProperties
import com.harbor.tv.ui.components.icon
import com.harbor.tv.ui.components.parseNames
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors

@Composable
fun TvShowsScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
    onBackToSearch: () -> Unit = {},
) {
    val allShows by viewModel.shows.collectAsState()
    var filter by remember { mutableStateOf(LibraryFilter()) }
    var showFilterDialog by remember { mutableStateOf(false) }
    val genresByShow = remember(allShows) { allShows.associate { it.showKey to parseNames(it.genresJson) } }
    val availableGenres = remember(genresByShow) { allGenres(genresByShow.values) }
    val shows = remember(allShows, genresByShow, filter) {
        allShows.filter { filter.matches(it.watchedCount >= it.episodeCount, genresByShow[it.showKey].orEmpty(), itemYear = null) }
    }
    val settings by viewModel.settings.collectAsState()
    // A series card on Home or in Search opens its show directly
    val opened = remember { viewModel.consumePendingShow() }
    var selectedShowKey by remember { mutableStateOf(opened?.showKey) }
    var wasInShowDetail by remember { mutableStateOf(false) }
    var lastFocusedShowKey by remember { mutableStateOf(opened?.showKey) }
    val showGridActions = rememberLibraryActionState()

    val showsGridState = rememberLazyGridState()
    val selectedShowFocusRequester = remember { FocusRequester() }
    val headerFocusRequester = remember { FocusRequester() }

    // From all shows: finishing the last episode must not close a show under the Unwatched filter
    val activeShow = remember(allShows, selectedShowKey) {
        selectedShowKey?.let { key -> allShows.firstOrNull { it.showKey == key } }
    }
    LaunchedEffect(selectedShowKey, activeShow) {
        if (selectedShowKey != null && activeShow == null) {
            selectedShowKey = null
        }
    }
    LaunchedEffect(activeShow) {
        if (activeShow == null && wasInShowDetail) {
            if (shows.isNotEmpty()) {
                val idx = shows.indexOfFirst { it.showKey == lastFocusedShowKey }.takeIf { it >= 0 } ?: 0
                showsGridState.scrollToItem(idx)
                selectedShowFocusRequester.requestFocusWithRetry()
            } else {
                primaryFocusRequester.requestFocusWithRetry()
            }
        }
        wasInShowDetail = activeShow != null
    }

    if (activeShow != null) {
        val showDetailActions = rememberLibraryActionState()
        val closeShow = {
            if (opened?.fromSearch == true && opened.showKey == selectedShowKey) onBackToSearch() else selectedShowKey = null
        }
        BackHandler(enabled = !showDetailActions.hasActiveDialog, onBack = closeShow)
        ShowDetailView(
            show = activeShow,
            viewModel = viewModel,
            libraryActions = showDetailActions,
            onBack = closeShow,
            onPlay = onPlay,
            onAddToPlaylistRequest = onAddToPlaylistRequest,
        )
        return
    }

    val restoreTargetKey = lastFocusedShowKey?.takeIf { key -> shows.any { it.showKey == key } }
        ?: shows.firstOrNull()?.showKey

    val ambient = shows.firstOrNull { it.showKey == restoreTargetKey }?.backdropUrl
    LaunchedEffect(ambient) { if (ambient != null) viewModel.ambientArtwork.value = ambient }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LibraryHeader(
            title = "TV Shows",
            detail = filter.describe(shows.size),
            actionsFocusRequester = headerFocusRequester,
            hasContentBelow = shows.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 10.dp),
            actions = listOf(
                HeaderAction(
                    Icons.Default.FilterList, "Genre & filters", active = filter.isActive,
                    focusRequester = primaryFocusRequester.takeIf { shows.isEmpty() && filter.isActive },
                ) { showFilterDialog = true },
                HeaderAction(
                    Icons.Default.Sync, "Scan & scrape all folders",
                    focusRequester = primaryFocusRequester.takeIf { shows.isEmpty() && !filter.isActive },
                ) { viewModel.scanAndScrapeAllLibraryFolders() },
            ),
        )

        if (shows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (filter.isActive) "Nothing matches this filter"
                    else "No scraped TV shows yet. Mark a TV folder in Files & Sources and scrape with TMDB, or play files directly in Files & Sources.",
                    style = MaterialTheme.typography.titleMedium,
                    color = HarborColors.TextSecondary,
                )
            }
        } else {
            LazyVerticalGrid(
                state = showsGridState,
                columns = GridCells.Fixed(6),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(primaryFocusRequester)
                    .focusRestorer(selectedShowFocusRequester)
                    .focusGroup(),
            ) {
                itemsIndexed(shows, key = { _, it -> it.showKey }) { idx, show ->
                    var focused by remember { mutableStateOf(false) }
                    val isRestoreTarget = show.showKey == restoreTargetKey
                    Column(modifier = Modifier.zIndex(if (focused) 1f else 0f)) {
                        Card(
                            onClick = {
                                lastFocusedShowKey = show.showKey
                                selectedShowKey = show.showKey
                            },
                            onLongClick = {
                                lastFocusedShowKey = show.showKey
                                showGridActions.openShowMenu(show) {
                                    lastFocusedShowKey = show.showKey
                                    selectedShowKey = show.showKey
                                }
                            },
                            shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
                            scale = CardDefaults.scale(focusedScale = 1.035f),
                            border = CardDefaults.border(
                                focusedBorder = Border(BorderStroke(2.5.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                            ),
                            colors = CardDefaults.colors(containerColor = HarborColors.Surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .let { if (isRestoreTarget) it.focusRequester(selectedShowFocusRequester) else it }
                                .gridEdgeProperties(
                                    index = idx,
                                    totalCount = shows.size,
                                    columns = 6,
                                    upTarget = headerFocusRequester,
                                )
                                .onFocusChanged {
                                    focused = it.isFocused
                                    if (it.isFocused) lastFocusedShowKey = show.showKey
                                },
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                PosterArtwork(
                                    url = show.posterUrl.ifBlank { show.backdropUrl },
                                    title = show.showTitle,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = 0.78f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    val unwatched = (show.episodeCount - show.watchedCount).coerceAtLeast(0)
                                    Text(
                                        text = if (unwatched == 0) "Watched" else "$unwatched/${show.episodeCount}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (unwatched == 0) HarborColors.Success else HarborColors.Cyan,
                                    )
                                }
                                RatingBadgePill(
                                    tmdbRating = show.rating,
                                    userRating = show.userRating,
                                    displayMode = settings.ratingDisplayMode,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 8.dp, bottom = 8.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = show.showTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = HarborColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    if (showFilterDialog) {
        LibraryFilterDialog(
            filter = filter,
            genres = availableGenres,
            years = emptyList(),
            matchCount = shows.size,
            onChange = { filter = it },
            onDismiss = { showFilterDialog = false },
        )
    }

    LibraryActionHost(
        state = showGridActions,
        viewModel = viewModel,
        onPlay = onPlay,
        onAddToPlaylistRequest = onAddToPlaylistRequest,
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ShowDetailView(
    show: ShowSummary,
    viewModel: HarborViewModel,
    libraryActions: com.harbor.tv.ui.components.LibraryActionState,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
) {
    val screenKey = "show:${show.showKey}"
    val episodes by remember(show.showKey) { viewModel.observeShowEpisodes(show.showKey) }
        .collectAsState(initial = emptyList())
    val settings by viewModel.settings.collectAsState()
    val seasons = remember(episodes) {
        episodes.map { it.item.seasonNumber ?: 1 }.distinct().sorted()
    }
    var selectedSeason by remember(show.showKey) { mutableStateOf<Int?>(null) }
    val effectiveSeason = selectedSeason?.takeIf { it in seasons } ?: seasons.firstOrNull() ?: 1
    val seasonScreenKey = "show:${show.showKey}:s$effectiveSeason"

    val showPrefOrNull by remember(screenKey, settings.defaultTvEpisodesViewMode) {
        viewModel.observeViewPref(screenKey, settings.defaultTvEpisodesViewMode)
    }.collectAsState(initial = null)
    val seasonPrefOrNull by remember(seasonScreenKey, settings.defaultTvEpisodesViewMode) {
        viewModel.observeViewPref(seasonScreenKey, settings.defaultTvEpisodesViewMode)
    }.collectAsState(initial = null)
    val seasonPrefLoaded = seasonPrefOrNull != null
    val viewMode = ViewMode.fromId((showPrefOrNull ?: ViewPreferenceEntity(screenKey, viewMode = settings.defaultTvEpisodesViewMode.id)).viewMode)
    val seasonFocusIdx = seasonPrefOrNull?.lastFocusedIndex ?: 0

    val seasonEpisodes = remember(episodes, effectiveSeason) {
        episodes.filter { (it.item.seasonNumber ?: 1) == effectiveSeason }
    }

    val episodesFocusRequester = remember { FocusRequester() }
    val seasonsFocusRequester = remember { FocusRequester() }
    val backButtonFocusRequester = remember { FocusRequester() }

    var initialEpisodeFocusDone by remember(show.showKey) { mutableStateOf(false) }
    var focusRequestNonce by remember(show.showKey, effectiveSeason) { mutableIntStateOf(0) }
    LaunchedEffect(show.showKey, seasonPrefLoaded, seasonEpisodes.isNotEmpty()) {
        if (seasonPrefLoaded && seasonEpisodes.isNotEmpty() && !initialEpisodeFocusDone) {
            initialEpisodeFocusDone = true
            focusRequestNonce++
        }
    }

    LaunchedEffect(show.backdropUrl) { viewModel.ambientArtwork.value = show.backdropUrl }

    val headerFocusRequester = remember { FocusRequester() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LibraryHeader(
            title = show.showTitle,
            detail = "${seasons.size} season(s)  ·  ${episodes.size} episode(s)",
            actionsFocusRequester = headerFocusRequester,
            hasContentBelow = true,
            modifier = Modifier.padding(horizontal = 10.dp),
            back = HeaderAction(
                Icons.AutoMirrored.Filled.ArrowBack, "Back to TV Shows",
                focusRequester = backButtonFocusRequester,
                onClick = onBack,
            ),
            actions = listOf(
                HeaderAction(viewMode.icon, "View: ${viewMode.label}") {
                    viewModel.updateViewMode(screenKey, ViewMode.entries[(viewMode.ordinal + 1) % ViewMode.entries.size])
                },
            ),
        )

        CastLine(
            castJson = remember(episodes) { episodes.firstNotNullOfOrNull { e -> e.metadata?.castJson?.takeIf { it != "[]" } } },
            modifier = Modifier.padding(horizontal = 10.dp),
        )

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(seasonsFocusRequester)
                .focusRestorer()
                .focusGroup(),
        ) {
            itemsIndexed(seasons, key = { _, s -> s }) { idx, season ->
                FilterChip(
                    selected = effectiveSeason == season,
                    onClick = { selectedSeason = season },
                    modifier = Modifier.focusProperties {
                        if (idx == seasons.lastIndex) right = FocusRequester.Cancel
                        if (seasonEpisodes.isEmpty()) down = FocusRequester.Cancel
                    },
                ) {
                    Text("Season $season")
                }
            }
        }

        key(show.showKey, effectiveSeason) {
            MediaLibraryView(
                items = seasonEpisodes,
                viewMode = viewMode,
                initialFocusIndex = seasonFocusIdx,
                onFocusIndexChanged = { if (seasonPrefLoaded) viewModel.updateFocusIndex(seasonScreenKey, it) },
                onItemClick = { _, item -> episodeRequest(episodes, item, resume = true)?.let(onPlay) },
                onItemLongClick = { libraryActions.openMediaMenu(it, seasonEpisodes) },
                ratingDisplayMode = settings.ratingDisplayMode,
                targetFocusIndex = seasonFocusIdx,
                targetItemFocusRequester = episodesFocusRequester,
                focusRequestNonce = focusRequestNonce,
                upFocusTarget = if (seasons.isNotEmpty()) seasonsFocusRequester else backButtonFocusRequester,
                modifier = Modifier.weight(1f),
            )
        }
    }

    LibraryActionHost(
        state = libraryActions,
        viewModel = viewModel,
        onPlay = onPlay,
        onAddToPlaylistRequest = onAddToPlaylistRequest,
    )
}
