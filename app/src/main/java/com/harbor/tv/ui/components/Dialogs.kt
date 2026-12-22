package com.harbor.tv.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.harbor.tv.data.db.LibraryContentType
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.PlaylistWithCount
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.ui.theme.HarborColors

@Composable
fun HarborTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = HarborColors.TextSecondary) },
        placeholder = { if (placeholder.isNotBlank()) Text(placeholder, color = HarborColors.TextMuted) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onNext = {
                if (!focusManager.moveFocus(FocusDirection.Next)) {
                    focusManager.moveFocus(FocusDirection.Down)
                }
            },
            onDone = {
                if (onImeAction != null) onImeAction()
                else focusManager.moveFocus(FocusDirection.Down)
            },
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = HarborColors.TextPrimary,
            unfocusedTextColor = HarborColors.TextPrimary,
            focusedBorderColor = HarborColors.Cyan,
            unfocusedBorderColor = HarborColors.Border,
            focusedContainerColor = HarborColors.Bg,
            unfocusedContainerColor = HarborColors.Bg,
            cursorColor = HarborColors.Cyan,
        ),
        modifier = modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            focusManager.moveFocus(FocusDirection.Down)
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            focusManager.moveFocus(FocusDirection.Up)
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                false
            },
    )
}

@Composable
fun AddUpnpUrlDialog(
    onDismiss: () -> Unit,
    onSubmit: (url: String, mac: String) -> Unit,
) {
    var url by remember { mutableStateOf("http://192.0.2.10:8322/") }
    var mac by remember { mutableStateOf("") }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Add UPnP / DLNA Server", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            HarborTextField(
                value = url,
                onValueChange = { url = it },
                label = "Server URL or rootDesc.xml",
                placeholder = "http://192.0.2.10:8322/",
                modifier = Modifier.focusRequester(firstFocus),
            )
            HarborTextField(
                value = mac,
                onValueChange = { mac = it },
                label = "MAC Address (optional Wake-on-LAN)",
                placeholder = "AA:BB:CC:DD:EE:FF",
                imeAction = ImeAction.Done,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { if (url.isNotBlank()) onSubmit(url, mac) }) { Text("Connect") }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}

@Composable
fun AddSmbShareDialog(
    title: String = "Add SMB Network Share",
    initialName: String = "",
    initialHost: String = "",
    initialShare: String = "",
    initialUser: String = "",
    initialPass: String = "",
    initialMac: String = "",
    onDismiss: () -> Unit,
    onSubmit: (name: String, host: String, share: String, user: String, pass: String, mac: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var host by remember { mutableStateOf(initialHost) }
    var share by remember { mutableStateOf(initialShare) }
    var user by remember { mutableStateOf(initialUser) }
    var pass by remember { mutableStateOf(initialPass) }
    var mac by remember { mutableStateOf(initialMac) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 500.dp, max = 660.dp)
                .heightIn(max = 490.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            HarborTextField(
                value = name,
                onValueChange = { name = it },
                label = "Display Name",
                placeholder = "NAS Movies",
                modifier = Modifier.focusRequester(firstFocus),
            )
            HarborTextField(
                value = host,
                onValueChange = { host = it },
                label = "Host / IP",
                placeholder = "192.0.2.10",
            )
            HarborTextField(
                value = share,
                onValueChange = { share = it },
                label = "Share Name",
                placeholder = "media",
            )
            HarborTextField(
                value = user,
                onValueChange = { user = it },
                label = "Username (blank = guest)",
            )
            HarborTextField(
                value = pass,
                onValueChange = { pass = it },
                label = "Password",
            )
            HarborTextField(
                value = mac,
                onValueChange = { mac = it },
                label = "MAC Address (optional Wake-on-LAN)",
                placeholder = "AA:BB:CC:DD:EE:FF",
                imeAction = ImeAction.Done,
            )
            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { if (host.isNotBlank() && share.isNotBlank()) onSubmit(name, host, share, user, pass, mac) }) {
                    Text("Test & Save")
                }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}

@Composable
fun EditSourceWolDialog(
    sourceName: String,
    initialMac: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var mac by remember { mutableStateOf(initialMac) }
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Wake-on-LAN: $sourceName", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            Text(
                text = "When this server fails to respond, Harbor sends a Wake-on-LAN magic packet and retries for 30s. Leave blank to disable.",
                style = MaterialTheme.typography.bodyMedium,
                color = HarborColors.TextSecondary,
            )
            HarborTextField(
                value = mac,
                onValueChange = { mac = it },
                label = "Server / NAS MAC Address",
                placeholder = "AA:BB:CC:DD:EE:FF",
                imeAction = ImeAction.Done,
                modifier = Modifier.focusRequester(firstFocus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onSave(mac.trim()) }) { Text("Save") }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}

