package com.harbor.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.PlaylistWithCount
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.db.ViewPreferenceEntity
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.components.ConfirmActionDialog
import com.harbor.tv.ui.components.HarborTextField
import com.harbor.tv.ui.components.HoldActionMenuDialog
import com.harbor.tv.ui.components.HoldMenuAction
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.MediaLibraryView
import com.harbor.tv.ui.components.ViewModeSwitcherButton
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.launch

private enum class SmartListKind(val id: String, val label: String) {
    RECENTLY_PLAYED("smart:recent", "Recently Played"),
    UNWATCHED("smart:unwatched", "Unwatched"),
    HDR_4K("smart:hdr4k", "4K HDR / DV"),
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit = {},
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val userPlaylists by viewModel.playlists.collectAsState()
    val recentlyPlayed by viewModel.recentlyPlayedSmart.collectAsState()
    val unwatched by viewModel.unwatchedSmart.collectAsState()
    val hdr4k by viewModel.hdr4kSmart.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val libraryActions = rememberLibraryActionState()

    var selectedId by remember { mutableStateOf(SmartListKind.RECENTLY_PLAYED.id) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var playlistMenuTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var deletePlaylistTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var rightPaneFocused by remember { mutableStateOf(false) }

    val sidebarFocusRequester = primaryFocusRequester
    val rightPaneEntryRequester = remember { FocusRequester() }
    val rightHeaderFocusRequester = remember { FocusRequester() }
    val rightPrimaryFocusRequester = remember { FocusRequester() }

    val anyDialogOpen = libraryActions.hasActiveDialog ||
        showCreateDialog ||
        renameTarget != null ||
        playlistMenuTarget != null ||
        deletePlaylistTarget != null

    BackHandler(enabled = rightPaneFocused && !anyDialogOpen) {
        scope.launch { sidebarFocusRequester.requestFocusWithRetry() }
    }

    val selectedPlaylist = userPlaylists.firstOrNull { it.playlist.id == selectedId }
    val userEntries by remember(selectedPlaylist?.playlist?.id) {
        val pid = selectedPlaylist?.playlist?.id
        if (pid != null) viewModel.observePlaylistEntries(pid)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val activeItems: List<MediaItemWithDetails> = when (selectedId) {
        SmartListKind.RECENTLY_PLAYED.id -> recentlyPlayed
        SmartListKind.UNWATCHED.id -> unwatched
        SmartListKind.HDR_4K.id -> hdr4k
        else -> userEntries
    }

    val screenKey = "playlist:$selectedId"
    val prefOrNull by remember(screenKey, settings.defaultPlaylistsViewMode) {
        viewModel.observeViewPref(screenKey, settings.defaultPlaylistsViewMode)
    }.collectAsState(initial = null)
    val prefLoaded = prefOrNull != null
    val pref = prefOrNull ?: ViewPreferenceEntity(screenKey, viewMode = settings.defaultPlaylistsViewMode.id)
    val viewMode = ViewMode.fromId(pref.viewMode)

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Left playlist list
        Column(
            modifier = Modifier
                .width(230.dp)
                .fillMaxSize()
                .focusRestorer(sidebarFocusRequester)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Playlists", style = MaterialTheme.typography.headlineMedium, color = HarborColors.TextPrimary)
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.focusProperties {
                        up = FocusRequester.Cancel
                        right = rightPaneEntryRequester
                    },
                ) { Text("+ New") }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                item {
                    Text("SMART LISTS", style = MaterialTheme.typography.labelMedium, color = HarborColors.TextMuted)
                }
                itemsIndexed(SmartListKind.entries, key = { _, s -> s.id }) { idx, smart ->
                    val count = when (smart) {
                        SmartListKind.RECENTLY_PLAYED -> recentlyPlayed.size
                        SmartListKind.UNWATCHED -> unwatched.size
                        SmartListKind.HDR_4K -> hdr4k.size
                    }
                    val isVeryLast = userPlaylists.isEmpty() && idx == SmartListKind.entries.lastIndex
                    PlaylistSidebarRow(
                        label = smart.label,
                        count = count,
                        selected = selectedId == smart.id,
                        onFocused = { selectedId = smart.id },
                        onClick = {
                            selectedId = smart.id
                            scope.launch { rightPaneEntryRequester.requestFocusWithRetry() }
                        },
                        modifier = Modifier
                            .let { if (selectedId == smart.id) it.focusRequester(sidebarFocusRequester) else it }
                            .focusProperties {
                                right = rightPaneEntryRequester
                                if (isVeryLast) down = FocusRequester.Cancel
                            },
                    )
                }

                item {
                    Spacer(Modifier.height(6.dp))
                    Text("CUSTOM LISTS", style = MaterialTheme.typography.labelMedium, color = HarborColors.TextMuted)
                }
                itemsIndexed(userPlaylists, key = { _, it -> it.playlist.id }) { idx, pl ->
                    val isVeryLast = idx == userPlaylists.lastIndex
                    PlaylistSidebarRow(
                        label = (if (pl.playlist.pinnedToHome) "★ " else "") + pl.playlist.name,
                        count = pl.itemCount,
                        selected = selectedId == pl.playlist.id,
                        onFocused = { selectedId = pl.playlist.id },
                        onClick = {
                            selectedId = pl.playlist.id
                            scope.launch { rightPaneEntryRequester.requestFocusWithRetry() }
                        },
                        onLongClick = { playlistMenuTarget = pl },
                        modifier = Modifier
                            .let { if (selectedId == pl.playlist.id) it.focusRequester(sidebarFocusRequester) else it }
                            .focusProperties {
                                right = rightPaneEntryRequester
                                if (isVeryLast) down = FocusRequester.Cancel
                            },
                    )
                }
            }
        }

