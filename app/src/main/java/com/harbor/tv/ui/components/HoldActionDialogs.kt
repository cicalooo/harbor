package com.harbor.tv.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.StarHalf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.data.settings.RatingDisplayMode
import com.harbor.tv.metadata.TmdbAuthToken
import com.harbor.tv.metadata.TmdbScraper
import com.harbor.tv.metadata.TmdbSearchCandidate
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.theme.HarborColors
import java.util.Locale
import kotlinx.coroutines.launch

data class HoldMenuAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val subtitle: String? = null,
    val badge: String? = null,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

private val GOLD_STAR = Color(0xFFF5B700)

@Composable
fun RatingBadgePill(
    tmdbRating: Float,
    userRating: Float?,
    displayMode: RatingDisplayMode,
    modifier: Modifier = Modifier,
) {
    if (displayMode == RatingDisplayMode.OFF) return
    val showTmdb = (displayMode == RatingDisplayMode.TMDB || displayMode == RatingDisplayMode.BOTH) && tmdbRating > 0f
    val showUser = (displayMode == RatingDisplayMode.USER || displayMode == RatingDisplayMode.BOTH) && userRating != null
    if (!showTmdb && !showUser) return

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        if (showTmdb) {
            Text(
                text = "★ ${String.format(Locale.US, "%.1f", tmdbRating)}",
                style = MaterialTheme.typography.labelMedium,
                color = GOLD_STAR,
                maxLines = 1,
            )
        }
        if (showUser && userRating != null) {
            val prefix = if (showTmdb) "My " else "★ "
            Text(
                text = "$prefix${String.format(Locale.US, "%.1f", userRating)}",
                style = MaterialTheme.typography.labelMedium,
                color = HarborColors.Cyan,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun HoldActionMenuDialog(
    title: String,
    subtitle: String? = null,
    actions: List<HoldMenuAction>,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(actions.size) {
        if (actions.isNotEmpty()) {
            firstFocus.requestFocusWithRetry()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 380.dp, max = 520.dp)
                .heightIn(max = 470.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(20.dp)
                .guardDialogSelectKeyUp()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = HarborColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = HarborColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            ) {
                itemsIndexed(actions, key = { _, it -> it.id }) { idx, action ->
                    var focused by remember { mutableStateOf(false) }
                    val accentColor = if (action.destructive) HarborColors.Danger else HarborColors.Cyan
                    val titleColor = if (action.destructive) HarborColors.Danger else HarborColors.TextPrimary
                    Surface(
                        onClick = {
                            onDismiss()
                            action.onClick()
                        },
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = HarborColors.Bg,
                            focusedContainerColor = HarborColors.SurfaceHighlight,
                        ),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = Border(BorderStroke(2.dp, accentColor), shape = RoundedCornerShape(10.dp)),
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (focused) 1f else 0f)
                            .let { if (idx == 0) it.focusRequester(firstFocus) else it }
                            .listEdgeProperties(
                                index = idx,
                                totalCount = actions.size,
                                blockLeft = true,
                                blockRight = true,
                                blockUp = idx == 0,
                                blockDownOnLast = idx == actions.lastIndex,
                            )
                            .onFocusChanged { focused = it.isFocused },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = if (action.destructive) HarborColors.Danger else HarborColors.Cyan,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = titleColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!action.subtitle.isNullOrBlank()) {
                                    Text(
                                        text = action.subtitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = HarborColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!action.badge.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(HarborColors.SurfaceElevated)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        text = action.badge,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = HarborColors.Cyan,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The highlight stays on the buttons; Up and Down scroll a [message] that is too long to fit. */
@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    destructive: Boolean = true,
    defaultFocusCancel: Boolean = false,
    messageStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    val scroll = rememberScrollState()
    val scrolls = scroll.canScrollForward || scroll.canScrollBackward
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val btnScale = ButtonDefaults.scale(focusedScale = 1.03f)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 420.dp, max = 580.dp)
                .heightIn(max = 460.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .guardDialogSelectKeyUp()
                .onPreviewKeyEvent { ev ->
                    val step = when (ev.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> -100.dp
                        KeyEvent.KEYCODE_DPAD_DOWN -> 100.dp
                        else -> return@onPreviewKeyEvent false
                    }
                    if (scrolls && ev.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(with(density) { step.toPx() }) }
                    scrolls
                }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = if (destructive) HarborColors.Danger else HarborColors.TextPrimary,
            )
            Text(
                text = message,
                style = messageStyle,
                color = HarborColors.TextSecondary,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(scroll),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        onDismiss()
                        onConfirm()
                    },
                    scale = btnScale,
                    colors = if (destructive) {
                        ButtonDefaults.colors(
                            containerColor = HarborColors.Danger,
                            focusedContainerColor = HarborColors.Danger,
                            contentColor = Color.White,
                            focusedContentColor = Color.White,
                        )
                    } else {
                        ButtonDefaults.colors()
                    },
                    modifier = Modifier
                        .let { if (!defaultFocusCancel) it.focusRequester(firstFocus) else it }
                        .containFocusEdges(blockLeft = true, blockUp = true, blockDown = true),
                ) {
                    Text(confirmLabel)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    scale = btnScale,
                    modifier = Modifier
                        .let { if (defaultFocusCancel) it.focusRequester(firstFocus) else it }
                        .containFocusEdges(blockRight = true, blockUp = true, blockDown = true),
                ) {
                    Text("Cancel")
                }
                if (scrolls) {
                    Text("Up and Down scroll", style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
fun RenameItemDialog(
    title: String,
    subtitle: String? = null,
    initialValue: String,
    lockedSuffix: String = "",
    isTitleLocked: Boolean = false,
    confirmLabel: String = "Save",
    onSave: (String) -> Unit,
    onResetToScraped: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    val btnScale = ButtonDefaults.scale(focusedScale = 1.03f)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 460.dp, max = 640.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .guardDialogSelectKeyUp()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                HarborTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = "Title / Name",
                    imeAction = ImeAction.Done,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(firstFocus),
                )
                if (lockedSuffix.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(HarborColors.SurfaceElevated)
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = lockedSuffix,
                            style = MaterialTheme.typography.titleMedium,
                            color = HarborColors.Cyan,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val trimmed = value.trim()
                        if (trimmed.isNotBlank()) {
                            onDismiss()
                            onSave(trimmed)
                        }
                    },
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockLeft = true, blockDown = true),
                ) {
                    Text(confirmLabel)
                }
                if (isTitleLocked && onResetToScraped != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onResetToScraped()
                        },
                        scale = btnScale,
                        modifier = Modifier.containFocusEdges(blockDown = true),
                    ) {
                        Text("Reset to Scraped")
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockRight = true, blockDown = true),
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun RescrapeMatchDialog(
    initialQuery: String,
    initialMediaType: String, // "movie" or "tv"
    allowMediaTypeToggle: Boolean = true,
    showScopeToggle: Boolean = false,
    onSearch: suspend (query: String, mediaType: String) -> Result<List<TmdbSearchCandidate>>,
    onSelectCandidate: (candidate: TmdbSearchCandidate, applyToWholeShow: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(initialQuery) }
    var mediaType by remember { mutableStateOf(initialMediaType) }
    var applyToWholeShow by remember { mutableStateOf(showScopeToggle) }
    var isSearching by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<TmdbSearchCandidate>>(emptyList()) }
    var searchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    val searchFieldFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }

    fun triggerSearch() {
        val clean = query.trim()
        if (clean.isBlank()) return
        searchJob?.cancel()
        searchJob = scope.launch {
            isSearching = true
            errorMsg = null
            onSearch(clean, mediaType)
                .onSuccess { list ->
                    results = list
                    if (list.isEmpty()) errorMsg = "No TMDB matches found for \"$clean\""
                }
                .onFailure { err ->
                    results = emptyList()
                    errorMsg = err.message ?: "TMDB search failed"
                }
            isSearching = false
        }
    }

    LaunchedEffect(Unit) {
        searchFieldFocus.requestFocusWithRetry()
        if (query.isNotBlank()) {
            triggerSearch()
        }
    }

    val btnScale = ButtonDefaults.scale(focusedScale = 1.02f)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 600.dp, max = 780.dp)
                .heightIn(min = 340.dp, max = 490.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(20.dp)
                .guardDialogSelectKeyUp()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Rescrape — Match TMDB Title", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HarborTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "Search TMDB Title",
                    imeAction = ImeAction.Search,
                    onImeAction = { triggerSearch() },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFieldFocus),
                )
                Button(
                    onClick = { triggerSearch() },
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockUp = true, blockRight = true),
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Search")
                }
            }

            if (allowMediaTypeToggle || showScopeToggle) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (allowMediaTypeToggle) {
                        FilterChip(
                            selected = mediaType == "movie",
                            onClick = {
                                mediaType = "movie"
                                triggerSearch()
                            },
                        ) { Text("Movie") }
                        FilterChip(
                            selected = mediaType == "tv",
                            onClick = {
                                mediaType = "tv"
                                triggerSearch()
                            },
                        ) { Text("TV Show") }
                    }
                    if (showScopeToggle && mediaType == "tv") {
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = applyToWholeShow,
                            onClick = { applyToWholeShow = true },
                        ) { Text("Apply: Whole Show") }
                        FilterChip(
                            selected = !applyToWholeShow,
                            onClick = { applyToWholeShow = false },
                        ) { Text("Apply: This Episode") }
                    }
                }
            }

            when {
                isSearching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Searching TMDB...", style = MaterialTheme.typography.bodyLarge, color = HarborColors.Cyan)
                    }
                }
                errorMsg != null && results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                    }
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        itemsIndexed(results, key = { _, item -> "${item.mediaType}_${item.id}" }) { idx, cand ->
                            var focused by remember { mutableStateOf(false) }
                            Surface(
                                onClick = {
                                    onDismiss()
                                    onSelectCandidate(cand, applyToWholeShow)
                                },
                                colors = ClickableSurfaceDefaults.colors(
                                    containerColor = HarborColors.Bg,
                                    focusedContainerColor = HarborColors.SurfaceHighlight,
                                ),
                                border = ClickableSurfaceDefaults.border(
                                    focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                                ),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (focused) 1f else 0f)
                                    .let { if (idx == 0) it.focusRequester(firstResultFocus) else it }
                                    .listEdgeProperties(
                                        index = idx,
                                        totalCount = results.size,
                                        blockLeft = true,
                                        blockRight = true,
                                        blockDownOnLast = false,
                                    )
                                    .onFocusChanged { focused = it.isFocused },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PosterArtwork(
                                        url = cand.posterUrl,
                                        title = cand.title,
                                        modifier = Modifier
                                            .width(44.dp)
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(6.dp)),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = cand.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = HarborColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            cand.year?.let { yr ->
                                                Text(
                                                    text = "($yr)",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = HarborColors.Cyan,
                                                )
                                            }
                                            if (cand.rating > 0f) {
                                                Text(
                                                    text = "★ ${String.format(Locale.US, "%.1f", cand.rating)}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = GOLD_STAR,
                                                )
                                            }
                                        }
                                        Text(
                                            text = cand.overview.ifBlank { "No TMDB overview provided." },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = HarborColors.TextSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    scale = btnScale,
                    modifier = Modifier
                        .focusRequester(cancelFocus)
                        .containFocusEdges(blockLeft = true, blockRight = true, blockDown = true),
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
fun TmdbAccountSignInDialog(
    viewModel: HarborViewModel,
    onSignedIn: (username: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var refreshNonce by remember { mutableIntStateOf(0) }
    var authToken by remember { mutableStateOf<TmdbAuthToken?>(null) }
    var isLoadingToken by remember { mutableStateOf(true) }
    var isCompleting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val primaryFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }

    LaunchedEffect(refreshNonce) {
        isLoadingToken = true
        errorMsg = null
        authToken = null
        viewModel.createTmdbAuthToken()
            .onSuccess { tok -> authToken = tok }
            .onFailure { err -> errorMsg = err.message ?: "Failed to contact TMDB" }
        isLoadingToken = false
        if (authToken != null) {
            primaryFocus.requestFocusWithRetry()
        } else {
            cancelFocus.requestFocusWithRetry()
        }
    }

    val btnScale = ButtonDefaults.scale(focusedScale = 1.03f)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 540.dp, max = 700.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .guardDialogSelectKeyUp()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Sign In to TMDB Account", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val token = authToken
                if (token != null) {
                    QrCodeView(
                        content = token.approvalUrl,
                        modifier = Modifier.size(168.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(168.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(HarborColors.Bg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isLoadingToken) "Loading QR..." else "Unavailable",
                            style = MaterialTheme.typography.bodyMedium,
                            color = HarborColors.TextSecondary,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "1. Scan the QR code with your phone.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = HarborColors.TextPrimary,
                    )
                    Text(
                        text = "2. Log in to TMDB and click Approve.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = HarborColors.TextPrimary,
                    )
                    Text(
                        text = "3. Press Complete Sign-In below.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = HarborColors.Cyan,
                    )
                    token?.let {
                        Text(
                            text = it.approvalUrl,
                            style = MaterialTheme.typography.labelMedium,
                            color = HarborColors.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    errorMsg?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HarborColors.Danger,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (authToken != null) {
                    Button(
                        onClick = {
                            val tok = authToken ?: return@Button
                            if (isCompleting) return@Button
                            scope.launch {
                                isCompleting = true
                                errorMsg = null
                                viewModel.completeTmdbSignIn(tok.requestToken)
                                    .onSuccess { username -> onSignedIn(username) }
                                    .onFailure { err -> errorMsg = err.message ?: "Approval failed" }
                                isCompleting = false
                            }
                        },
                        scale = btnScale,
                        modifier = Modifier
                            .focusRequester(primaryFocus)
                            .containFocusEdges(blockLeft = true, blockUp = true, blockDown = true),
                    ) {
                        Text(if (isCompleting) "Checking..." else "Complete Sign-In")
                    }
                }
                OutlinedButton(
                    onClick = { refreshNonce++ },
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockUp = true, blockDown = true),
                ) {
                    Text("New QR Code")
                }
                OutlinedButton(
                    onClick = onDismiss,
                    scale = btnScale,
                    modifier = Modifier
                        .focusRequester(cancelFocus)
                        .containFocusEdges(blockRight = true, blockUp = true, blockDown = true),
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

@Composable
fun TmdbRatingDialog(
    title: String,
    tmdbScore: Float,
    initialUserRating: Float?,
    isSignedIn: Boolean,
    viewModel: HarborViewModel,
    onLoadLiveRating: suspend () -> Result<Float?>,
    onSubmitRating: suspend (Float) -> Result<Unit>,
    onRemoveRating: suspend () -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    if (!isSignedIn) {
        TmdbAccountSignInDialog(
            viewModel = viewModel,
            onSignedIn = { /* parent stateflow flips isSignedIn = true */ },
            onDismiss = onDismiss,
        )
        return
    }

    val scope = rememberCoroutineScope()
    var liveRating by remember { mutableStateOf(initialUserRating) }
    var selectedRating by remember {
        mutableFloatStateOf(TmdbScraper.normalizeTmdbRating(initialUserRating ?: 8.0f))
    }
    var isBusy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var barFocused by remember { mutableStateOf(false) }

    val starBarFocus = remember { FocusRequester() }
    val btnScale = ButtonDefaults.scale(focusedScale = 1.03f)

    LaunchedEffect(Unit) {
        starBarFocus.requestFocusWithRetry()
        onLoadLiveRating().onSuccess { fetched ->
            liveRating = fetched
            if (fetched != null) {
                selectedRating = TmdbScraper.normalizeTmdbRating(fetched)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 480.dp, max = 640.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .guardDialogSelectKeyUp()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Rate on TMDB", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = HarborColors.Cyan,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val infoParts = listOfNotNull(
                    tmdbScore.takeIf { it > 0f }?.let { "TMDB Community: ★ ${String.format(Locale.US, "%.1f", it)}" },
                    liveRating?.let { "Your current rating: ★ ${String.format(Locale.US, "%.1f", it)}" },
                ).joinToString("  •  ")
                if (infoParts.isNotBlank()) {
                    Text(infoParts, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                }
            }

            // Focusable 10-star bar supporting D-pad Left/Right in 0.5 increments
            Surface(
                onClick = {
                    if (!isBusy) {
                        scope.launch {
                            isBusy = true
                            errorMsg = null
                            onSubmitRating(selectedRating)
                                .onSuccess { onDismiss() }
                                .onFailure { err -> errorMsg = err.message ?: "Failed to save rating" }
                            isBusy = false
                        }
                    }
                },
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = HarborColors.Bg,
                    focusedContainerColor = HarborColors.SurfaceElevated,
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(12.dp)),
                ),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(starBarFocus)
                    .focusProperties {
                        up = FocusRequester.Cancel
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                    .onFocusChanged { barFocused = it.isFocused }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            when (ev.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    selectedRating = TmdbScraper.normalizeTmdbRating(selectedRating - 0.5f)
                                    return@onPreviewKeyEvent true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    selectedRating = TmdbScraper.normalizeTmdbRating(selectedRating + 0.5f)
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                        false
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (star in 1..10) {
                            val icon = when {
                                selectedRating >= star -> Icons.Default.Star
                                selectedRating >= star - 0.5f -> Icons.Default.StarHalf
                                else -> Icons.Default.StarBorder
                            }
                            val tint = if (selectedRating >= star - 0.5f) GOLD_STAR else HarborColors.TextMuted
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Text(
                        text = "${String.format(Locale.US, "%.1f", selectedRating)} / 10.0  (${if (barFocused) "◄ ► adjust, OK save" else "Focus & ◄ ► to adjust"})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = HarborColors.TextPrimary,
                    )
                }
            }

            errorMsg?.let { err ->
                Text(err, style = MaterialTheme.typography.bodyMedium, color = HarborColors.Danger)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { selectedRating = TmdbScraper.normalizeTmdbRating(selectedRating - 0.5f) },
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockLeft = true, blockDown = true),
                ) { Text("-0.5") }
                OutlinedButton(
                    onClick = { selectedRating = TmdbScraper.normalizeTmdbRating(selectedRating + 0.5f) },
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockDown = true),
                ) { Text("+0.5") }
                Button(
                    onClick = {
                        if (isBusy) return@Button
                        scope.launch {
                            isBusy = true
                            errorMsg = null
                            onSubmitRating(selectedRating)
                                .onSuccess { onDismiss() }
                                .onFailure { err -> errorMsg = err.message ?: "Failed to save rating" }
                            isBusy = false
                        }
                    },
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockDown = true),
                ) {
                    Text(
                        if (isBusy) "Saving..."
                        else if (liveRating != null) "Update Rating"
                        else "Save Rating",
                    )
                }
                if (liveRating != null) {
                    OutlinedButton(
                        onClick = {
                            if (isBusy) return@OutlinedButton
                            scope.launch {
                                isBusy = true
                                errorMsg = null
                                onRemoveRating()
                                    .onSuccess { onDismiss() }
                                    .onFailure { err -> errorMsg = err.message ?: "Failed to remove rating" }
                                isBusy = false
                            }
                        },
                        scale = btnScale,
                        modifier = Modifier.containFocusEdges(blockDown = true),
                    ) {
                        Text("Remove")
                    }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    scale = btnScale,
                    modifier = Modifier.containFocusEdges(blockRight = true, blockDown = true),
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}
