package com.harbor.tv.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.documentfile.provider.DocumentFile
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.LibraryContentType
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.data.db.ViewPreferenceEntity
import com.harbor.tv.sources.BrowseNode
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.PlaybackRequest
import com.harbor.tv.ui.SourcesFocusMemory
import com.harbor.tv.ui.components.AddSmbShareDialog
import com.harbor.tv.ui.components.AddSourcePickerDialog
import com.harbor.tv.ui.components.AddUpnpUrlDialog
import com.harbor.tv.ui.components.ConfirmActionDialog
import com.harbor.tv.ui.components.EditSourceWolDialog
import com.harbor.tv.ui.components.FileBrowserView
import com.harbor.tv.ui.components.FileBrowserViewModeSwitcherButton
import com.harbor.tv.ui.components.HoldActionMenuDialog
import com.harbor.tv.ui.components.HoldMenuAction
import com.harbor.tv.ui.components.LibraryActionHost
import com.harbor.tv.ui.components.ManageSourcesDialog
import com.harbor.tv.ui.components.MarkFolderContentDialog
import com.harbor.tv.ui.components.RenameItemDialog
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.rememberLibraryActionState
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The rail shows this page while the highlight passes it; scanning or waking a NAS waits until it stays. */
private const val PASSING_BY_MS = 450L

