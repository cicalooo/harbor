package com.harbor.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.ShowSummary
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.SearchResults
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.PosterArtwork
import com.harbor.tv.ui.components.VoiceButton
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.rememberVoiceInput
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.launch

private val BAR_HEIGHT = 52.dp
private val BAR_SHAPE = RoundedCornerShape(12.dp)

/** One search for the whole library, typed or spoken. Results change with every letter. */
@Composable
fun SearchScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onNavigateTvShows: () -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
    primaryFocusRequester: FocusRequester,
    barFocusRequester: FocusRequester,
) {
    val query by viewModel.searchQuery.collectAsState()
    val latestResults by viewModel.searchResults.collectAsState()
    val results = if (query.isBlank()) SearchResults() else latestResults
    val settings by viewModel.settings.collectAsState()
    val voice = rememberVoiceInput(viewModel.searchQuery)
    val libraryActions = rememberLibraryActionState()
    val scope = rememberCoroutineScope()
    val openShow = { show: ShowSummary ->
        viewModel.requestOpenShow(show.showKey, fromSearch = true)
        onNavigateTvShows()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .padding(horizontal = 10.dp),
        ) {
            if (voice != null) VoiceButton(voice, BAR_HEIGHT, BAR_SHAPE)
            SearchBar(
                query = query,
                hint = if (voice?.listening == true) "Listening…" else "Search films, shows and episodes",
                onQueryChange = {
                    voice?.stop()
                    viewModel.searchQuery.value = it
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(barFocusRequester)
                    // Coming back to results lands on the first of them
                    .let { if (results.isEmpty) it.focusRequester(primaryFocusRequester) else it },
            )
        }

        val problem = voice?.problem
        if (results.isEmpty || problem != null) {
            val hint = when {
                problem != null -> problem
                voice?.listening == true -> "Say the name of a film, show or episode."
                query.isBlank() && voice == null -> "Press OK on the search bar to type."
                query.isBlank() -> "Press OK on the search bar to type, or on the microphone to speak."
                results.query == query.trim() -> "Nothing in your library matches \"${results.query}\"."
                else -> ""
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.titleMedium,
                color = HarborColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            )
        }

        val firstRow = when {
            results.films.isNotEmpty() -> "films"
            results.shows.isNotEmpty() -> "shows"
            else -> "episodes"
        }
        val lastRow = when {
            results.episodes.isNotEmpty() -> "episodes"
            results.shows.isNotEmpty() -> "shows"
            else -> "films"
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
            modifier = Modifier.weight(1f),
        ) {
            if (results.films.isNotEmpty()) {
                item(key = "films") {
                    HorizontalMediaRow(
                        title = "Films",
                        items = results.films,
                        wideCards = false,
                        ratingDisplayMode = settings.ratingDisplayMode,
                        isFirstSection = false,
                        isLastSection = lastRow == "films",
                        firstItemFocusRequester = primaryFocusRequester,
                        onItemClick = { _, item -> libraryActions.openDetails(item, results.films) },
                        onItemLongClick = { libraryActions.openMediaMenu(it, results.films) },
                        onItemFocused = { viewModel.ambientArtwork.value = it.effectiveBackdropUrl },
                    )
                }
            }
            if (results.shows.isNotEmpty()) {
                item(key = "shows") {
                    HorizontalCardRow(
                        title = "Shows",
                        items = results.shows,
                        itemKey = { it.showKey },
                        wideCards = false,
                        isFirstSection = false,
                        isLastSection = lastRow == "shows",
                        firstItemFocusRequester = primaryFocusRequester.takeIf { firstRow == "shows" },
                        onItemClick = { _, show -> openShow(show) },
                        onItemLongClick = { show -> libraryActions.openShowMenu(show) { openShow(show) } },
                        onItemFocused = { viewModel.ambientArtwork.value = it.backdropUrl },
                        caption = { it.showTitle },
                    ) { show -> PosterArtwork(url = show.posterUrl, title = show.showTitle, modifier = Modifier.fillMaxSize()) }
                }
            }
            if (results.episodes.isNotEmpty()) {
                item(key = "episodes") {
                    HorizontalMediaRow(
                        title = "Episodes",
                        items = results.episodes,
                        wideCards = true,
                        ratingDisplayMode = settings.ratingDisplayMode,
                        isFirstSection = false,
                        isLastSection = true,
                        firstItemFocusRequester = primaryFocusRequester.takeIf { firstRow == "episodes" },
                        onItemClick = { _, item ->
                            scope.launch { onPlay(viewModel.buildContextualPlaybackRequest(item, fallbackQueue = results.episodes, resume = true)) }
                        },
                        onItemLongClick = { libraryActions.openMediaMenu(it, results.episodes) },
                        onItemFocused = { viewModel.ambientArtwork.value = it.effectiveBackdropUrl },
                        caption = { episode ->
                            val show = episode.metadata?.let { it.customTitle.ifBlank { it.title } }.orEmpty()
                            listOf(episode.displayTitle, show).filter { it.isNotBlank() }.distinct().joinToString("  ·  ")
                        },
                    )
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

/**
 * Highlighting the bar does nothing; OK turns it into a text box. Compose opens the keyboard whenever a text box is
 * highlighted, so the box can only be reached that way and steps aside again once the highlight leaves it.
 */
@Composable
private fun SearchBar(query: String, hint: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val boxFocusRequester = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var boxFocused by remember { mutableStateOf(false) }
    // The text can also change from outside (voice, a fresh search), and then the cursor belongs at its end
    var typed by remember { mutableStateOf(TextFieldValue()) }
    val shown = if (typed.text == query) typed else TextFieldValue(query, TextRange(query.length))
    LaunchedEffect(editing) { if (editing) boxFocusRequester.requestFocusWithRetry() }

    Box(modifier.fillMaxHeight()) {
        BasicTextField(
            value = shown,
            onValueChange = {
                typed = it
                onQueryChange(it.text)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = HarborColors.TextPrimary),
            cursorBrush = SolidColor(HarborColors.Cyan),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    keyboard?.hide()
                    focusManager.moveFocus(FocusDirection.Down)
                },
            ),
            decorationBox = { textBox ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(BAR_SHAPE)
                        .background(HarborColors.Bg.copy(alpha = 0.85f))
                        .border(if (boxFocused) 2.dp else 1.dp, if (boxFocused) HarborColors.Cyan else HarborColors.Border, BAR_SHAPE)
                        .padding(horizontal = 16.dp),
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = HarborColors.TextSecondary, modifier = Modifier.size(22.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(hint, style = MaterialTheme.typography.titleMedium, color = HarborColors.TextSecondary)
                        }
                        textBox()
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(boxFocusRequester)
                .focusProperties { canFocus = editing }
                .onFocusChanged {
                    if (boxFocused && !it.isFocused) editing = false
                    boxFocused = it.isFocused
                }
                .onPreviewKeyEvent { ev ->
                    val direction = when (ev.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                        KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                        KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                        // Brings the keyboard back after it was closed
                        KeyEvent.KEYCODE_DPAD_CENTER -> {
                            if (ev.type == KeyEventType.KeyUp) keyboard?.show()
                            return@onPreviewKeyEvent true
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    if (ev.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                    true
                },
        )
        Surface(
            onClick = { editing = true },
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = Color.White.copy(alpha = 0.08f),
            ),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = BAR_SHAPE),
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            shape = ClickableSurfaceDefaults.shape(BAR_SHAPE),
            // Keeps the highlight until the text box has taken it over
            modifier = Modifier
                .matchParentSize()
                .focusProperties { canFocus = !boxFocused }
                .semantics { contentDescription = "Search films, shows and episodes" },
        ) {}
    }
}