@Composable
fun AddSourcePickerDialog(
    onScanUpnp: () -> Unit,
    onAddUpnpUrl: () -> Unit,
    onAddSmb: () -> Unit,
    onPickUsbSaf: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    val btnScale = ButtonDefaults.scale(focusedScale = 1.02f)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 420.dp, max = 540.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Add Media Source", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            Button(
                onClick = {
                    onDismiss()
                    onScanUpnp()
                },
                scale = btnScale,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstFocus)
                    .containFocusEdges(blockUp = true, blockLeft = true, blockRight = true),
            ) { Text("Scan UPnP / DLNA Servers") }
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onAddUpnpUrl()
                },
                scale = btnScale,
                modifier = Modifier.fillMaxWidth().containFocusEdges(blockLeft = true, blockRight = true),
            ) { Text("Add UPnP Server by URL") }
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onAddSmb()
                },
                scale = btnScale,
                modifier = Modifier.fillMaxWidth().containFocusEdges(blockLeft = true, blockRight = true),
            ) { Text("Add SMB / NAS Share") }
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onPickUsbSaf()
                },
                scale = btnScale,
                modifier = Modifier.fillMaxWidth().containFocusEdges(blockLeft = true, blockRight = true),
            ) { Text("Add USB / Local Folder (SAF)") }
            Spacer(Modifier.height(2.dp))
            OutlinedButton(
                onClick = onDismiss,
                scale = btnScale,
                modifier = Modifier.containFocusEdges(blockDown = true, blockLeft = true, blockRight = true),
            ) { Text("Cancel") }
        }
    }
}

@Composable
fun ManageSourcesDialog(
    sources: List<MediaSourceEntity>,
    onEditWol: (MediaSourceEntity) -> Unit,
    onDelete: (MediaSourceEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    LaunchedEffect(sources.isEmpty()) {
        if (sources.isEmpty()) {
            closeFocus.requestFocusWithRetry()
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 480.dp, max = 660.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Manage Network Sources", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            if (sources.isEmpty()) {
                Text(
                    "No saved UPnP or SMB sources yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HarborColors.TextSecondary,
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 320.dp),
                ) {
                    itemsIndexed(sources, key = { _, s -> s.id }) { idx, src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(HarborColors.Bg)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(src.name, style = MaterialTheme.typography.titleMedium, color = HarborColors.TextPrimary)
                                val sub = buildString {
                                    append(if (src.type == SourceType.SMB) "smb://${src.host}/${src.shareName}" else src.baseUrl)
                                    if (src.macAddress.isNotBlank()) append("  •  WoL ${src.macAddress}")
                                }
                                Text(sub, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onEditWol(src) },
                                    modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                                ) { Text("WoL") }
                                OutlinedButton(onClick = { onDelete(src) }) { Text("Remove") }
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .focusRequester(closeFocus)
                    .then(if (sources.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier),
            ) { Text("Close") }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    item: MediaItemWithDetails,
    playlists: List<PlaylistWithCount>,
    onAddToPlaylist: (playlistId: String) -> Unit,
    onCreateAndAdd: (playlistName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 420.dp, max = 560.dp)
                .heightIn(max = 500.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .guardDialogSelectKeyUp()
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Add to Playlist", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            Text(item.displayTitle, style = MaterialTheme.typography.bodyMedium, color = HarborColors.TextSecondary)
            if (playlists.isNotEmpty()) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 220.dp),
                ) {
                    itemsIndexed(playlists, key = { _, pl -> pl.playlist.id }) { idx, pl ->
                        Button(
                            onClick = {
                                onAddToPlaylist(pl.playlist.id)
                                onDismiss()
                            },
                            modifier = if (idx == 0) Modifier.fillMaxWidth().focusRequester(firstFocus) else Modifier.fillMaxWidth(),
                        ) {
                            Text("${pl.playlist.name} (${pl.itemCount})")
                        }
                    }
                }
            }
            HarborTextField(
                value = newName,
                onValueChange = { newName = it },
                label = "Or New Playlist Name",
                imeAction = ImeAction.Done,
                modifier = if (playlists.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    if (newName.isNotBlank()) {
                        onCreateAndAdd(newName.trim())
                        onDismiss()
                    }
                }) { Text("Create & Add") }
                OutlinedButton(onClick = onDismiss) { Text("Close") }
            }
        }
    }
}

