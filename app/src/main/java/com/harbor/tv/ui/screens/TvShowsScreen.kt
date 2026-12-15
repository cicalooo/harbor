package com.harbor.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.ShowSummary
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.db.ViewPreferenceEntity
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.MediaLibraryView
import com.harbor.tv.ui.components.PosterArtwork
import com.harbor.tv.ui.components.RatingBadgePill
import com.harbor.tv.ui.components.ViewModeSwitcherButton
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.gridEdgeProperties
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors

@Composable
fun TvShowsScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val shows by viewModel.shows.collectAsState()
    val settings by viewModel.settings.collectAsState()
    // A Home series card opens its show directly
    val openedFromHome = remember { viewModel.consumePendingShowKey() }
    var selectedShowKey by remember { mutableStateOf(openedFromHome) }
    var wasInShowDetail by remember { mutableStateOf(false) }
    var lastFocusedShowKey by remember { mutableStateOf(openedFromHome) }
    val showGridActions = rememberLibraryActionState()

    val showsGridState = rememberLazyGridState()
    val selectedShowFocusRequester = remember { FocusRequester() }
    val scrapeButtonFocusRequester = remember { FocusRequester() }

    val activeShow = remember(shows, selectedShowKey) {
        selectedShowKey?.let { key -> shows.firstOrNull { it.showKey == key } }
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
        BackHandler(enabled = !showDetailActions.hasActiveDialog) { selectedShowKey = null }
        ShowDetailView(
            show = activeShow,
            viewModel = viewModel,
            libraryActions = showDetailActions,
            onBack = { selectedShowKey = null },
            onPlay = onPlay,
            onAddToPlaylistRequest = onAddToPlaylistRequest,
        )
        return
    }

    val restoreTargetKey = lastFocusedShowKey?.takeIf { key -> shows.any { it.showKey == key } }
        ?: shows.firstOrNull()?.showKey

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "TV Shows (${shows.size})",
                style = MaterialTheme.typography.headlineMedium,
                color = HarborColors.TextPrimary,
            )
            OutlinedButton(
                onClick = { viewModel.scanAndScrapeAllLibraryFolders(com.harbor.tv.data.db.LibraryContentType.TV_SHOWS) },
                modifier = Modifier
                    .focusRequester(scrapeButtonFocusRequester)
                    .let { if (shows.isEmpty()) it.focusRequester(primaryFocusRequester) else it }
                    .containFocusEdges(blockUp = true, blockRight = true),
            ) {
                Text("Scrape Unmatched")
            }
        }

        if (shows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No scraped TV shows yet. Mark a TV folder in Files & Sources and scrape with TMDB, or play files directly in Files & Sources.",
                    style = MaterialTheme.typography.titleMedium,
                    color = HarborColors.TextSecondary,
                )
            }
        } else {
            LazyVerticalGrid(
                state = showsGridState,
                columns = GridCells.Fixed(5),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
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
                                    columns = 5,
                                    upTarget = scrapeButtonFocusRequester,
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 16.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier
                        .focusRequester(backButtonFocusRequester)
                        .containFocusEdges(blockUp = true),
                ) { Text("← Shows") }
                Text(
                    text = show.showTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = HarborColors.TextPrimary,
                )
            }
            ViewModeSwitcherButton(
                currentMode = viewMode,
                onSelectMode = { viewModel.updateViewMode(screenKey, it) },
                modifier = Modifier.containFocusEdges(blockUp = true, blockRight = true),
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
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
                onItemClick = { idx, _ -> onPlay(PlaybackRequest(seasonEpisodes, idx, resume = true)) },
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
