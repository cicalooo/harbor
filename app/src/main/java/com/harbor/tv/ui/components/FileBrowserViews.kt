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
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Movie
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
import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.player.VideoThumbRequest
import com.harbor.tv.ui.theme.HarborColors
import java.util.Locale

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.0f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

@Composable
fun FileBrowserViewModeSwitcherButton(
    currentMode: FileBrowserViewMode,
    onSelectMode: (FileBrowserViewMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val nextMode = FileBrowserViewMode.entries[(currentMode.ordinal + 1) % FileBrowserViewMode.entries.size]
    val icon = when (currentMode) {
        FileBrowserViewMode.LIST -> Icons.AutoMirrored.Filled.List
        FileBrowserViewMode.DETAILS -> Icons.AutoMirrored.Filled.ViewSidebar
        FileBrowserViewMode.TILES -> Icons.Default.GridView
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
fun RawVideoThumbnail(
    item: MediaItemWithDetails,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val rawUrl = item.effectiveBackdropUrl
    val modelData: Any? = remember(item.item.fingerprint, item.item.uri, rawUrl, item.effectiveDurationMs) {
        when {
            rawUrl.isNotBlank() -> rawUrl
            item.item.uri.isNotBlank() -> VideoThumbRequest(
                fingerprint = item.item.fingerprint,
                uri = item.item.uri,
                durationMs = item.effectiveDurationMs,
            )
            else -> null
        }
    }

    Box(
        modifier = modifier.background(HarborColors.SurfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Movie,
            contentDescription = null,
            tint = HarborColors.TextMuted.copy(alpha = 0.55f),
            modifier = Modifier.size(22.dp),
        )
        if (modelData != null) {
            val imageRequest = remember(context, modelData) {
                ImageRequest.Builder(context)
                    .data(modelData)
                    .crossfade(120)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = item.item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun FileBrowserView(
    items: List<MediaItemWithDetails>,
    viewMode: FileBrowserViewMode,
    firstItemFocusRequester: FocusRequester?,
    initialFocusIndex: Int,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit = {},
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
                text = "No video files in this folder",
                style = MaterialTheme.typography.titleMedium,
                color = HarborColors.TextSecondary,
            )
        }
        return
    }

    val effectiveRequester = targetItemFocusRequester ?: firstItemFocusRequester

    when (viewMode) {
        FileBrowserViewMode.LIST -> FileListView(
            items = items,
            targetItemFocusRequester = effectiveRequester,
            targetFocusIndex = targetFocusIndex,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            initialFocusIndex = initialFocusIndex,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )

        FileBrowserViewMode.DETAILS -> FileDetailsSplitView(
            items = items,
            targetItemFocusRequester = effectiveRequester,
            targetFocusIndex = targetFocusIndex,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            initialFocusIndex = initialFocusIndex,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )

        FileBrowserViewMode.TILES -> FileTilesGridView(
            items = items,
            targetItemFocusRequester = effectiveRequester,
            targetFocusIndex = targetFocusIndex,
            focusRequestNonce = focusRequestNonce,
            leftFocusTarget = leftFocusTarget,
            upFocusTarget = upFocusTarget,
            initialFocusIndex = initialFocusIndex,
            onFocusIndexChanged = onFocusIndexChanged,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            modifier = modifier,
        )
    }
}

@Composable
private fun FileListView(
    items: List<MediaItemWithDetails>,
    targetItemFocusRequester: FocusRequester?,
    targetFocusIndex: Int?,
    focusRequestNonce: Int,
    leftFocusTarget: FocusRequester?,
    upFocusTarget: FocusRequester?,
    initialFocusIndex: Int,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedTargetIdx = (targetFocusIndex ?: initialFocusIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = resolvedTargetIdx)

    LaunchedEffect(focusRequestNonce, targetFocusIndex, items.size) {
        if (focusRequestNonce > 0 && items.isNotEmpty() && targetItemFocusRequester != null) {
            listState.scrollToItem(resolvedTargetIdx)
            targetItemFocusRequester.requestFocusWithRetry()
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .fillMaxSize()
            .let {
                if (targetItemFocusRequester != null) it.focusRestorer(targetItemFocusRequester)
                else it.focusRestorer()
            }
            .focusGroup(),
    ) {
        itemsIndexed(
            items,
            key = { idx, it -> "${it.item.fingerprint}_${it.item.objectId.ifBlank { it.item.relativePath }}_$idx" },
        ) { index, entry ->
            var focused by remember { mutableStateOf(false) }
            val filename = entry.item.title.ifBlank { entry.displayTitle }
            val sizeLabel = formatFileSize(entry.item.fileSizeBytes)
            val durLabel = formatDuration(entry.effectiveDurationMs)

            Surface(
                onClick = { onItemClick(index, entry) },
                onLongClick = { onItemLongClick(entry) },
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = HarborColors.Surface,
                    focusedContainerColor = HarborColors.SurfaceHighlight,
                ),
                border = ClickableSurfaceDefaults.border(
                    focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (focused) 1f else 0f)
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
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onFocusIndexChanged(index)
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(36.dp)
                            .clip(RoundedCornerShape(5.dp)),
                    ) {
                        RawVideoThumbnail(item = entry, modifier = Modifier.fillMaxSize())
                        if (entry.progressFraction > 0.01f && !entry.isWatched) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .height(3.dp)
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

                    Text(
                        text = filename,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = HarborColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (entry.item.hdrFormat.isNotBlank()) {
                            TechBadge(
                                label = entry.item.hdrFormat,
                                color = HarborColors.BadgeHdr,
                                textColor = Color.Black,
                            )
                        } else if (entry.item.resolution.isNotBlank()) {
                            TechBadge(label = entry.item.resolution)
                        }
                        if (sizeLabel.isNotBlank()) {
                            Text(
                                text = sizeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = HarborColors.TextSecondary,
                            )
                        }
                        if (durLabel.isNotBlank()) {
                            Text(
                                text = durLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = HarborColors.Cyan,
                            )
                        }
                        if (entry.isWatched) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Watched",
                                tint = HarborColors.Success,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileDetailsSplitView(
    items: List<MediaItemWithDetails>,
    targetItemFocusRequester: FocusRequester?,
    targetFocusIndex: Int?,
    focusRequestNonce: Int,
    leftFocusTarget: FocusRequester?,
    upFocusTarget: FocusRequester?,
    initialFocusIndex: Int,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedTargetIdx = (targetFocusIndex ?: initialFocusIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    var focusedIdx by remember(items.size) { mutableIntStateOf(resolvedTargetIdx) }
    val selected = items.getOrNull(focusedIdx) ?: items.first()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = resolvedTargetIdx)

    LaunchedEffect(focusRequestNonce, targetFocusIndex, items.size) {
        if (focusRequestNonce > 0 && items.isNotEmpty() && targetItemFocusRequester != null) {
            listState.scrollToItem(resolvedTargetIdx)
            targetItemFocusRequester.requestFocusWithRetry()
        }
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(4.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight()
                .let {
                    if (targetItemFocusRequester != null) it.focusRestorer(targetItemFocusRequester)
                    else it.focusRestorer()
                }
                .focusGroup(),
        ) {
            itemsIndexed(
            items,
            key = { idx, it -> "${it.item.fingerprint}_${it.item.objectId.ifBlank { it.item.relativePath }}_$idx" },
        ) { index, entry ->
                var focused by remember { mutableStateOf(false) }
                val isCurrent = index == focusedIdx
                Surface(
                    onClick = { onItemClick(index, entry) },
                    onLongClick = { onItemLongClick(entry) },
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isCurrent) HarborColors.SurfaceElevated else HarborColors.Surface,
                        focusedContainerColor = HarborColors.SurfaceHighlight,
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (focused) 1f else 0f)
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
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) {
                                focusedIdx = index
                                onFocusIndexChanged(index)
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.item.title.ifBlank { entry.displayTitle },
                            style = MaterialTheme.typography.bodyLarge,
                            color = HarborColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        val rightMeta = listOfNotNull(
                            formatFileSize(entry.item.fileSizeBytes).takeIf { it.isNotBlank() },
                            formatDuration(entry.effectiveDurationMs).takeIf { it.isNotBlank() },
                        ).joinToString(" • ")
                        if (rightMeta.isNotBlank()) {
                            Text(
                                text = rightMeta,
                                style = MaterialTheme.typography.labelMedium,
                                color = HarborColors.Cyan,
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(HarborColors.Surface)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp)),
            ) {
                RawVideoThumbnail(item = selected, modifier = Modifier.fillMaxSize())
                if (selected.progressFraction > 0.01f && !selected.isWatched) {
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
                                .fillMaxWidth(selected.progressFraction)
                                .background(HarborColors.Cyan),
                        )
                    }
                }
            }

            Text(
                text = selected.item.title.ifBlank { selected.displayTitle },
                style = MaterialTheme.typography.titleLarge,
                color = HarborColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            HdrAndCodecBadges(selected)

            val metaParts = listOfNotNull(
                selected.item.container.takeIf { it.isNotBlank() }?.uppercase(Locale.US),
                formatFileSize(selected.item.fileSizeBytes).takeIf { it.isNotBlank() },
                formatDuration(selected.effectiveDurationMs).takeIf { it.isNotBlank() },
                if (selected.hasResume) "Resume ${formatDuration(selected.playbackState?.positionMs ?: 0L)}" else null,
            ).joinToString("  •  ")
            if (metaParts.isNotBlank()) {
                Text(metaParts, style = MaterialTheme.typography.bodyMedium, color = HarborColors.Cyan)
            }

            if (selected.item.relativePath.isNotBlank()) {
                Text(
                    text = selected.item.relativePath,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HarborColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FileTilesGridView(
    items: List<MediaItemWithDetails>,
    targetItemFocusRequester: FocusRequester?,
    targetFocusIndex: Int?,
    focusRequestNonce: Int,
    leftFocusTarget: FocusRequester?,
    upFocusTarget: FocusRequester?,
    initialFocusIndex: Int,
    onFocusIndexChanged: (Int) -> Unit,
    onItemClick: (Int, MediaItemWithDetails) -> Unit,
    onItemLongClick: (MediaItemWithDetails) -> Unit,
    modifier: Modifier = Modifier,
) {
    val resolvedTargetIdx = (targetFocusIndex ?: initialFocusIndex).coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = resolvedTargetIdx)

    LaunchedEffect(focusRequestNonce, targetFocusIndex, items.size) {
        if (focusRequestNonce > 0 && items.isNotEmpty() && targetItemFocusRequester != null) {
            gridState.scrollToItem(resolvedTargetIdx)
            targetItemFocusRequester.requestFocusWithRetry()
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        state = gridState,
        contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .let {
                if (targetItemFocusRequester != null) it.focusRestorer(targetItemFocusRequester)
                else it.focusRestorer()
            }
            .focusGroup(),
    ) {
        itemsIndexed(
            items,
            key = { idx, it -> "${it.item.fingerprint}_${it.item.objectId.ifBlank { it.item.relativePath }}_$idx" },
        ) { index, entry ->
            var focused by remember { mutableStateOf(false) }
            val filename = entry.item.title.ifBlank { entry.displayTitle }
            val sizeLabel = formatFileSize(entry.item.fileSizeBytes)
            val durLabel = formatDuration(entry.effectiveDurationMs)

            Column(modifier = Modifier.zIndex(if (focused) 1f else 0f)) {
                Card(
                    onClick = { onItemClick(index, entry) },
                    onLongClick = { onItemLongClick(entry) },
                    shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
                    scale = CardDefaults.scale(focusedScale = 1.03f),
                    border = CardDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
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
                            columns = 4,
                            leftTarget = leftFocusTarget,
                            upTarget = upFocusTarget,
                        )
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) onFocusIndexChanged(index)
                        },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        RawVideoThumbnail(item = entry, modifier = Modifier.fillMaxSize())
                        val topBadge = entry.item.hdrFormat.ifBlank { entry.item.resolution }
                        if (topBadge.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(topBadge, style = MaterialTheme.typography.labelMedium, color = HarborColors.Cyan)
                            }
                        }
                        val bottomPill = listOfNotNull(
                            sizeLabel.takeIf { it.isNotBlank() },
                            durLabel.takeIf { it.isNotBlank() },
                        ).joinToString(" • ")
                        if (bottomPill.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.Black.copy(alpha = 0.74f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(bottomPill, style = MaterialTheme.typography.labelMedium, color = HarborColors.TextPrimary)
                            }
                        }
                        if (entry.progressFraction > 0.01f && !entry.isWatched) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .height(3.dp)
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
                Spacer(Modifier.height(5.dp))
                Text(
                    text = filename,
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