@Composable
fun SourcesScreen(
    viewModel: HarborViewModel,
    onPlay: (PlaybackRequest) -> Unit,
    onAddToPlaylistRequest: (MediaItemWithDetails) -> Unit,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources by viewModel.sources.collectAsState()
    val libraryFolders by viewModel.libraryFolders.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val ui by viewModel.sourcesUi.collectAsState()

    val libraryActions = rememberLibraryActionState()
    var showAddPicker by remember { mutableStateOf(false) }
    var showUpnpUrlDialog by remember { mutableStateOf(false) }
    var showSmbDialog by remember { mutableStateOf(false) }
    var showManageDialog by remember { mutableStateOf(false) }
    var wolEditTarget by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var smbEditTarget by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var sourceMenuTarget by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var sourceDeleteTarget by remember { mutableStateOf<MediaSourceEntity?>(null) }
    var markingTarget by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    var folderMenuTarget by remember { mutableStateOf<BrowseNode.Folder?>(null) }
    var folderPinTarget by remember { mutableStateOf<BrowseNode.Folder?>(null) }
    var folderRenameTarget by remember { mutableStateOf<BrowseNode.Folder?>(null) }
    var folderDeleteTarget by remember { mutableStateOf<BrowseNode.Folder?>(null) }
    var rightPaneFocused by remember { mutableStateOf(false) }
    var awaitingRightFocus by remember { mutableStateOf(false) }
    var fileBrowserFocusNonce by remember { mutableIntStateOf(0) }

    val leftPaneFocusRequester = primaryFocusRequester
    val rightPaneEntryRequester = remember { FocusRequester() }
    val rightHeaderFocusRequester = remember { FocusRequester() }
    val targetRightItemFocusRequester = remember { FocusRequester() }
    val folderChipsFocusRequester = remember { FocusRequester() }
    val folderListState = rememberLazyListState()
    val folderChipsState = rememberLazyListState()

    val safPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val label = DocumentFile.fromTreeUri(context, uri)?.name ?: "SAF Folder"
            awaitingRightFocus = true
            viewModel.registerSafTree(uri, label)
        }
    }

    LaunchedEffect(Unit) {
        delay(PASSING_BY_MS)
        viewModel.refreshUsbVolumes()
        if (sources.none { it.type == SourceType.UPNP }) {
            viewModel.scanUpnp()
        }
    }

    val upnpSources = remember(sources) { sources.filter { it.type == SourceType.UPNP } }
    val smbSources = remember(sources) { sources.filter { it.type == SourceType.SMB } }
    val networkSources = remember(upnpSources, smbSources) { upnpSources + smbSources }
    val hasAnySources = upnpSources.isNotEmpty() || smbSources.isNotEmpty() || ui.usbVolumes.isNotEmpty()

    // Auto-select first available source once on initial entry if none active yet (avoid reopening after closeSourceBrowser)
    var didInitialAutoOpen by remember { mutableStateOf(false) }
    LaunchedEffect(sources, ui.usbVolumes) {
        if (!didInitialAutoOpen && ui.activeSource == null) {
            delay(PASSING_BY_MS)
            val firstNetwork = sources.firstOrNull()
            val firstUsb = ui.usbVolumes.firstOrNull()
            when {
                firstNetwork != null -> {
                    didInitialAutoOpen = true
                    viewModel.openSource(firstNetwork)
                }
                firstUsb != null -> {
                    didInitialAutoOpen = true
                    viewModel.openUsbVolume(firstUsb)
                }
            }
        }
    }

    val activeSource = ui.activeSource
    val currentFolderId = ui.folderStack.lastOrNull()?.first.orEmpty()
    val currentFolderPath = ui.folderStack.joinToString(" / ") { it.second }
    val folders = remember(ui.nodes) { ui.nodes.filterIsInstance<BrowseNode.Folder>() }
    val videos = remember(ui.nodes) { ui.nodes.filterIsInstance<BrowseNode.VideoFile>().map { it.item } }
    val canGoUp = ui.folderStack.size > 1

    val restoreFolderIdx = remember(
        folders,
        activeSource?.id,
        currentFolderId,
        ui.pendingRestoreNodeId,
        ui.folderFocusMemory,
    ) {
        if (folders.isEmpty() || activeSource == null) {
            0
        } else {
            val targetId = SourcesFocusMemory.resolveRestoreChildId(
                pendingRestoreNodeId = ui.pendingRestoreNodeId,
                memory = ui.folderFocusMemory,
                sourceId = activeSource.id,
                folderId = currentFolderId,
            )
            val found = if (targetId != null) folders.indexOfFirst { it.id == targetId } else -1
            if (found >= 0) found else 0
        }
    }

    val rightScreenKey = if (activeSource != null) "source:${activeSource.id}:$currentFolderId" else ""
    val rightPrefKey = rightScreenKey.ifBlank { "source:none" }
    val rightPrefOrNull by remember(rightPrefKey, settings.defaultSourcesViewMode) {
        viewModel.observeFileBrowserViewPref(rightPrefKey, settings.defaultSourcesViewMode)
    }.collectAsState(initial = null)
    val rightPrefLoaded = rightPrefOrNull != null
    val rightPref = rightPrefOrNull ?: ViewPreferenceEntity(rightScreenKey, viewMode = settings.defaultSourcesViewMode.id)

    // Keep focus anchored on the right header while loading so it cannot escape to top-right or left rail
    LaunchedEffect(ui.isBrowsing) {
        if (ui.isBrowsing && (rightPaneFocused || awaitingRightFocus)) {
            rightHeaderFocusRequester.requestFocusWithRetry()
        }
    }

    // Perform deterministic right-pane focus transfer ONLY on explicit folder/source transitions
    LaunchedEffect(ui.browseGeneration, awaitingRightFocus) {
        if (!awaitingRightFocus || ui.isBrowsing || activeSource == null) return@LaunchedEffect
        when {
            folders.isNotEmpty() && videos.isEmpty() -> {
                val listTargetIdx = (if (canGoUp) 1 else 0) + restoreFolderIdx
                folderListState.scrollToItem(listTargetIdx)
                targetRightItemFocusRequester.requestFocusWithRetry()
            }
            folders.isNotEmpty() && videos.isNotEmpty() -> {
                folderChipsState.scrollToItem(restoreFolderIdx)
                targetRightItemFocusRequester.requestFocusWithRetry()
            }
            videos.isNotEmpty() -> {
                fileBrowserFocusNonce++
            }
            else -> {
                rightHeaderFocusRequester.requestFocusWithRetry()
            }
        }
        awaitingRightFocus = false
        viewModel.clearPendingRestoreNodeId()
    }

    val anyDialogOpen = libraryActions.hasActiveDialog ||
        showAddPicker || showUpnpUrlDialog || showSmbDialog || showManageDialog ||
        wolEditTarget != null || smbEditTarget != null || sourceMenuTarget != null || sourceDeleteTarget != null ||
        markingTarget != null || folderMenuTarget != null || folderPinTarget != null ||
        folderRenameTarget != null || folderDeleteTarget != null

    BackHandler(enabled = rightPaneFocused && activeSource != null && !anyDialogOpen) {
        if (canGoUp) {
            awaitingRightFocus = true
            viewModel.navigateUpFolder()
        } else {
            scope.launch { leftPaneFocusRequester.requestFocusWithRetry() }
        }
    }

    val firstSidebarItemId = when {
        upnpSources.isNotEmpty() -> upnpSources.first().id
        smbSources.isNotEmpty() -> smbSources.first().id
        ui.usbVolumes.isNotEmpty() -> ui.usbVolumes.first().id
        else -> null
    }
    val activeSourceInSidebar = activeSource != null && (
        upnpSources.any { it.id == activeSource.id } ||
            smbSources.any { it.id == activeSource.id } ||
            ui.usbVolumes.any { it.id == activeSource.id }
        )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Left Source Tree Pane
        Column(
            modifier = Modifier
                .width(235.dp)
                .fillMaxHeight()
                .focusRestorer(leftPaneFocusRequester)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Files & Sources",
                style = MaterialTheme.typography.headlineMedium,
                color = HarborColors.TextPrimary,
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                modifier = Modifier.weight(1f),
            ) {
                item { SourceSectionHeader("UPnP / DLNA") }
                if (upnpSources.isEmpty()) {
                    item { SourceEmptyHint("None discovered") }
                } else {
                    items(upnpSources, key = { it.id }) { src ->
                        val selected = activeSource?.id == src.id
                        val isAnchor = selected || (!activeSourceInSidebar && src.id == firstSidebarItemId)
                        SourceSidebarRow(
                            icon = Icons.Default.CastConnected,
                            title = src.name,
                            subtitle = src.host.ifBlank { src.baseUrl },
                            selected = selected,
                            onClick = {
                                if (selected && !ui.isBrowsing && ui.error == null && (folders.isNotEmpty() || videos.isNotEmpty())) {
                                    scope.launch { rightPaneEntryRequester.requestFocusWithRetry() }
                                } else {
                                    awaitingRightFocus = true
                                    viewModel.openSource(src)
                                }
                            },
                            onLongClick = { sourceMenuTarget = src },
                            modifier = Modifier
                                .let { if (isAnchor) it.focusRequester(leftPaneFocusRequester) else it }
                                .focusProperties {
                                    right = rightPaneEntryRequester
                                    if (src.id == firstSidebarItemId) up = FocusRequester.Cancel
                                },
                        )
                    }
                }

                item { SourceSectionHeader("SMB / NAS") }
                if (smbSources.isEmpty()) {
                    item { SourceEmptyHint("No SMB shares") }
                } else {
                    items(smbSources, key = { it.id }) { src ->
                        val selected = activeSource?.id == src.id
                        val isAnchor = selected || (!activeSourceInSidebar && src.id == firstSidebarItemId)
                        SourceSidebarRow(
                            icon = Icons.Default.Storage,
                            title = src.name,
                            subtitle = if (src.rootPath.isNotBlank()) "${src.host}/${src.shareName}/${src.rootPath}" else "${src.host}/${src.shareName}",
                            selected = selected,
                            onClick = {
                                if (selected && !ui.isBrowsing && ui.error == null && (folders.isNotEmpty() || videos.isNotEmpty())) {
                                    scope.launch { rightPaneEntryRequester.requestFocusWithRetry() }
                                } else {
                                    awaitingRightFocus = true
                                    viewModel.openSource(src)
                                }
                            },
                            onLongClick = { sourceMenuTarget = src },
                            modifier = Modifier
                                .let { if (isAnchor) it.focusRequester(leftPaneFocusRequester) else it }
                                .focusProperties {
                                    right = rightPaneEntryRequester
                                    if (src.id == firstSidebarItemId) up = FocusRequester.Cancel
                                },
                        )
                    }
                }

                item { SourceSectionHeader("USB & LOCAL") }
                if (ui.usbVolumes.isEmpty()) {
                    item { SourceEmptyHint("No USB drives detected") }
                } else {
                    items(ui.usbVolumes, key = { it.id }) { vol ->
                        val selected = activeSource?.id == vol.id
                        val isAnchor = selected || (!activeSourceInSidebar && vol.id == firstSidebarItemId)
                        SourceSidebarRow(
                            icon = Icons.Default.Usb,
                            title = vol.label,
                            subtitle = vol.rootPath ?: "SAF Folder",
                            selected = selected,
                            onClick = {
                                if (selected && !ui.isBrowsing && ui.error == null && (folders.isNotEmpty() || videos.isNotEmpty())) {
                                    scope.launch { rightPaneEntryRequester.requestFocusWithRetry() }
                                } else {
                                    awaitingRightFocus = true
                                    viewModel.openUsbVolume(vol)
                                }
                            },
                            modifier = Modifier
                                .let { if (isAnchor) it.focusRequester(leftPaneFocusRequester) else it }
                                .focusProperties {
                                    right = rightPaneEntryRequester
                                    if (vol.id == firstSidebarItemId) up = FocusRequester.Cancel
                                },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { showAddPicker = true },
                    modifier = Modifier
                        .weight(1f)
                        .let { if (!hasAnySources) it.focusRequester(leftPaneFocusRequester) else it }
                        .focusProperties {
                            down = FocusRequester.Cancel
                            if (!hasAnySources) up = FocusRequester.Cancel
                            if (networkSources.isEmpty()) right = rightPaneEntryRequester
                        },
                ) {
                    Text("+ Add")
                }
                if (networkSources.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { showManageDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .focusProperties {
                                down = FocusRequester.Cancel
                                right = rightPaneEntryRequester
                            },
                    ) {
                        Text("Manage")
                    }
                }
            }
        }

        // Crisp vertical divider
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(HarborColors.Border),
        )

        val rightFallbackRequester = if (!ui.isBrowsing && ui.wakingStatus == null && (folders.isNotEmpty() || videos.isNotEmpty())) {
            targetRightItemFocusRequester
        } else {
            rightHeaderFocusRequester
        }

        // Right Folder & File Browser Pane
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .focusRequester(rightPaneEntryRequester)
                .focusRestorer(rightFallbackRequester)
                .focusGroup()
                .onFocusChanged { rightPaneFocused = it.hasFocus },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (activeSource == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Select a server or USB drive on the left to browse and play files.",
                            style = MaterialTheme.typography.titleMedium,
                            color = HarborColors.TextSecondary,
                        )
                        Button(
                            onClick = { viewModel.scanUpnp() },
                            modifier = Modifier
                                .focusRequester(rightHeaderFocusRequester)
                                .focusProperties {
                                    left = leftPaneFocusRequester
                                    right = FocusRequester.Cancel
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                },
                        ) {
                            Text(if (ui.isScanningUpnp) "Scanning UPnP..." else "Scan UPnP / Beacon")
                        }
                    }
                }
            } else {
                val viewMode = FileBrowserViewMode.fromId(rightPref.viewMode)
                val markedByFolderId = remember(libraryFolders, activeSource.id) {
                    libraryFolders.filter { it.sourceId == activeSource.id }.associateBy { it.folderId }
                }
                val currentMark = markedByFolderId[currentFolderId]

                // Header bar (always mounted so rightHeaderFocusRequester never unmounts mid-load)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (canGoUp) {
                            OutlinedButton(
                                onClick = {
                                    awaitingRightFocus = true
                                    viewModel.navigateUpFolder()
                                },
                                modifier = Modifier
                                    .focusRequester(rightHeaderFocusRequester)
                                    .focusProperties {
                                        left = leftPaneFocusRequester
                                        up = FocusRequester.Cancel
                                    },
                            ) { Text("↑ Up") }
                        }
                        Text(
                            text = currentFolderPath.ifBlank { activeSource.name },
                            style = MaterialTheme.typography.titleLarge,
                            color = HarborColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                markingTarget = Triple(currentFolderId, currentFolderPath, currentMark?.contentType)
                            },
                            modifier = Modifier
                                .let { if (!canGoUp) it.focusRequester(rightHeaderFocusRequester) else it }
                                .focusProperties {
                                    up = FocusRequester.Cancel
                                    if (!canGoUp) left = leftPaneFocusRequester
                                },
                        ) {
                            Text(
                                currentMark?.let { "Marked: ${contentTypePillLabel(it.contentType)}" }
                                    ?: "Mark",
                            )
                        }
                        Button(
                            onClick = { viewModel.indexAndScrapeCurrentFolder() },
                            modifier = Modifier.containFocusEdges(blockUp = true),
                        ) { Text("Scrape") }
                        FileBrowserViewModeSwitcherButton(
                            currentMode = viewMode,
                            onSelectMode = { viewModel.updateFileBrowserViewMode(rightScreenKey, it) },
                            modifier = Modifier.containFocusEdges(blockUp = true, blockRight = true),
                        )
                    }
                }

                ui.error?.let { err ->
                    Text(err, color = HarborColors.Danger, style = MaterialTheme.typography.bodyMedium)
                }

                val waking = ui.wakingStatus
                when {
                    waking != null -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(
                                modifier = Modifier
                                    .background(HarborColors.SurfaceElevated, RoundedCornerShape(14.dp))
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("Waking NAS...", style = MaterialTheme.typography.titleLarge, color = HarborColors.Cyan)
                                Text(waking, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                                OutlinedButton(
                                    onClick = { viewModel.cancelWakingBrowse() },
                                    modifier = Modifier.focusProperties {
                                        left = leftPaneFocusRequester
                                        right = FocusRequester.Cancel
                                        down = FocusRequester.Cancel
                                    },
                                ) { Text("Cancel") }
                            }
                        }
                    }

                    ui.isBrowsing -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("Loading folder...", style = MaterialTheme.typography.titleMedium, color = HarborColors.TextSecondary)
                        }
                    }

                    folders.isNotEmpty() && videos.isEmpty() -> {
                        LazyColumn(
                            state = folderListState,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .focusGroup(),
                        ) {
                            if (canGoUp) {
                                item(key = "__parent__") {
                                    ParentFolderRow(
                                        onClick = {
                                            awaitingRightFocus = true
                                            viewModel.navigateUpFolder()
                                        },
                                        modifier = Modifier.focusProperties {
                                            left = leftPaneFocusRequester
                                            right = FocusRequester.Cancel
                                            up = rightHeaderFocusRequester
                                        },
                                    )
                                }
                            }
                            itemsIndexed(folders, key = { _, f -> f.id }) { idx, folder ->
                                val folderMark = markedByFolderId[folder.id]
                                val isLast = idx == folders.lastIndex
                                FolderRow(
                                    folder = folder,
                                    markedType = folderMark?.contentType,
                                    onClick = {
                                        awaitingRightFocus = true
                                        viewModel.openFolder(folder.id, folder.name)
                                    },
                                    onLongClick = { folderMenuTarget = folder },
                                    modifier = Modifier
                                        .let { if (idx == restoreFolderIdx) it.focusRequester(targetRightItemFocusRequester) else it }
                                        .focusProperties {
                                            left = leftPaneFocusRequester
                                            right = FocusRequester.Cancel
                                            if (idx == 0 && !canGoUp) up = rightHeaderFocusRequester
                                            if (isLast) down = FocusRequester.Cancel
                                        },
                                )
                            }
                        }
                    }

                    else -> {
                        if (folders.isNotEmpty()) {
                            LazyRow(
                                state = folderChipsState,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(folderChipsFocusRequester)
                                    .focusRestorer()
                                    .focusGroup(),
                            ) {
                                itemsIndexed(folders, key = { _, f -> f.id }) { idx, folder ->
                                    val folderMark = markedByFolderId[folder.id]
                                    FolderChipCard(
                                        folder = folder,
                                        markedType = folderMark?.contentType,
                                        onClick = {
                                            awaitingRightFocus = true
                                            viewModel.openFolder(folder.id, folder.name)
                                        },
                                        onLongClick = { folderMenuTarget = folder },
                                        modifier = Modifier
                                            .let { if (idx == restoreFolderIdx) it.focusRequester(targetRightItemFocusRequester) else it }
                                            .focusProperties {
                                                up = rightHeaderFocusRequester
                                                if (idx == 0) left = leftPaneFocusRequester
                                                if (idx == folders.lastIndex) right = FocusRequester.Cancel
                                            },
                                    )
                                }
                            }
                        }

                        FileBrowserView(
                            items = videos,
                            viewMode = viewMode,
                            firstItemFocusRequester = if (folders.isEmpty()) targetRightItemFocusRequester else null,
                            targetFocusIndex = rightPref.lastFocusedIndex,
                            targetItemFocusRequester = if (folders.isEmpty()) targetRightItemFocusRequester else null,
                            focusRequestNonce = fileBrowserFocusNonce,
                            leftFocusTarget = leftPaneFocusRequester,
                            upFocusTarget = if (folders.isNotEmpty()) folderChipsFocusRequester else rightHeaderFocusRequester,
                            initialFocusIndex = rightPref.lastFocusedIndex,
                            onFocusIndexChanged = { if (rightPrefLoaded && rightScreenKey.isNotBlank()) viewModel.updateFocusIndex(rightScreenKey, it) },
                            onItemClick = { idx, _ -> onPlay(PlaybackRequest(videos, idx, resume = true)) },
                            onItemLongClick = { item ->
                                libraryActions.openMediaMenu(
                                    item = item,
                                    queue = videos,
                                    smbSource = activeSource.takeIf { it.type == SourceType.SMB },
                                    onPlayOverride = { resume ->
                                        val startIdx = videos.indexOfFirst { it.item.fingerprint == item.item.fingerprint }.coerceAtLeast(0)
                                        onPlay(PlaybackRequest(videos, startIdx, resume = resume))
                                    },
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                folderMenuTarget?.let { folder ->
                    val folderMark = markedByFolderId[folder.id]
                    val folderFullPath = "$currentFolderPath / ${folder.name}"
                    val isSmb = activeSource.type == SourceType.SMB
                    val actions = buildList {
                        add(
                            HoldMenuAction(
                                id = "open",
                                label = "Open Folder",
                                icon = Icons.Default.FolderOpen,
                                onClick = {
                                    awaitingRightFocus = true
                                    viewModel.openFolder(folder.id, folder.name)
                                },
                            ),
                        )
                        add(
                            HoldMenuAction(
                                id = "mark",
                                label = if (folderMark != null) "Change Library Mark" else "Mark as Library Folder",
                                subtitle = "Tag as Films, TV Shows, or Auto-Sort for library scans",
                                badge = folderMark?.let { contentTypePillLabel(it.contentType) },
                                icon = Icons.Default.Bookmark,
                                onClick = { markingTarget = Triple(folder.id, folderFullPath, folderMark?.contentType) },
                            ),
                        )
                        add(
                            HoldMenuAction(
                                id = "scrape_folder",
                                label = "Scan & Scrape Folder",
                                subtitle = "Index videos & fetch TMDB metadata",
                                icon = Icons.Default.Search,
                                onClick = { viewModel.indexAndScrapeFolder(activeSource, folder.id, folderFullPath) },
                            ),
                        )
                        if (isSmb) {
                            add(
                                HoldMenuAction(
                                    id = "pin_source",
                                    label = "Pin as Source",
                                    subtitle = "Add this folder directly to the Sources sidebar",
                                    icon = Icons.Default.PushPin,
                                    onClick = { folderPinTarget = folder },
                                ),
                            )
                            add(
                                HoldMenuAction(
                                    id = "rename_folder",
                                    label = "Rename Folder on SMB",
                                    icon = Icons.Default.Edit,
                                    onClick = { folderRenameTarget = folder },
                                ),
                            )
                            add(
                                HoldMenuAction(
                                    id = "delete_folder",
                                    label = "Delete Folder from SMB",
                                    subtitle = "Permanently deletes folder & all contents",
                                    icon = Icons.Default.Delete,
                                    destructive = true,
                                    onClick = { folderDeleteTarget = folder },
                                ),
                            )
                        }
                    }
                    HoldActionMenuDialog(
                        title = folder.name,
                        subtitle = folderFullPath,
                        actions = actions,
                        onDismiss = { folderMenuTarget = null },
                    )
                }

                folderPinTarget?.let { folder ->
                    RenameItemDialog(
                        title = "Pin Folder as Source",
                        subtitle = "Adds //${activeSource.host}/${activeSource.shareName}/${folder.id} to Sources.",
                        initialValue = folder.name,
                        confirmLabel = "Pin Source",
                        onSave = { displayName -> viewModel.pinSmbFolderAsSource(activeSource, folder, displayName) },
                        onDismiss = { folderPinTarget = null },
                    )
                }

                folderRenameTarget?.let { folder ->
                    RenameItemDialog(
                        title = "Rename Folder on SMB",
                        subtitle = "//${activeSource.host}/${activeSource.shareName}/${folder.id}",
                        initialValue = folder.name,
                        onSave = { newName -> viewModel.renameSmbFolder(activeSource, folder, newName) },
                        onDismiss = { folderRenameTarget = null },
                    )
                }

                folderDeleteTarget?.let { folder ->
                    ConfirmActionDialog(
                        title = "Permanently Delete SMB Folder?",
                        message = "This will permanently delete folder \"${folder.id}\" and ALL files inside it from //${activeSource.host}/${activeSource.shareName}. This cannot be undone.",
                        confirmLabel = "Delete Folder",
                        destructive = true,
                        defaultFocusCancel = true,
                        onConfirm = { viewModel.deleteSmbFolder(activeSource, folder) },
                        onDismiss = { folderDeleteTarget = null },
                    )
                }

                markingTarget?.let { (folderId, folderPath, currentType) ->
                    MarkFolderContentDialog(
                        folderName = folderPath,
                        sourceType = activeSource.type,
                        currentContentType = currentType,
                        onSelect = { chosenType ->
                            markingTarget = null
                            viewModel.markLibraryFolder(
                                source = activeSource,
                                folderId = folderId,
                                folderPath = folderPath,
                                contentType = chosenType,
                            )
                        },
                        onRemove = currentType?.let {
                            {
                                markingTarget = null
                                viewModel.unmarkLibraryFolder(activeSource.id, folderId)
                            }
                        },
                        onDismiss = { markingTarget = null },
                    )
                }
            }
        }
    }

    if (showAddPicker) {
        AddSourcePickerDialog(
            onScanUpnp = { viewModel.scanUpnp() },
            onAddUpnpUrl = { showUpnpUrlDialog = true },
            onAddSmb = { showSmbDialog = true },
            onPickUsbSaf = { safPicker.launch(null) },
            onDismiss = { showAddPicker = false },
        )
    }

    if (showManageDialog) {
        ManageSourcesDialog(
            sources = networkSources,
            onEditWol = { src ->
                showManageDialog = false
                wolEditTarget = src
            },
            onDelete = { src ->
                viewModel.deleteSource(src.id)
            },
            onDismiss = { showManageDialog = false },
        )
    }

    if (showUpnpUrlDialog) {
        AddUpnpUrlDialog(
            onDismiss = { showUpnpUrlDialog = false },
            onSubmit = { url, mac ->
                showUpnpUrlDialog = false
                viewModel.addUpnpByUrl(url, mac)
            },
        )
    }

    if (showSmbDialog) {
        AddSmbShareDialog(
            onDismiss = { showSmbDialog = false },
            onSubmit = { name, host, share, user, pass, mac ->
                showSmbDialog = false
                viewModel.addSmbSource(name, host, share, user, pass, mac)
            },
        )
    }

    wolEditTarget?.let { target ->
        EditSourceWolDialog(
            sourceName = target.name,
            initialMac = target.macAddress,
            onDismiss = { wolEditTarget = null },
            onSave = { mac ->
                wolEditTarget = null
                viewModel.updateSourceMacAddress(target.id, mac)
            },
        )
    }

    sourceMenuTarget?.let { src ->
        val actions = buildList {
            add(
                HoldMenuAction(
                    id = "open",
                    label = "Open Source",
                    icon = Icons.Default.FolderOpen,
                    onClick = {
                        awaitingRightFocus = true
                        viewModel.openSource(src)
                    },
                ),
            )
            add(
                HoldMenuAction(
                    id = "wol",
                    label = "Wake-on-LAN MAC",
                    subtitle = src.macAddress.ifBlank { "Not configured" },
                    icon = Icons.Default.WifiTethering,
                    onClick = { wolEditTarget = src },
                ),
            )
            if (src.type == SourceType.SMB) {
                add(
                    HoldMenuAction(
                        id = "edit_smb",
                        label = "Edit SMB Share",
                        icon = Icons.Default.Edit,
                        onClick = { smbEditTarget = src },
                    ),
                )
            }
            add(
                HoldMenuAction(
                    id = "remove_source",
                    label = "Remove Source",
                    subtitle = "Removes source & indexed entries from Harbor",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { sourceDeleteTarget = src },
                ),
            )
        }
        HoldActionMenuDialog(
            title = src.name,
            subtitle = if (src.type == SourceType.SMB) "smb://${src.host}/${src.shareName}" else src.baseUrl,
            actions = actions,
            onDismiss = { sourceMenuTarget = null },
        )
    }

    smbEditTarget?.let { target ->
        AddSmbShareDialog(
            title = "Edit SMB Share",
            initialName = target.name,
            initialHost = target.host,
            initialShare = target.shareName,
            initialUser = target.username,
            initialPass = target.password,
            initialMac = target.macAddress,
            onDismiss = { smbEditTarget = null },
            onSubmit = { name, host, share, user, pass, mac ->
                smbEditTarget = null
                viewModel.editSmbSource(target.id, name, host, share, user, pass, mac)
            },
        )
    }

    sourceDeleteTarget?.let { target ->
        ConfirmActionDialog(
            title = "Remove Source?",
            message = "Remove \"${target.name}\" from Harbor? Indexed metadata and folder marks for this source will be cleared (files on the server are NOT deleted).",
            confirmLabel = "Remove Source",
            destructive = true,
            defaultFocusCancel = true,
            onConfirm = { viewModel.deleteSource(target.id) },
            onDismiss = { sourceDeleteTarget = null },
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
private fun SourceSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = HarborColors.Cyan,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp),
    )
}