        // Right playlist content — keyed by selectedId for clean focusRestorer isolation
        key(selectedId) {
            val rightFallbackRequester = if (activeItems.isNotEmpty()) rightPrimaryFocusRequester else rightHeaderFocusRequester
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .focusRequester(rightPaneEntryRequester)
                    .focusRestorer(rightFallbackRequester)
                    .focusGroup()
                    .onFocusChanged { rightPaneFocused = it.hasFocus },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val title = selectedPlaylist?.playlist?.name
                        ?: SmartListKind.entries.firstOrNull { it.id == selectedId }?.label
                        ?: "Playlist"
                    Text(
                        text = "$title (${activeItems.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = HarborColors.TextPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val playAllIsLeftmost = activeItems.isNotEmpty()
                        val pinIsLeftmost = !playAllIsLeftmost && selectedPlaylist != null
                        val viewModeIsLeftmost = !playAllIsLeftmost && !pinIsLeftmost

                        if (activeItems.isNotEmpty()) {
                            Button(
                                onClick = { onPlay(PlaybackRequest(activeItems, 0, resume = true, isPlaylist = true)) },
                                modifier = Modifier
                                    .focusRequester(rightHeaderFocusRequester)
                                    .focusProperties {
                                        left = sidebarFocusRequester
                                        up = FocusRequester.Cancel
                                    },
                            ) {
                                Text("Play All")
                            }
                        }
                        selectedPlaylist?.let { pl ->
                            FilterChip(
                                selected = pl.playlist.pinnedToHome,
                                onClick = { viewModel.togglePinPlaylist(pl.playlist.id, !pl.playlist.pinnedToHome) },
                                modifier = Modifier
                                    .let { if (pinIsLeftmost) it.focusRequester(rightHeaderFocusRequester) else it }
                                    .focusProperties {
                                        up = FocusRequester.Cancel
                                        if (pinIsLeftmost) left = sidebarFocusRequester
                                    },
                            ) { Text("Pin to Home") }
                            OutlinedButton(
                                onClick = { renameTarget = pl.playlist.id to pl.playlist.name },
                                modifier = Modifier.containFocusEdges(blockUp = true),
                            ) {
                                Text("Rename")
                            }
                            OutlinedButton(
                                onClick = { deletePlaylistTarget = pl },
                                modifier = Modifier.containFocusEdges(blockUp = true),
                            ) { Text("Delete") }
                        }
                        ViewModeSwitcherButton(
                            currentMode = viewMode,
                            onSelectMode = { viewModel.updateViewMode(screenKey, it) },
                            modifier = Modifier
                                .let { if (viewModeIsLeftmost) it.focusRequester(rightHeaderFocusRequester) else it }
                                .focusProperties {
                                    up = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                    if (viewModeIsLeftmost) left = sidebarFocusRequester
                                    if (activeItems.isEmpty()) down = FocusRequester.Cancel
                                },
                        )
                    }
                }