@Composable
fun MediaDetailDialog(
    item: MediaItemWithDetails,
    onPlay: (resume: Boolean) -> Unit,
    onToggleWatched: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRescrape: () -> Unit,
    onRate: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val primaryFocusRequester = remember { FocusRequester() }
    LaunchedEffect(item.item.fingerprint) {
        primaryFocusRequester.requestFocusWithRetry()
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .widthIn(min = 560.dp, max = 780.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(HarborColors.Surface)
                .padding(24.dp)
                .guardDialogSelectKeyUp(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    PosterArtwork(
                        url = item.effectivePosterUrl,
                        title = item.displayTitle,
                        modifier = Modifier
                            .widthIn(min = 140.dp, max = 140.dp)
                            .height(210.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        Text(item.displayTitle, style = MaterialTheme.typography.headlineMedium, color = HarborColors.TextPrimary)
                        val info = listOfNotNull(
                            item.displayYear?.toString(),
                            formatDuration(item.effectiveDurationMs).takeIf { it.isNotBlank() },
                            item.metadata?.rating?.takeIf { it > 0f }?.let { "TMDB ★ %.1f".format(it) },
                            item.myRating?.let { "My ★ %.1f".format(it) },
                        ).joinToString("  •  ")
                        if (info.isNotBlank()) {
                            Text(info, style = MaterialTheme.typography.bodyMedium, color = HarborColors.Cyan)
                        }
                        HdrAndCodecBadges(item)
                        Text(
                            text = item.metadata?.overview?.ifBlank { item.item.title } ?: item.item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HarborColors.TextSecondary,
                            maxLines = 5,
                        )
                        CastLine(item.metadata?.castJson, maxLines = 2)
                    }
                }
                val btnScale = ButtonDefaults.scale(focusedScale = 1.03f)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGroup(),
                ) {
                    if (item.hasResume) {
                        item {
                            Button(
                                onClick = { onPlay(true) },
                                scale = btnScale,
                                modifier = Modifier
                                    .focusRequester(primaryFocusRequester)
                                    .containFocusEdges(blockLeft = true, blockUp = true, blockDown = true),
                            ) {
                                Text("Resume (${formatDuration(item.playbackState?.positionMs ?: 0L)})")
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = { onPlay(false) },
                                scale = btnScale,
                                modifier = Modifier.containFocusEdges(blockUp = true, blockDown = true),
                            ) { Text("Start Over") }
                        }
                    } else {
                        item {
                            Button(
                                onClick = { onPlay(false) },
                                scale = btnScale,
                                modifier = Modifier
                                    .focusRequester(primaryFocusRequester)
                                    .containFocusEdges(blockLeft = true, blockUp = true, blockDown = true),
                            ) { Text("Play") }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onToggleWatched,
                            scale = btnScale,
                            modifier = Modifier.containFocusEdges(blockUp = true, blockDown = true),
                        ) {
                            Text(if (item.isWatched) "Mark Unwatched" else "Mark Watched")
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onAddToPlaylist,
                            scale = btnScale,
                            modifier = Modifier.containFocusEdges(blockUp = true, blockDown = true),
                        ) { Text("Playlist") }
                    }
                    if (onRate != null) {
                        item {
                            OutlinedButton(
                                onClick = onRate,
                                scale = btnScale,
                                modifier = Modifier.containFocusEdges(blockUp = true, blockDown = true),
                            ) { Text(if (item.myRating != null) "Rated ★ ${item.myRating}" else "Rate") }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = onRescrape,
                            scale = btnScale,
                            modifier = Modifier.containFocusEdges(blockUp = true, blockDown = true),
                        ) { Text("Scrape") }
                    }
                    item {
                        OutlinedButton(
                            onClick = onDismiss,
                            scale = btnScale,
                            modifier = Modifier.containFocusEdges(blockRight = true, blockUp = true, blockDown = true),
                        ) { Text("Close") }
                    }
                }
            }
        }
    }
}

@Composable
fun MarkFolderContentDialog(
    folderName: String,
    sourceType: String,
    currentContentType: String?,
    onSelect: (String) -> Unit,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    val typeHint = when (sourceType) {
        SourceType.UPNP -> "UPnP rule: Films scans flat with no subdirectories. TV Shows scans show subdirectories and their episodes."
        else -> "SMB/USB rule: Films scans movie files/folders. TV Shows maps Show / Season / Episodes. Auto-Sort detects automatically."
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 460.dp, max = 600.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Mark Folder Content: $folderName",
                style = MaterialTheme.typography.titleLarge,
                color = HarborColors.TextPrimary,
            )
            Text(
                text = typeHint,
                style = MaterialTheme.typography.bodyMedium,
                color = HarborColors.TextSecondary,
            )
            val btnScale = ButtonDefaults.scale(focusedScale = 1.03f)
            val options = listOf(
                Triple(LibraryContentType.MOVIES, "Films", "Flat movies list (or per-film folders on NAS/USB)"),
                Triple(LibraryContentType.TV_SHOWS, "TV Shows", "Contains show subdirectories with episodes inside"),
                Triple(LibraryContentType.AUTO, "Auto-Sort", "Detect Films vs TV Shows from filenames & seasons"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { idx, (typeId, title, desc) ->
                    val isCurrent = currentContentType == typeId
                    val mod = if (idx == 0) {
                        Modifier.fillMaxWidth().focusRequester(firstFocus)
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    if (isCurrent) {
                        Button(onClick = { onSelect(typeId) }, scale = btnScale, modifier = mod) {
                            Text("$title (Active)  •  $desc")
                        }
                    } else {
                        OutlinedButton(onClick = { onSelect(typeId) }, scale = btnScale, modifier = mod) {
                            Text("$title  •  $desc")
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (currentContentType != null && onRemove != null) {
                    OutlinedButton(onClick = onRemove, scale = btnScale) {
                        Text("Remove Mark")
                    }
                }
                OutlinedButton(onClick = onDismiss, scale = btnScale) { Text("Cancel") }
            }
        }
    }
}
