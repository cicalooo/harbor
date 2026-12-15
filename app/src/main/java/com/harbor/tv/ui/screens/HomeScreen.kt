package com.harbor.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.ShowSummary
import com.harbor.tv.data.settings.HomeHeroStyle
import com.harbor.tv.data.settings.HomeRowCardStyle
import com.harbor.tv.data.settings.RatingDisplayMode
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.HomeRecentEntry
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.components.HdrAndCodecBadges
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.PosterArtwork
import com.harbor.tv.ui.components.RatingBadgePill
import com.harbor.tv.ui.components.TechBadge
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.formatDuration
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onNavigateSources: () -> Unit,
    onNavigateSettings: () -> Unit = {},
    onNavigateTvShows: () -> Unit = {},
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val resumeItem by viewModel.resumeLastWatched.collectAsState()
    val continueWatching by viewModel.continueWatching.collectAsState()
    val recentlyAdded by viewModel.recentlyAdded.collectAsState()
    val pinnedPlaylists by viewModel.pinnedPlaylists.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val scope = rememberCoroutineScope()

    val libraryActions = rememberLibraryActionState()
    val hasAnyMedia = resumeItem != null || continueWatching.isNotEmpty() || recentlyAdded.isNotEmpty()
    val rowWide = settings.homeRowCardStyle == HomeRowCardStyle.WIDE

    val recentMovies = remember(recentlyAdded) {
        recentlyAdded.filterIsInstance<HomeRecentEntry.Movie>().map { it.item }
    }
    val openSeries = { show: ShowSummary ->
        viewModel.requestOpenShow(show.showKey)
        onNavigateTvShows()
    }
    // Episodes never become the hero: their stills spoil
    val hero = if (hasAnyMedia) (resumeItem ?: recentMovies.firstOrNull()) else null
    val showHero = hero != null && settings.homeHeroStyle != HomeHeroStyle.HIDDEN
    val showContinue = hasAnyMedia && settings.homeShowContinueWatching && continueWatching.isNotEmpty()
    val showRecent = hasAnyMedia && settings.homeShowRecentlyAdded && recentlyAdded.isNotEmpty()
    val showPinnedSection = hasAnyMedia && settings.homeShowPinnedPlaylists && pinnedPlaylists.isNotEmpty()

    LazyColumn(
        contentPadding = PaddingValues(vertical = 14.dp, horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (!hasAnyMedia) {
            item {
                EmptyLibraryWelcomeCard(
                    onNavigateSources = onNavigateSources,
                    primaryFocusRequester = primaryFocusRequester,
                )
            }
        } else {
            if (showHero && hero != null) {
                item {
                    HeroCard(
                        item = hero,
                        isResume = resumeItem != null,
                        compact = settings.homeHeroStyle == HomeHeroStyle.COMPACT,
                        showBadges = settings.homeShowHeroBadges,
                        isLastSection = !showContinue && !showRecent && !showPinnedSection,
                        primaryFocusRequester = primaryFocusRequester,
                        onPlay = {
                            scope.launch {
                                onPlay(viewModel.buildContextualPlaybackRequest(hero, fallbackQueue = recentMovies, resume = true))
                            }
                        },
                        onDetails = { libraryActions.openDetails(hero, recentMovies) },
                    )
                }
            }

            if (showContinue) {
                item {
                    HorizontalMediaRow(
                        title = "Continue Watching",
                        items = continueWatching,
                        wideCards = true,
                        ratingDisplayMode = settings.ratingDisplayMode,
                        isFirstSection = !showHero,
                        isLastSection = !showRecent && !showPinnedSection,
                        firstItemFocusRequester = if (!showHero) primaryFocusRequester else null,
                        onItemClick = { idx, _ -> onPlay(PlaybackRequest(continueWatching, idx, resume = true)) },
                        onItemLongClick = { libraryActions.openMediaMenu(it, continueWatching) },
                    )
                }
            }

            if (showRecent) {
                item {
                    HorizontalCardRow(
                        title = "Recently Added",
                        items = recentlyAdded,
                        itemKey = { entry ->
                            when (entry) {
                                is HomeRecentEntry.Movie -> entry.item.item.fingerprint
                                is HomeRecentEntry.Series -> "show:${entry.show.showKey}"
                            }
                        },
                        wideCards = rowWide,
                        isFirstSection = !showHero && !showContinue,
                        isLastSection = !showPinnedSection,
                        firstItemFocusRequester = if (!showHero && !showContinue) primaryFocusRequester else null,
                        onItemClick = { _, entry ->
                            when (entry) {
                                is HomeRecentEntry.Series -> openSeries(entry.show)
                                is HomeRecentEntry.Movie -> {
                                    val movie = entry.item
                                    if (movie.hasResume) {
                                        libraryActions.openDetails(movie, recentMovies)
                                    } else {
                                        onPlay(PlaybackRequest(recentMovies, recentMovies.indexOf(movie).coerceAtLeast(0), resume = false))
                                    }
                                }
                            }
                        },
                        onItemLongClick = { entry ->
                            when (entry) {
                                is HomeRecentEntry.Series -> libraryActions.openShowMenu(entry.show) { openSeries(entry.show) }
                                is HomeRecentEntry.Movie -> libraryActions.openMediaMenu(entry.item, recentMovies)
                            }
                        },
                        caption = { entry ->
                            when (entry) {
                                is HomeRecentEntry.Movie -> entry.item.displayTitle
                                is HomeRecentEntry.Series -> entry.show.showTitle
                            }
                        },
                    ) { entry ->
                        when (entry) {
                            is HomeRecentEntry.Movie -> MediaCardArtwork(entry.item, rowWide, settings.ratingDisplayMode)
                            // Series art only (poster/backdrop), never an episode still
                            is HomeRecentEntry.Series -> {
                                PosterArtwork(
                                    url = if (rowWide) entry.show.backdropUrl else entry.show.posterUrl,
                                    title = entry.show.showTitle,
                                    wide = rowWide,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                RatingBadgePill(
                                    tmdbRating = entry.show.rating,
                                    userRating = entry.show.userRating,
                                    displayMode = settings.ratingDisplayMode,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 6.dp, bottom = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (showPinnedSection) {
                itemsIndexed(pinnedPlaylists, key = { _, it -> it.id }) { plIdx, pl ->
                    val entries by remember(pl.id) { viewModel.observePlaylistEntries(pl.id) }
                        .collectAsState(initial = emptyList())
                    if (entries.isNotEmpty()) {
                        HorizontalMediaRow(
                            title = "Playlist: ${pl.name}",
                            items = entries,
                            wideCards = rowWide,
                            ratingDisplayMode = settings.ratingDisplayMode,
                            isFirstSection = !showHero && !showContinue && !showRecent && plIdx == 0,
                            isLastSection = plIdx == pinnedPlaylists.lastIndex,
                            firstItemFocusRequester = if (!showHero && !showContinue && !showRecent && plIdx == 0) primaryFocusRequester else null,
                            onItemClick = { idx, _ -> onPlay(PlaybackRequest(entries, idx, resume = true)) },
                            onItemLongClick = { libraryActions.openMediaMenu(it, entries, customPlaylistId = pl.id) },
                        )
                    }
                }
            }

            val nothingVisible = !showHero && !showContinue && !showRecent && !showPinnedSection
            if (nothingVisible) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(HarborColors.Surface)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Home sections are hidden",
                            style = MaterialTheme.typography.titleLarge,
                            color = HarborColors.TextPrimary,
                        )
                        Text(
                            text = "Adjust Hero Banner and Home rows in Settings -> Home & Navigation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HarborColors.TextSecondary,
                        )
                        Button(
                            onClick = onNavigateSettings,
                            modifier = Modifier
                                .focusRequester(primaryFocusRequester)
                                .containFocusEdges(blockUp = true, blockDown = true, blockRight = true),
                        ) {
                            Text("Open Home Settings")
                        }
                    }
                }
            }
        }
    }

    LibraryActionHost(
        state = libraryActions,
        viewModel = viewModel,
        onPlay = onPlay,
        onAddToPlaylistRequest = onAddToPlaylistRequest,
    )
}

@Composable
private fun HeroCard(
    item: MediaItemWithDetails,
    isResume: Boolean,
    compact: Boolean,
    showBadges: Boolean,
    isLastSection: Boolean,
    primaryFocusRequester: FocusRequester,
    onPlay: () -> Unit,
    onDetails: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 152.dp else 228.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(HarborColors.Surface),
    ) {
        if (item.effectiveBackdropUrl.isNotBlank()) {
            AsyncImage(
                model = item.effectiveBackdropUrl,
                contentDescription = item.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to HarborColors.Bg.copy(alpha = 0.94f),
                        0.55f to HarborColors.Bg.copy(alpha = 0.72f),
                        1f to HarborColors.Bg.copy(alpha = 0.20f),
                    ),
                ),
        )

        Column(
            verticalArrangement = Arrangement.Bottom,
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 16.dp else 22.dp),
        ) {
            Text(
                text = if (isResume) "RESUME LAST WATCHED" else "READY TO PLAY",
                style = MaterialTheme.typography.labelMedium,
                color = HarborColors.Cyan,
            )
            Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
            Text(
                text = item.displayTitle,
                style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                color = HarborColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showBadges) {
                Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
                HdrAndCodecBadges(item)
            }
            if (!compact) {
                item.metadata?.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = HarborColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(0.62f),
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.focusGroup(),
            ) {
                Button(
                    onClick = onPlay,
                    modifier = Modifier
                        .focusRequester(primaryFocusRequester)
                        .containFocusEdges(blockUp = true, blockDown = isLastSection),
                ) {
                    val label = if (item.hasResume) {
                        "Resume (${formatDuration(item.playbackState?.positionMs ?: 0L)})"
                    } else {
                        "Play Now"
                    }
                    Text(label)
                }
                OutlinedButton(
                    onClick = onDetails,
                    modifier = Modifier.containFocusEdges(blockUp = true, blockRight = true, blockDown = isLastSection),
                ) {
                    Text("Details")
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryWelcomeCard(
    onNavigateSources: () -> Unit,
    primaryFocusRequester: FocusRequester,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(HarborColors.SurfaceElevated, HarborColors.Surface),
                ),
            )
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Welcome to Harbor",
            style = MaterialTheme.typography.displaySmall,
            color = HarborColors.TextPrimary,
        )
        Text(
            text = "Discover your Beacon DLNA media server, mount an SMB NAS share, or open a USB drive to start direct-playing 4K HDR10+ & Dolby Vision titles.",
            style = MaterialTheme.typography.bodyLarge,
            color = HarborColors.TextSecondary,
            modifier = Modifier.fillMaxWidth(0.75f),
        )
        Spacer(Modifier.height(4.dp))
        Button(
            onClick = onNavigateSources,
            modifier = Modifier
                .focusRequester(primaryFocusRequester)
                .containFocusEdges(blockUp = true, blockDown = true, blockRight = true),
        ) {
            Text("Open Sources & Connect to Beacon")
        }
    }
}

@Composable
private fun HorizontalMediaRow(
    title: String,
    items: List<MediaItemWithDetails>,
    wideCards: Boolean,
    ratingDisplayMode: RatingDisplayMode,
    isFirstSection: Boolean,
    isLastSection: Boolean,
    firstItemFocusRequester: FocusRequester?,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
) = HorizontalCardRow(
    title = title,
    items = items,
    itemKey = { it.item.fingerprint },
    wideCards = wideCards,
    isFirstSection = isFirstSection,
    isLastSection = isLastSection,
    firstItemFocusRequester = firstItemFocusRequester,
    onItemClick = onItemClick,
    onItemLongClick = onItemLongClick,
    caption = { it.displayTitle },
) { MediaCardArtwork(it, wideCards, ratingDisplayMode) }

@Composable
private fun BoxScope.MediaCardArtwork(entry: MediaItemWithDetails, wideCards: Boolean, ratingDisplayMode: RatingDisplayMode) {
    PosterArtwork(
        url = if (wideCards) entry.effectiveBackdropUrl else entry.effectivePosterUrl,
        title = entry.displayTitle,
        wide = wideCards,
        modifier = Modifier.fillMaxSize(),
    )
    entry.episodeTag?.let { tag ->
        Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { TechBadge(label = tag) }
    }
    RatingBadgePill(
        tmdbRating = entry.tmdbRating,
        userRating = entry.myRating,
        displayMode = ratingDisplayMode,
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = 6.dp, bottom = 8.dp),
    )
    if (entry.progressFraction > 0.01f && !entry.isWatched) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(4.dp)
                .background(Color.Black.copy(alpha = 0.65f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(entry.progressFraction)
                    .background(HarborColors.Cyan),
            )
        }
    }
}