@Composable
private fun SourceEmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = HarborColors.TextMuted,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun SourceSidebarRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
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
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) HarborColors.Cyan else HarborColors.TextSecondary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) HarborColors.TextPrimary else HarborColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = HarborColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ParentFolderRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = HarborColors.Surface,
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, tint = HarborColors.TextSecondary, modifier = Modifier.size(18.dp))
            Text("..  (Parent Folder)", style = MaterialTheme.typography.bodyLarge, color = HarborColors.TextSecondary)
        }
    }
}

@Composable
private fun FolderChipCard(
    folder: BrowseNode.Folder,
    markedType: String?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = HarborColors.Surface,
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Folder, contentDescription = null, tint = HarborColors.Cyan, modifier = Modifier.size(18.dp))
            Text(folder.name, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextPrimary, maxLines = 1)
            if (markedType != null) {
                Text(
                    text = contentTypePillLabel(markedType),
                    style = MaterialTheme.typography.labelMedium,
                    color = HarborColors.Cyan,
                )
            }
        }
    }
}

private fun contentTypePillLabel(contentType: String): String = when (contentType) {
    LibraryContentType.MOVIES -> "Films"
    LibraryContentType.TV_SHOWS -> "TV Shows"
    else -> "Auto"
}

@Composable
private fun FolderRow(
    folder: BrowseNode.Folder,
    markedType: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = HarborColors.Surface,
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Folder, contentDescription = null, tint = HarborColors.Cyan, modifier = Modifier.size(18.dp))
                Text(folder.name, style = MaterialTheme.typography.bodyLarge, color = HarborColors.TextPrimary)
                if (markedType != null) {
                    Box(
                        modifier = Modifier
                            .background(HarborColors.Cyan.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = contentTypePillLabel(markedType),
                            style = MaterialTheme.typography.labelMedium,
                            color = HarborColors.Cyan,
                        )
                    }
                }
            }
            folder.childCount?.let { count ->
                Text("$count items", style = MaterialTheme.typography.labelMedium, color = HarborColors.TextSecondary)
            }
        }
    }
}
