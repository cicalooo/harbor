package com.harbor.tv.ui.components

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.ViewComfy
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.settings.RatingDisplayMode
import com.harbor.tv.ui.theme.HarborColors
import java.util.Locale

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

@Composable
fun ViewModeSwitcherButton(
    currentMode: ViewMode,
    onSelectMode: (ViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val nextMode = ViewMode.entries[(currentMode.ordinal + 1) % ViewMode.entries.size]
    val icon = when (currentMode) {
        ViewMode.POSTER_GRID -> Icons.Default.GridView
        ViewMode.WIDE_GRID -> Icons.Default.ViewModule
        ViewMode.DETAILED_LIST -> Icons.AutoMirrored.Filled.List
        ViewMode.COMPACT_WALL -> Icons.Default.ViewComfy
    }
    OutlinedButton(
        onClick = { onSelectMode(nextMode) },
        modifier = modifier,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(currentMode.label)
    }
}

@Composable
fun TechBadge(
    label: String,
    color: Color = HarborColors.SurfaceHighlight,
    textColor: Color = HarborColors.TextPrimary,
) {
    if (label.isBlank()) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.85f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
fun HdrAndCodecBadges(item: MediaItemWithDetails) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (item.item.hdrFormat.isNotBlank()) {
            val isDv = item.item.hdrFormat.contains("DV", ignoreCase = true) ||
                item.item.hdrFormat.contains("Dolby", ignoreCase = true)
            TechBadge(
                label = item.item.hdrFormat,
                color = if (isDv) HarborColors.BadgeDv else HarborColors.BadgeHdr,
                textColor = if (isDv) Color.White else Color.Black,
            )
        }
        if (item.item.resolution.isNotBlank()) {
            TechBadge(
                label = item.item.resolution,
                color = if (item.item.resolution == "4K") HarborColors.Badge4k else HarborColors.SurfaceHighlight,
                textColor = if (item.item.resolution == "4K") Color(0xFF041422) else HarborColors.TextPrimary,
            )
        }
        if (item.item.videoCodec.isNotBlank()) {
            TechBadge(label = item.item.videoCodec)
        }
        if (item.item.audioCodec.isNotBlank()) {
            TechBadge(label = item.item.audioCodec)
        }
    }
}

@Composable
fun MediaLibraryView(
    items: List<MediaItemWithDetails>,
    viewMode: ViewMode,
    initialFocusIndex: Int,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit = {},
    ratingDisplayMode: RatingDisplayMode = RatingDisplayMode.OFF,
    targetFocusIndex: Int? = null,
    targetItemFocusRequester: FocusRequester? = null,
    focusRequestNonce: Int = 0,
    leftFocusTarget: FocusRequester? = null,
    upFocusTarget: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No items here yet",
                style = MaterialTheme.typography.titleMedium,
                color = HarborColors.TextSecondary,
            )
        }
        return
    }

    when (viewMode) {
        ViewMode.POSTER_GRID -> PosterGridView(
            items = items,
            columns = 6,
            compact = false,
            ratingDisplayMode = ratingDisplayMode,
            initialFocusIndex = initialFocusIndex,
            targetFocusIndex = targetFocusIndex,
            targetItemFocusRequester = targetItemFocusRequester,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )

        ViewMode.WIDE_GRID -> WideBackdropGridView(
            items = items,
            columns = 3,
            ratingDisplayMode = ratingDisplayMode,
            initialFocusIndex = initialFocusIndex,
            targetFocusIndex = targetFocusIndex,
            targetItemFocusRequester = targetItemFocusRequester,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )

        ViewMode.DETAILED_LIST -> DetailedSplitListView(
            items = items,
            ratingDisplayMode = ratingDisplayMode,
            initialFocusIndex = initialFocusIndex,
            targetFocusIndex = targetFocusIndex,
            targetItemFocusRequester = targetItemFocusRequester,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )

        ViewMode.COMPACT_WALL -> PosterGridView(
            items = items,
            columns = 8,
            compact = true,
            ratingDisplayMode = ratingDisplayMode,
            initialFocusIndex = initialFocusIndex,
            targetFocusIndex = targetFocusIndex,
            targetItemFocusRequester = targetItemFocusRequester,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )
    }
}