                MediaLibraryView(
                    items = activeItems,
                    viewMode = viewMode,
                    initialFocusIndex = pref.lastFocusedIndex,
                    onFocusIndexChanged = { if (prefLoaded) viewModel.updateFocusIndex(screenKey, it) },
                    onItemClick = { idx, _ -> onPlay(PlaybackRequest(activeItems, idx, resume = true, isPlaylist = true)) },
                    onItemLongClick = { item ->
                        libraryActions.openMediaMenu(
                            item = item,
                            queue = activeItems,
                            customPlaylistId = selectedPlaylist?.playlist?.id,
                            onPlayOverride = { resume ->
                                onPlay(PlaybackRequest(activeItems, activeItems.indexOf(item).coerceAtLeast(0), resume, isPlaylist = true))
                            },
                        )
                    },
                    ratingDisplayMode = settings.ratingDisplayMode,
                    targetFocusIndex = pref.lastFocusedIndex,
                    targetItemFocusRequester = rightPrimaryFocusRequester,
                    leftFocusTarget = sidebarFocusRequester,
                    upFocusTarget = rightHeaderFocusRequester,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "Create Playlist",
            initialName = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showCreateDialog = false
            },
        )
    }

    renameTarget?.let { (id, currentName) ->
        PlaylistNameDialog(
            title = "Rename Playlist",
            initialName = currentName,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                viewModel.renamePlaylist(id, newName)
                renameTarget = null
            },
        )
    }

    playlistMenuTarget?.let { pl ->
        val pinned = pl.playlist.pinnedToHome
        val actions = buildList {
            if (pl.playlist.id == selectedId && activeItems.isNotEmpty()) {
                add(
                    HoldMenuAction(
                        id = "play_all",
                        label = "Play All",
                        icon = Icons.Default.PlayArrow,
                        onClick = { onPlay(PlaybackRequest(activeItems, 0, resume = true, isPlaylist = true)) },
                    ),
                )
            }
            add(
                HoldMenuAction(
                    id = "pin",
                    label = if (pinned) "Unpin from Home" else "Pin to Home",
                    icon = Icons.Default.PushPin,
                    onClick = { viewModel.togglePinPlaylist(pl.playlist.id, !pinned) },
                ),
            )
            add(
                HoldMenuAction(
                    id = "rename",
                    label = "Rename Playlist",
                    icon = Icons.Default.Edit,
                    onClick = { renameTarget = pl.playlist.id to pl.playlist.name },
                ),
            )
            add(
                HoldMenuAction(
                    id = "delete",
                    label = "Delete Playlist",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { deletePlaylistTarget = pl },
                ),
            )
        }
        HoldActionMenuDialog(
            title = pl.playlist.name,
            subtitle = "${pl.itemCount} item(s)",
            actions = actions,
            onDismiss = { playlistMenuTarget = null },
        )
    }

    deletePlaylistTarget?.let { pl ->
        ConfirmActionDialog(
            title = "Delete Playlist?",
            message = "Delete custom playlist \"${pl.playlist.name}\"? Your media files and metadata will stay untouched.",
            confirmLabel = "Delete",
            destructive = true,
            defaultFocusCancel = true,
            onConfirm = {
                viewModel.deletePlaylist(pl.playlist.id)
                if (selectedId == pl.playlist.id) {
                    selectedId = SmartListKind.RECENTLY_PLAYED.id
                    scope.launch { sidebarFocusRequester.requestFocusWithRetry() }
                }
            },
            onDismiss = { deletePlaylistTarget = null },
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
private fun PlaylistSidebarRow(
    label: String,
    count: Int,
    selected: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) HarborColors.SurfaceElevated else HarborColors.Surface,
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(10.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = HarborColors.TextPrimary)
            Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = HarborColors.Cyan)
        }
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 400.dp, max = 520.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            HarborTextField(
                value = name,
                onValueChange = { name = it },
                label = "Playlist Name",
                modifier = Modifier.focusRequester(firstFocus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }) { Text("Save") }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}