@Composable
private fun <T> HorizontalCardRow(
    title: String,
    items: List<T>,
    itemKey: (T) -> String,
    wideCards: Boolean,
    isFirstSection: Boolean,
    isLastSection: Boolean,
    firstItemFocusRequester: FocusRequester?,
    onItemClick: (Int, T) -> Unit,
    onItemLongClick: (T) -> Unit,
    caption: (T) -> String,
    artwork: @Composable BoxScope.(T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = HarborColors.TextPrimary,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer()
                .focusGroup(),
        ) {
            itemsIndexed(items, key = { _, it -> itemKey(it) }) { index, entry ->
                var focused by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .width(if (wideCards) 216.dp else 132.dp)
                        .zIndex(if (focused) 1f else 0f),
                ) {
                    Card(
                        onClick = { onItemClick(index, entry) },
                        onLongClick = { onItemLongClick(entry) },
                        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
                        scale = CardDefaults.scale(focusedScale = 1.035f),
                        border = CardDefaults.border(
                            focusedBorder = Border(BorderStroke(2.5.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                        ),
                        colors = CardDefaults.colors(containerColor = HarborColors.Surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(if (wideCards) 16f / 9f else 2f / 3f)
                            .let { if (index == 0 && firstItemFocusRequester != null) it.focusRequester(firstItemFocusRequester) else it }
                            .focusProperties {
                                if (index == items.lastIndex) right = FocusRequester.Cancel
                                if (isFirstSection) up = FocusRequester.Cancel
                                if (isLastSection) down = FocusRequester.Cancel
                            }
                            .onFocusChanged { focused = it.isFocused },
                    ) {
                        Box(Modifier.fillMaxSize()) { artwork(entry) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = caption(entry),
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
