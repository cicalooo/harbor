package com.harbor.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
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
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.MediaLibraryView
import com.harbor.tv.ui.components.ViewModeSwitcherButton
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.serialization.json.Json

@OptIn(ExperimentalTvMaterial3Api::class)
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

    var unwatchedOnly by remember { mutableStateOf(false) }
    var selectedGenre by remember { mutableStateOf("All") }
    var selectedYear by remember { mutableStateOf<Int?>(null) }
    val libraryActions = rememberLibraryActionState()
    var showSearchDialog by remember { mutableStateOf(false) }

    val filterFocusRequester = remember { FocusRequester() }
    val libraryFocusRequester = primaryFocusRequester

    val genresByFingerprint = remember(allMovies) {
        allMovies.associate { m ->
            val list = runCatching {
                Json.decodeFromString<List<String>>(m.metadata?.genresJson ?: "[]")
            }.getOrDefault(emptyList())
            m.item.fingerprint to list.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        }
    }

    val availableGenres = remember(genresByFingerprint) {
        val set = sortedSetOf<String>(String.CASE_INSENSITIVE_ORDER)
        genresByFingerprint.values.forEach { set.addAll(it) }
        listOf("All") + set
    }

    val availableYears = remember(allMovies) {
        allMovies.mapNotNull { it.displayYear }.distinct().sortedDescending()
    }

    LaunchedEffect(availableGenres, selectedGenre) {
        if (selectedGenre != "All" && availableGenres.none { it.equals(selectedGenre, ignoreCase = true) }) {
            selectedGenre = "All"
        }
    }
    LaunchedEffect(availableYears, selectedYear) {
        if (selectedYear != null && selectedYear !in availableYears) {
            selectedYear = null
        }
    }

    val viewMode = ViewMode.fromId(pref.viewMode)
    val sortOrder = SortOrder.fromId(pref.sortOrder)

    val filtered = remember(allMovies, genresByFingerprint, unwatchedOnly, selectedGenre, selectedYear, sortOrder) {
        allMovies
            .filter { item ->
                (!unwatchedOnly || !item.isWatched) &&
                    (selectedYear == null || item.displayYear == selectedYear) &&
                    (selectedGenre == "All" || genresByFingerprint[item.item.fingerprint]?.any { it.equals(selectedGenre, ignoreCase = true) } == true)
            }
            .let { list ->
                when (sortOrder) {
                    SortOrder.TITLE_ASC -> list.sortedBy { it.displayTitle.lowercase() }
                    SortOrder.DATE_ADDED_DESC -> list.sortedByDescending { it.item.dateAddedEpoch }
                    SortOrder.YEAR_DESC -> list.sortedByDescending { it.displayYear ?: 0 }
                    SortOrder.RATING_DESC -> list.sortedByDescending { it.metadata?.rating ?: 0f }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Movies (${filtered.size})",
                style = MaterialTheme.typography.headlineMedium,
                color = HarborColors.TextPrimary,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .focusRestorer()
                    .focusGroup(),
            ) {
                if (searchQuery.isNotBlank()) {
                    Button(
                        onClick = { showSearchDialog = true },
                        modifier = Modifier.containFocusEdges(blockUp = true),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("\"$searchQuery\"")
                    }
                    OutlinedButton(
                        onClick = { viewModel.moviesSearchQuery.value = "" },
                        modifier = Modifier.containFocusEdges(blockUp = true),
                    ) {
                        Text("Clear")
                    }
                } else {
                    OutlinedButton(
                        onClick = { showSearchDialog = true },
                        modifier = Modifier.containFocusEdges(blockUp = true),
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Search", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Search")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val next = SortOrder.entries[(sortOrder.ordinal + 1) % SortOrder.entries.size]
                        viewModel.updateSortOrder(screenKey, next)
                    },
                    modifier = Modifier.containFocusEdges(blockUp = true),
                ) {
                    Text(sortOrder.label)
                }
                ViewModeSwitcherButton(
                    currentMode = viewMode,
                    onSelectMode = { viewModel.updateViewMode(screenKey, it) },
                    modifier = Modifier.containFocusEdges(blockUp = true),
                )
                Button(
                    onClick = { viewModel.scanAndScrapeAllLibraryFolders(com.harbor.tv.data.db.LibraryContentType.MOVIES) },
                    modifier = Modifier
                        .let { if (filtered.isEmpty()) it.focusRequester(libraryFocusRequester) else it }
                        .containFocusEdges(blockUp = true, blockRight = true),
                ) {
                    Text("Scrape")
                }
            }
        }

        // Scrollable filter chips
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(filterFocusRequester)
                .focusRestorer()
                .focusGroup(),
        ) {
            item {
                FilterChip(
                    selected = unwatchedOnly,
                    onClick = { unwatchedOnly = !unwatchedOnly },
                    modifier = Modifier.focusProperties {
                        if (filtered.isEmpty()) down = FocusRequester.Cancel
                    },
                ) { Text("Unwatched") }
            }

            itemsIndexed(availableGenres, key = { _, g -> g }) { idx, genre ->
                val isLast = availableYears.isEmpty() && idx == availableGenres.lastIndex
                FilterChip(
                    selected = selectedGenre == genre,
                    onClick = { selectedGenre = genre },
                    modifier = Modifier.focusProperties {
                        if (isLast) right = FocusRequester.Cancel
                        if (filtered.isEmpty()) down = FocusRequester.Cancel
                    },
                ) { Text(genre) }
            }

            if (availableYears.isNotEmpty()) {
                item(key = "__year_filter__") {
                    FilterChip(
                        selected = selectedYear != null,
                        onClick = {
                            selectedYear = if (selectedYear == null) availableYears.first() else {
                                val idx = availableYears.indexOf(selectedYear)
                                if (idx < 0) null else availableYears.getOrNull(idx + 1)
                            }
                        },
                        modifier = Modifier.focusProperties {
                            right = FocusRequester.Cancel
                            if (filtered.isEmpty()) down = FocusRequester.Cancel
                        },
                    ) {
                        Text(selectedYear?.let { "Year: $it" } ?: "Year: Any")
                    }
                }
            }
        }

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
            upFocusTarget = filterFocusRequester,
            modifier = Modifier.weight(1f),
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