@Composable
private fun PosterGridView(
    items: List<MediaItemWithDetails>,
    columns: Int,
    compact: Boolean,
    ratingDisplayMode: RatingDisplayMode,
    initialFocusIndex: Int,
    targetFocusIndex: Int?,
    targetItemFocusRequester: FocusRequester?,
    focusRequestNonce: Int,
    leftFocusTarget: FocusRequester?,
    upFocusTarget: FocusRequester?,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedTargetIdx = (targetFocusIndex ?: initialFocusIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = resolvedTargetIdx)
    var initialScrollSynced by remember { mutableStateOf(false) }

    LaunchedEffect(resolvedTargetIdx, items.size) {
        if (!initialScrollSynced && items.isNotEmpty() && resolvedTargetIdx > 0) {
            initialScrollSynced = true
            gridState.scrollToItem(resolvedTargetIdx)
        }
    }

    LaunchedEffect(focusRequestNonce, targetFocusIndex, items.size) {
        if (focusRequestNonce > 0 && items.isNotEmpty() && targetItemFocusRequester != null) {
            gridState.scrollToItem(resolvedTargetIdx)
            targetItemFocusRequester.requestFocusWithRetry()
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
        modifier = modifier
            .fillMaxSize()
            .let {
                if (targetItemFocusRequester != null) it.focusRestorer(targetItemFocusRequester)
                else it.focusRestorer()
            }
            .focusGroup(),
    ) {
        itemsIndexed(items, key = { _, it -> it.item.fingerprint }) { index, entry ->
            var focused by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
                        .aspectRatio(2f / 3f)
                        .let {
                            if (index == resolvedTargetIdx && targetItemFocusRequester != null) {
                                it.focusRequester(targetItemFocusRequester)
                            } else {
                                it
                            }
                        }
                        .gridEdgeProperties(
                            index = index,
                            totalCount = items.size,
                            columns = columns,
                            leftTarget = leftFocusTarget,
                            upTarget = upFocusTarget,
                        )
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) onFocusIndexChanged(index)
                        },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        PosterArtwork(
                            url = entry.effectivePosterUrl,
                            title = entry.displayTitle,
                            modifier = Modifier.fillMaxSize(),
                        )

                        if (entry.isWatched) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Watched",
                                tint = HarborColors.Success,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(20.dp),
                            )
                        }

                        if (!compact && entry.item.hdrFormat.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp),
                            ) {
                                TechBadge(
                                    label = entry.item.hdrFormat,
                                    color = if (entry.item.hdrFormat.contains("DV", true)) HarborColors.BadgeDv else HarborColors.BadgeHdr,
                                    textColor = if (entry.item.hdrFormat.contains("DV", true)) Color.White else Color.Black,
                                )
                            }
                        }

                        if (!compact) {
                            RatingBadgePill(
                                tmdbRating = entry.tmdbRating,
                                userRating = entry.myRating,
                                displayMode = ratingDisplayMode,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 6.dp, bottom = 8.dp),
                            )
                        }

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
                }

                if (!compact) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = entry.displayTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = HarborColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    entry.displayYear?.let { yr ->
                        Text(
                            text = yr.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = HarborColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WideBackdropGridView(
    items: List<MediaItemWithDetails>,
    columns: Int,
    ratingDisplayMode: RatingDisplayMode,
    initialFocusIndex: Int,
    targetFocusIndex: Int?,
    targetItemFocusRequester: FocusRequester?,
    focusRequestNonce: Int,
    leftFocusTarget: FocusRequester?,
    upFocusTarget: FocusRequester?,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedTargetIdx = (targetFocusIndex ?: initialFocusIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = resolvedTargetIdx)
    var initialScrollSynced by remember { mutableStateOf(false) }

    LaunchedEffect(resolvedTargetIdx, items.size) {
        if (!initialScrollSynced && items.isNotEmpty() && resolvedTargetIdx > 0) {
            initialScrollSynced = true
            gridState.scrollToItem(resolvedTargetIdx)
        }
    }

    LaunchedEffect(focusRequestNonce, targetFocusIndex, items.size) {
        if (focusRequestNonce > 0 && items.isNotEmpty() && targetItemFocusRequester != null) {
            gridState.scrollToItem(resolvedTargetIdx)
            targetItemFocusRequester.requestFocusWithRetry()
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .let {
                if (targetItemFocusRequester != null) it.focusRestorer(targetItemFocusRequester)
                else it.focusRestorer()
            }
            .focusGroup(),
    ) {
        itemsIndexed(items, key = { _, it -> it.item.fingerprint }) { index, entry ->
            var focused by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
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
                        .aspectRatio(16f / 9f)
                        .let {
                            if (index == resolvedTargetIdx && targetItemFocusRequester != null) {
                                it.focusRequester(targetItemFocusRequester)
                            } else {
                                it
                            }
                        }
                        .gridEdgeProperties(
                            index = index,
                            totalCount = items.size,
                            columns = columns,
                            leftTarget = leftFocusTarget,
                            upTarget = upFocusTarget,
                        )
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) onFocusIndexChanged(index)
                        },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        PosterArtwork(
                            url = entry.effectiveBackdropUrl,
                            title = entry.displayTitle,
                            wide = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.55f to Color.Transparent,
                                        1f to Color.Black.copy(alpha = 0.72f),
                                    ),
                                ),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp),
                        ) {
                            if (entry.item.hdrFormat.isNotBlank()) {
                                val isDv = entry.item.hdrFormat.contains("DV", true) ||
                                    entry.item.hdrFormat.contains("Dolby", true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background((if (isDv) HarborColors.BadgeDv else HarborColors.BadgeHdr).copy(alpha = 0.90f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = entry.item.hdrFormat,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isDv) Color.White else Color.Black,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (entry.item.resolution.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(
                                            (if (entry.item.resolution == "4K") HarborColors.Badge4k else HarborColors.SurfaceHighlight)
                                                .copy(alpha = 0.90f),
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = entry.item.resolution,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (entry.item.resolution == "4K") Color(0xFF041422) else HarborColors.TextPrimary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        if (entry.isWatched) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Watched",
                                tint = HarborColors.Success,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .size(20.dp),
                            )
                        }

                        RatingBadgePill(
                            tmdbRating = entry.tmdbRating,
                            userRating = entry.myRating,
                            displayMode = ratingDisplayMode,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 8.dp, bottom = 8.dp),
                        )

                        val dur = formatDuration(entry.effectiveDurationMs)
                        if (dur.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = dur,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = HarborColors.TextPrimary,
                                )
                            }
                        }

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
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = entry.displayTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = HarborColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subLine = listOfNotNull(
                    entry.displayYear?.toString(),
                    entry.item.videoCodec.takeIf { it.isNotBlank() },
                    entry.item.audioCodec.takeIf { it.isNotBlank() },
                ).joinToString(" • ")
                if (subLine.isNotBlank()) {
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = HarborColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailedSplitListView(
    items: List<MediaItemWithDetails>,
    ratingDisplayMode: RatingDisplayMode,
    initialFocusIndex: Int,
    targetFocusIndex: Int?,
    targetItemFocusRequester: FocusRequester?,
    focusRequestNonce: Int,
    leftFocusTarget: FocusRequester?,
    upFocusTarget: FocusRequester?,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedTargetIdx = (targetFocusIndex ?: initialFocusIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    var focusedIndex by remember(items.size) { mutableIntStateOf(resolvedTargetIdx) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = resolvedTargetIdx)
    var initialScrollSynced by remember { mutableStateOf(false) }

    LaunchedEffect(resolvedTargetIdx, items.size) {
        if (!initialScrollSynced && items.isNotEmpty() && resolvedTargetIdx > 0) {
            initialScrollSynced = true
            focusedIndex = resolvedTargetIdx
            listState.scrollToItem(resolvedTargetIdx)
        }
    }

    LaunchedEffect(focusRequestNonce, targetFocusIndex, items.size) {
        if (focusRequestNonce > 0 && items.isNotEmpty() && targetItemFocusRequester != null) {
            listState.scrollToItem(resolvedTargetIdx)
            targetItemFocusRequester.requestFocusWithRetry()
        }
    }

    val activeItem = items.getOrElse(focusedIndex) { items.first() }

    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(8.dp),
            modifier = Modifier
                .weight(0.46f)
                .fillMaxHeight()
                .let {
                    if (targetItemFocusRequester != null) it.focusRestorer(targetItemFocusRequester)
                    else it.focusRestorer()
                }
                .focusGroup(),
        ) {
            itemsIndexed(items, key = { _, it -> it.item.fingerprint }) { index, entry ->
                val isSelected = index == focusedIndex
                Surface(
                    onClick = { onItemClick(index, entry) },
                    onLongClick = { onItemLongClick(entry) },
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isSelected) HarborColors.SurfaceElevated else HarborColors.Surface,
                        focusedContainerColor = HarborColors.SurfaceHighlight,
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isSelected) 1f else 0f)
                        .let {
                            if (index == resolvedTargetIdx && targetItemFocusRequester != null) {
                                it.focusRequester(targetItemFocusRequester)
                            } else {
                                it
                            }
                        }
                        .listEdgeProperties(
                            index = index,
                            totalCount = items.size,
                            leftTarget = leftFocusTarget,
                            upTarget = upFocusTarget,
                            blockRight = true,
                        )
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                focusedIndex = index
                                onFocusIndexChanged(index)
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.displayTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = HarborColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = buildString {
                                entry.displayYear?.let { append(it) }
                                val dur = formatDuration(entry.effectiveDurationMs)
                                if (dur.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(dur)
                                }
                                if (entry.item.resolution.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(entry.item.resolution)
                                }
                            }
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = HarborColors.TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RatingBadgePill(
                                tmdbRating = entry.tmdbRating,
                                userRating = entry.myRating,
                                displayMode = ratingDisplayMode,
                            )
                            if (entry.isWatched) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = "Watched",
                                    tint = HarborColors.Success,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right Kodi preview pane (non-focusable; D-pad Right is clamped on the list)
        Box(
            modifier = Modifier
                .weight(0.54f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(HarborColors.Surface)
                .padding(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PosterArtwork(
                        url = activeItem.effectivePosterUrl,
                        title = activeItem.displayTitle,
                        modifier = Modifier
                            .width(126.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = activeItem.displayTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = HarborColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val metaLine = listOfNotNull(
                            activeItem.displayYear?.toString(),
                            formatDuration(activeItem.effectiveDurationMs).takeIf { it.isNotBlank() },
                            activeItem.metadata?.rating?.takeIf { it > 0f }?.let { "TMDB ${String.format(Locale.US, "%.1f", it)}" },
                            activeItem.myRating?.let { "My ★ ${String.format(Locale.US, "%.1f", it)}" },
                        ).joinToString("  •  ")
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.bodyMedium,
                                color = HarborColors.Cyan,
                            )
                        }
                        HdrAndCodecBadges(activeItem)
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = activeItem.metadata?.overview?.ifBlank { activeItem.item.title } ?: activeItem.item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = HarborColors.TextSecondary,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun PosterArtwork(
    url: String,
    title: String,
    wide: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier.background(HarborColors.SurfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isBlank()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = HarborColors.TextMuted,
                    modifier = Modifier.size(34.dp),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = HarborColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            val request = remember(url, wide) {
                ImageRequest.Builder(context)
                    .data(url)
                    .size(if (wide) 540 else 360, if (wide) 304 else 540)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
