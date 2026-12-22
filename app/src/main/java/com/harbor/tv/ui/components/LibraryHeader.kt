package com.harbor.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.serialization.json.Json

/** One icon in a page header. [active] tints it, for a filter or search that is on. */
class HeaderAction(
    val icon: ImageVector,
    val label: String,
    val active: Boolean = false,
    val focusRequester: FocusRequester? = null,
    val onClick: () -> Unit,
)

/** Page title on the left, icons on the right. The highlighted icon's name shows beside the icons. */
@Composable
fun LibraryHeader(
    title: String,
    detail: String,
    actions: List<HeaderAction>,
    actionsFocusRequester: FocusRequester,
    hasContentBelow: Boolean,
    modifier: Modifier = Modifier,
    back: HeaderAction? = null,
) {
    var focusedLabel by remember { mutableStateOf<String?>(null) }
    val firstAction = remember { FocusRequester() }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        back?.let { HeaderIcon(it, isLast = false, hasContentBelow, onFocused = {}) }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = HarborColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyLarge,
            color = HarborColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        // Kept while the label fades out
        var labelText by remember { mutableStateOf("") }
        focusedLabel?.let { focused -> labelText = actions.firstOrNull { it.icon.name == focused }?.label ?: labelText }
        AnimatedVisibility(visible = focusedLabel != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            Text(labelText, style = MaterialTheme.typography.bodyLarge, color = HarborColors.Cyan, maxLines = 1)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .focusRequester(actionsFocusRequester)
                .focusRestorer(firstAction)
                .focusGroup(),
        ) {
            actions.forEachIndexed { index, action ->
                HeaderIcon(
                    action = action,
                    isLast = index == actions.lastIndex,
                    hasContentBelow = hasContentBelow,
                    modifier = if (index == 0) Modifier.focusRequester(firstAction) else Modifier,
                    onFocused = { focused ->
                        // By icon, not label: labels such as the sort order change while highlighted
                        if (focused) focusedLabel = action.icon.name
                        else if (focusedLabel == action.icon.name) focusedLabel = null
                    },
                )
            }
        }
    }
}

@Composable
private fun HeaderIcon(
    action: HeaderAction,
    isLast: Boolean,
    hasContentBelow: Boolean,
    onFocused: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = action.onClick,
        colors = IconButtonDefaults.colors(
            containerColor = HarborColors.SurfaceElevated.copy(alpha = 0.7f),
            contentColor = if (action.active) HarborColors.Cyan else HarborColors.TextSecondary,
            focusedContainerColor = HarborColors.SurfaceHighlight,
            focusedContentColor = HarborColors.TextPrimary,
        ),
        border = IconButtonDefaults.border(
            border = if (action.active) Border(BorderStroke(1.dp, HarborColors.Cyan), shape = CircleShape) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = CircleShape),
        ),
        modifier = modifier
            .let { m -> action.focusRequester?.let { m.focusRequester(it) } ?: m }
            .containFocusEdges(blockUp = true, blockRight = isLast, blockDown = !hasContentBelow)
            .onFocusChanged { onFocused(it.isFocused) },
    ) {
        Icon(action.icon, contentDescription = action.label, modifier = Modifier.size(20.dp))
    }
}

private fun decadeOf(year: Int) = year / 10 * 10

data class LibraryFilter(
    val unwatchedOnly: Boolean = false,
    val genre: String? = null,
    val year: Int? = null,
    val decade: Int? = null,
    val only4k: Boolean = false,
    val onlyHdr: Boolean = false,
) {
    val isActive get() = this != LibraryFilter()

    fun matches(
        isWatched: Boolean,
        genres: Set<String>,
        itemYear: Int?,
        resolution: String = "",
        hdrFormat: String = "",
    ): Boolean =
        (!unwatchedOnly || !isWatched) &&
            (year == null || itemYear == year) &&
            (decade == null || itemYear?.let(::decadeOf) == decade) &&
            // Servers may report the size in pixels instead of a name
            (!only4k || resolution.contains("4K", ignoreCase = true) || "2160" in resolution) &&
            (!onlyHdr || hdrFormat.isNotBlank()) &&
            (genre == null || genres.any { it.equals(genre, ignoreCase = true) })

    /** Shown next to the page title, so an active filter is never a mystery. */
    fun describe(count: Int, search: String = ""): String = listOfNotNull(
        count.toString(),
        search.takeIf { it.isNotBlank() }?.let { "\"$it\"" },
        "Unwatched".takeIf { unwatchedOnly },
        genre,
        decade?.takeIf { year == null }?.let { "${it}s" },
        year?.toString(),
        "4K".takeIf { only4k },
        "HDR".takeIf { onlyHdr },
    ).joinToString("  ·  ")
}

/** Genres or cast, in the stored order. */
fun parseNames(namesJson: String?): Set<String> =
    runCatching { Json.decodeFromString<List<String>>(namesJson ?: "[]") }.getOrDefault(emptyList())
        .map { it.trim() }.filter { it.isNotBlank() }.toSet()

fun allGenres(sets: Collection<Set<String>>): List<String> =
    sortedSetOf(String.CASE_INSENSITIVE_ORDER).apply { sets.forEach { addAll(it) } }.toList()

/** Genre, year and watched filters in one place. Changes apply at once behind the dialog. */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryFilterDialog(
    filter: LibraryFilter,
    genres: List<String>,
    years: List<Int>,
    showPicture: Boolean = false,
    matchCount: Int,
    onChange: (LibraryFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocusWithRetry() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(620.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(HarborColors.Surface.copy(alpha = 0.96f))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Filter",
                    style = MaterialTheme.typography.titleLarge,
                    color = HarborColors.TextPrimary,
                )
                Text(
                    text = "$matchCount title(s)",
                    style = MaterialTheme.typography.bodyLarge,
                    color = HarborColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        onChange(LibraryFilter())
                        onDismiss()
                    },
                    modifier = Modifier.containFocusEdges(blockUp = true),
                ) { Text("Clear all") }
                Button(onClick = onDismiss, modifier = Modifier.containFocusEdges(blockUp = true, blockRight = true)) { Text("Done") }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                FilterSection("Show") {
                    FilterChip(
                        selected = !filter.unwatchedOnly,
                        onClick = { onChange(filter.copy(unwatchedOnly = false)) },
                        modifier = Modifier.focusRequester(firstFocus),
                    ) { Text("Everything") }
                    FilterChip(
                        selected = filter.unwatchedOnly,
                        onClick = { onChange(filter.copy(unwatchedOnly = true)) },
                    ) { Text("Unwatched") }
                }
                if (showPicture) {
                    FilterSection("Picture") {
                        FilterChip(selected = filter.only4k, onClick = { onChange(filter.copy(only4k = !filter.only4k)) }) { Text("4K") }
                        FilterChip(selected = filter.onlyHdr, onClick = { onChange(filter.copy(onlyHdr = !filter.onlyHdr)) }) { Text("HDR") }
                    }
                }
                if (genres.isNotEmpty()) {
                    FilterSection("Genre") {
                        FilterChip(selected = filter.genre == null, onClick = { onChange(filter.copy(genre = null)) }) { Text("Any") }
                        genres.forEach { genre ->
                            FilterChip(
                                selected = genre.equals(filter.genre, ignoreCase = true),
                                onClick = { onChange(filter.copy(genre = genre)) },
                            ) { Text(genre) }
                        }
                    }
                }
                val decades = years.map(::decadeOf).distinct()
                if (decades.size > 1) {
                    FilterSection("Decade") {
                        FilterChip(selected = filter.decade == null, onClick = { onChange(filter.copy(decade = null)) }) { Text("Any") }
                        decades.forEach { decade ->
                            FilterChip(
                                selected = decade == filter.decade,
                                onClick = { onChange(filter.copy(decade = decade, year = filter.year?.takeIf { decadeOf(it) == decade })) },
                            ) { Text("${decade}s") }
                        }
                    }
                }
                if (years.isNotEmpty()) {
                    FilterSection("Year") {
                        FilterChip(selected = filter.year == null, onClick = { onChange(filter.copy(year = null)) }) { Text("Any") }
                        years.filter { filter.decade == null || decadeOf(it) == filter.decade }.forEach { year ->
                            FilterChip(selected = year == filter.year, onClick = { onChange(filter.copy(year = year)) }) { Text("$year") }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(title: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = HarborColors.TextSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
        ) { chips() }
    }
}

/** The main cast, when TMDB gave one. */
@Composable
fun CastLine(castJson: String?, modifier: Modifier = Modifier, maxLines: Int = 1) {
    val names = remember(castJson) { parseNames(castJson) }
    if (names.isEmpty()) return
    Text(
        text = "With ${names.joinToString(", ")}",
        style = MaterialTheme.typography.bodyMedium,
        color = HarborColors.TextPrimary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
