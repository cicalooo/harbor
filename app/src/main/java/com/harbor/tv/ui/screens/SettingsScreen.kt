package com.harbor.tv.ui.screens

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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.harbor.tv.BuildConfig
import com.harbor.tv.CrashLog
import com.harbor.tv.HarborApplication
import com.harbor.tv.cast.dlnaDeviceName
import com.harbor.tv.data.backup.DatabaseBackupManager
import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.LibraryContentType
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.settings.AudioOutputKind
import com.harbor.tv.data.settings.HarborThemePreset
import com.harbor.tv.data.settings.HomeHeroStyle
import com.harbor.tv.data.settings.HomeRowCardStyle
import com.harbor.tv.data.settings.RatingDisplayMode
import com.harbor.tv.data.settings.SOUND_LEVEL_OPTIONS
import com.harbor.tv.data.settings.SOUND_RANGE_OPTION
import com.harbor.tv.data.settings.SPEAKER_LAYOUT_OPTION
import com.harbor.tv.data.settings.SpotlightTransition
import com.harbor.tv.data.settings.SubtitleColorPreset
import com.harbor.tv.data.settings.SubtitleEdgePreset
import com.harbor.tv.data.settings.SubtitleFontPreset
import com.harbor.tv.data.settings.allowsPassthrough
import com.harbor.tv.data.settings.audioProfile
import com.harbor.tv.data.settings.soundLevelsSummary
import com.harbor.tv.player.AspectZoomMode
import com.harbor.tv.player.audioOutputHelp
import com.harbor.tv.player.audioOutputText
import com.harbor.tv.player.resolve
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.components.ConfirmActionDialog
import com.harbor.tv.ui.components.HarborTextField
import com.harbor.tv.ui.components.QrCodeView
import com.harbor.tv.ui.components.TmdbAccountSignInDialog
import com.harbor.tv.ui.components.containFocusEdges
import com.harbor.tv.ui.components.listEdgeProperties
import com.harbor.tv.ui.components.requestFocusWithRetry
import com.harbor.tv.ui.components.riseIn
import com.harbor.tv.ui.theme.HarborColors
import com.harbor.tv.webconfig.WebConfigServer
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class SettingsCategory(val label: String, val icon: ImageVector) {
    APPEARANCE("Appearance", Icons.Default.Palette),
    HOME_NAV("Home & Menu", Icons.Default.Home),
    PLAYBACK("Playback & HDR", Icons.Default.Tv),
    SOUND("Sound", Icons.Default.Speaker),
    SOUND_LEVELS("Sound Levels", Icons.Default.Tune),
    SUBTITLES("Subtitles", Icons.Default.Subtitles),
    LIBRARY("Library", Icons.Default.Folder),
    METADATA("Metadata (TMDB)", Icons.Default.Movie),
    SYNC("Sync Between TVs", Icons.Default.Sync),
    WEB_CONFIG("Web Config", Icons.Default.QrCode2),
    STORAGE("Storage & Backup", Icons.Default.Storage),
    ABOUT("About Harbor", Icons.Default.Info);

    /** The page this one opens from and Back returns to; null for the pages with a tile. */
    val parent: SettingsCategory? get() = if (this == SOUND_LEVELS) SOUND else null
}

private const val HUB_COLUMNS = 4

/** What the panel beside the rows explains: the highlighted setting. */
private data class SettingHelp(val title: String, val text: String)

private val LocalSettingHelp = compositionLocalOf<MutableState<SettingHelp?>> { mutableStateOf(null) }

private fun <T> cyclePreset(presets: List<T>, current: T): T {
    val idx = presets.indexOf(current)
    return presets[(idx + 1).coerceAtLeast(0) % presets.size]
}

internal val TMDB_LANGUAGES = listOf("en", "es", "fr", "de", "it", "pt-BR", "nl", "pl", "sv", "ja", "ko", "zh-CN")
internal fun tmdbLanguageLabel(code: String): String = Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH)
internal val LANG_PRESETS = listOf("auto", "en", "ja", "ko", "es", "fr", "de", "und")
internal val FONT_SIZE_PRESETS = listOf(18f, 20f, 22f, 24f, 26f, 28f, 32f, 36f)
internal val OPACITY_PRESETS = listOf(0.50f, 0.65f, 0.75f, 0.85f, 1.00f)
internal val OFFSET_PRESETS = listOf(0.04f, 0.08f, 0.12f, 0.16f, 0.20f)
internal val SPOTLIGHT_SECONDS_PRESETS = listOf(0, 5, 8, 12, 20, 30)
internal val SPOTLIGHT_COUNT_PRESETS = listOf(3, 5, 8, 12)

@Composable
fun SettingsScreen(
    viewModel: HarborViewModel,
    primaryFocusRequester: FocusRequester = remember { FocusRequester() },
    onBeforeDbRestore: () -> Unit = {},
) {
    val settings by viewModel.settings.collectAsState()
    val sources by viewModel.sources.collectAsState()
    val libraryFolders by viewModel.libraryFolders.collectAsState()
    val excludedItems by viewModel.excludedItems.collectAsState()
    val cacheBytes by viewModel.imageCacheSizeBytes.collectAsState()
    val scope = rememberCoroutineScope()

    val syncStatus by viewModel.syncStatus.collectAsState()
    val audioOutputs by viewModel.audioOutputs.collectAsState()
    val audioOutput = audioOutputs.resolve(settings.audioOutput)
    val audioProfile = settings.audioProfile(audioOutput.kind)
    LaunchedEffect(Unit) { viewModel.refreshAudioOutputs() }

    var openCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var lastCategory by remember { mutableStateOf(SettingsCategory.APPEARANCE) }
    var editingTmdbKey by remember { mutableStateOf(false) }
    var editingSmbPath by remember { mutableStateOf(false) }
    var showTmdbSignIn by remember { mutableStateOf(false) }
    var showExcludedDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var lastCrash by remember { mutableStateOf(CrashLog.read(context)) }
    var showLastCrash by remember { mutableStateOf(false) }
    var smbBackupPath by remember { mutableStateOf("harbor-backup.db") }
    var selectedSmbBackupIdx by remember { mutableIntStateOf(0) }
    var confirmSmbRestoreTarget by remember { mutableStateOf<com.harbor.tv.data.db.MediaSourceEntity?>(null) }
    var confirmUriRestoreTarget by remember { mutableStateOf<android.net.Uri?>(null) }
    var pageFocused by remember { mutableStateOf(false) }

    val firstSettingFocusRequester = primaryFocusRequester
    var categoryChanged by remember { mutableStateOf(false) }
    // Set while returning from a page like Sound Levels, so the highlight lands on the row that opened it
    var backFrom by remember { mutableStateOf<SettingsCategory?>(null) }
    val showCategory: (SettingsCategory?) -> Unit = {
        backFrom = openCategory?.takeIf { from -> it != null && from.parent == it }
        if (it != null) lastCategory = it.parent ?: it
        openCategory = it
        categoryChanged = true
    }
    // The tile or row that had the highlight is gone: put it on the first row, or back on the tile
    LaunchedEffect(openCategory) {
        if (categoryChanged) primaryFocusRequester.requestFocusWithRetry()
    }

    BackHandler(
        enabled = openCategory != null &&
            pageFocused &&
            !editingTmdbKey &&
            !editingSmbPath &&
            !showTmdbSignIn &&
            !showExcludedDialog &&
            confirmSmbRestoreTarget == null &&
            confirmUriRestoreTarget == null,
    ) {
        showCategory(openCategory?.parent)
    }

    val exportDbLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) viewModel.exportBackupToUri(uri)
    }

    val importDbLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) confirmUriRestoreTarget = uri
    }

    val smbSources = sources.filter { it.type == SourceType.SMB }

    val category = openCategory
    if (category == null) {
        SettingsHub(
            selected = lastCategory,
            selectedFocusRequester = primaryFocusRequester,
            summary = { cat ->
                when (cat) {
                    SettingsCategory.APPEARANCE -> settings.themePreset.label
                    SettingsCategory.HOME_NAV -> "Spotlight: ${spotlightTimerLabel(settings.spotlightSeconds)}"
                    SettingsCategory.PLAYBACK -> if (settings.preferHdr10) "HDR10+ preferred" else "Dolby Vision preferred"
                    SettingsCategory.SOUND -> audioOutputText(settings.audioOutput, audioOutput)
                    SettingsCategory.SOUND_LEVELS -> ""
                    SettingsCategory.SUBTITLES -> "${settings.subtitleColor.label}, ${settings.subtitleFontSizeSp.toInt()} sp"
                    SettingsCategory.LIBRARY -> "${libraryFolders.size} marked folder(s)"
                    SettingsCategory.METADATA -> if (settings.tmdbApiKey.isBlank()) "No TMDB key yet" else "TMDB key set"
                    SettingsCategory.SYNC -> if (settings.syncEnabled) syncStatus else "Off"
                    SettingsCategory.WEB_CONFIG -> "Set up from your phone"
                    SettingsCategory.STORAGE -> String.format(Locale.US, "%.0f MB of artwork", cacheBytes / (1024f * 1024f))
                    SettingsCategory.ABOUT -> "Version ${BuildConfig.VERSION_NAME}"
                }
            },
            onOpen = showCategory,
        )
    } else {
        key(category) {
            SettingsPage(
                category = category,
                firstRowFocusRequester = firstSettingFocusRequester,
                onFocusChanged = { pageFocused = it },
            ) {
                when (category) {
                    SettingsCategory.APPEARANCE -> {
                        item { SettingSectionHeader("THEME") }
                        item {
                            SettingStepperRow(
                                title = "Color Theme",
                                subtitle = "Changes accent and dark surface tones (Harbor app logo stays cyan)",
                                valueText = settings.themePreset.label,
                                swatchColor = Color(settings.themePreset.accentRgb or 0xFF000000.toInt()),
                                isFirstRow = true,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onCycle = {
                                    viewModel.setThemePreset(cyclePreset(HarborThemePreset.entries, settings.themePreset))
                                },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Ambient Effects",
                                subtitle = "Blurred artwork behind every page, a see-through side menu, and a soft blur behind dialogs. " +
                                    "Turn off if menus feel slow. This stays on this TV and is not synced.",
                                checked = settings.ambientEffectsEnabled,
                                onToggle = { viewModel.setAmbientEffects(!settings.ambientEffectsEnabled) },
                            )
                        }
                        item { SettingSectionHeader("DEFAULT VIEW MODES") }
                        item {
                            SettingStepperRow(
                                title = "Movies Default View",
                                subtitle = "Sets default layout for Movies screen",
                                valueText = settings.defaultMoviesViewMode.label,
                                onCycle = {
                                    viewModel.setDefaultMoviesViewMode(cyclePreset(ViewMode.entries, settings.defaultMoviesViewMode))
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "TV Episodes Default View",
                                subtitle = "Sets default layout inside TV Show season episode lists",
                                valueText = settings.defaultTvEpisodesViewMode.label,
                                onCycle = {
                                    viewModel.setDefaultTvEpisodesViewMode(cyclePreset(ViewMode.entries, settings.defaultTvEpisodesViewMode))
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Files & Sources Default View",
                                subtitle = "Compact file browser layout for UPnP, SMB, and USB folders (List / Details / Tiles)",
                                valueText = settings.defaultSourcesViewMode.label,
                                onCycle = {
                                    viewModel.setDefaultSourcesViewMode(cyclePreset(FileBrowserViewMode.entries, settings.defaultSourcesViewMode))
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Playlists Default View",
                                subtitle = "Sets default layout for Smart Lists and Custom Playlists",
                                valueText = settings.defaultPlaylistsViewMode.label,
                                onCycle = {
                                    viewModel.setDefaultPlaylistsViewMode(cyclePreset(ViewMode.entries, settings.defaultPlaylistsViewMode))
                                },
                            )
                        }
                        item { SettingSectionHeader("LIBRARY CARDS") }
                        item {
                            SettingStepperRow(
                                title = "Show Ratings on Library Media",
                                subtitle = "Display TMDB score, your TMDB account rating, or both on Library cards",
                                valueText = settings.ratingDisplayMode.label,
                                isLastRow = true,
                                onCycle = {
                                    viewModel.setRatingDisplayMode(cyclePreset(RatingDisplayMode.entries, settings.ratingDisplayMode))
                                },
                            )
                        }
                    }

                    SettingsCategory.HOME_NAV -> {
                        item { SettingSectionHeader("SPOTLIGHT") }
                        item {
                            SettingStepperRow(
                                title = "Spotlight Size",
                                subtitle = "Size of the large banner at the top of Home, or hide it",
                                valueText = settings.homeHeroStyle.label,
                                isFirstRow = true,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onCycle = {
                                    viewModel.setHomeHeroStyle(cyclePreset(HomeHeroStyle.entries, settings.homeHeroStyle))
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Spotlight Transition",
                                subtitle = "How one title gives way to the next: ${SpotlightTransition.entries.joinToString { it.label }}",
                                valueText = settings.spotlightTransition.label,
                                onCycle = {
                                    viewModel.setSpotlightTransition(cyclePreset(SpotlightTransition.entries, settings.spotlightTransition))
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Spotlight Timer",
                                subtitle = "How long each title stays up. Pressing any button on the spotlight restarts the timer. " +
                                    "When off, press Right on Details for the next title.",
                                valueText = spotlightTimerLabel(settings.spotlightSeconds),
                                onCycle = { viewModel.setSpotlightSeconds(cyclePreset(SPOTLIGHT_SECONDS_PRESETS, settings.spotlightSeconds)) },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Titles in Spotlight",
                                subtitle = "Your last watched title comes first, then the newest films",
                                valueText = "${settings.spotlightCount}",
                                onCycle = { viewModel.setSpotlightCount(cyclePreset(SPOTLIGHT_COUNT_PRESETS, settings.spotlightCount)) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Keep Cycling While Highlighted",
                                subtitle = "When off, the spotlight waits while Play or Details is highlighted",
                                checked = settings.spotlightCycleWhileFocused,
                                onToggle = { viewModel.setSpotlightCycleWhileFocused(!settings.spotlightCycleWhileFocused) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Codec & HDR Badges",
                                subtitle = "Show 4K, Dolby Vision, HDR10+ and audio badges in the spotlight",
                                checked = settings.homeShowHeroBadges,
                                onToggle = { viewModel.setHomeShowHeroBadges(!settings.homeShowHeroBadges) },
                            )
                        }
                        item { SettingSectionHeader("HOME ROWS") }
                        item {
                            SettingStepperRow(
                                title = "Recently Added & Playlist Card Style",
                                subtitle = "Choose vertical 2:3 posters or 16:9 widescreen cards on Home rows",
                                valueText = settings.homeRowCardStyle.label,
                                onCycle = {
                                    viewModel.setHomeRowCardStyle(cyclePreset(HomeRowCardStyle.entries, settings.homeRowCardStyle))
                                },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Continue Watching Row",
                                subtitle = "Show in-progress videos on Home",
                                checked = settings.homeShowContinueWatching,
                                onToggle = { viewModel.setHomeShowContinueWatching(!settings.homeShowContinueWatching) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Recently Added Row",
                                subtitle = "Show latest indexed films and episodes on Home",
                                checked = settings.homeShowRecentlyAdded,
                                onToggle = { viewModel.setHomeShowRecentlyAdded(!settings.homeShowRecentlyAdded) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Pinned Playlists Rows",
                                subtitle = "Show starred playlists directly on Home",
                                checked = settings.homeShowPinnedPlaylists,
                                onToggle = { viewModel.setHomeShowPinnedPlaylists(!settings.homeShowPinnedPlaylists) },
                            )
                        }
                        item { SettingSectionHeader("SIDE MENU") }
                        item {
                            SettingToggleRow(
                                title = "Show Movies in Side Menu",
                                subtitle = "Keep Movies tab visible in the left navigation rail",
                                checked = settings.showNavMovies,
                                onToggle = { viewModel.setShowNavMovies(!settings.showNavMovies) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Show TV Shows in Side Menu",
                                subtitle = "Keep TV Shows tab visible in the left navigation rail",
                                checked = settings.showNavTvShows,
                                onToggle = { viewModel.setShowNavTvShows(!settings.showNavTvShows) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Show Playlists in Side Menu",
                                subtitle = "Keep Playlists tab visible in the left navigation rail",
                                checked = settings.showNavPlaylists,
                                onToggle = { viewModel.setShowNavPlaylists(!settings.showNavPlaylists) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Show Sources in Side Menu",
                                subtitle = "Keep Sources tab visible in the left navigation rail",
                                checked = settings.showNavSources,
                                isLastRow = true,
                                onToggle = { viewModel.setShowNavSources(!settings.showNavSources) },
                            )
                        }
                    }

                    SettingsCategory.PLAYBACK -> {
                        item { SettingSectionHeader("PICTURE") }
                        item {
                            val currentAspect = AspectZoomMode.fromId(settings.defaultAspectModeId)
                            SettingStepperRow(
                                title = "Default Aspect Ratio Mode",
                                subtitle = "Assumes 16:9 TV display; Auto / Fit letterboxes widescreen instead of stretching",
                                valueText = currentAspect.label,
                                isFirstRow = true,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onCycle = {
                                    viewModel.setDefaultAspectMode(cyclePreset(AspectZoomMode.entries, currentAspect))
                                },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Auto Frame Rate (AFR) Matching",
                                subtitle = "Match display refresh rate to 23.976 / 24 / 25 / 30 / 50 / 60 Hz on playback start.",
                                checked = settings.autoFrameRateEnabled,
                                onToggle = { viewModel.setAutoFrameRate(!settings.autoFrameRateEnabled) },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Preferred HDR Format",
                                subtitle = "For files that hold Dolby Vision and HDR10+ or HDR10. Other files play in the format they have.",
                                valueText = hdrPreferenceLabel(settings.preferHdr10),
                                onCycle = { viewModel.setPreferHdr10(!settings.preferHdr10) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "HDR-Safe Dimmed OSD & Subtitles",
                                subtitle = "Cap OSD and subtitle brightness (~65% luminance) during HDR10+ & Dolby Vision playback.",
                                checked = settings.hdrSafeOsdEnabled,
                                onToggle = { viewModel.setHdrSafeOsd(!settings.hdrSafeOsdEnabled) },
                            )
                        }
                        item { SettingSectionHeader("PLAYBACK") }
                        item {
                            SettingToggleRow(
                                title = "Next-Up Auto-Play Card",
                                subtitle = "Show 10-second countdown prompt 25s before episode or playlist item finishes.",
                                checked = settings.nextUpEnabled,
                                onToggle = { viewModel.setNextUp(!settings.nextUpEnabled) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Cast to Harbor (DLNA)",
                                subtitle = "Play videos and streams from phone apps such as Web Video Cast. Pick " +
                                    "\"${dlnaDeviceName(LocalContext.current)}\" in the app. Harbor has to be open on this TV.",
                                checked = settings.dlnaReceiverEnabled,
                                isLastRow = true,
                                onToggle = { viewModel.setDlnaReceiverEnabled(!settings.dlnaReceiverEnabled) },
                            )
                        }
                    }

                    SettingsCategory.SOUND -> {
                        item { SettingSectionHeader("OUTPUT") }
                        item {
                            SettingStepperRow(
                                title = "Audio Output",
                                subtitle = audioOutputHelp(settings.audioOutput, audioOutput) +
                                    " Harbor keeps a speaker layout, sound levels and Dolby range for each output.",
                                valueText = audioOutputText(settings.audioOutput, audioOutput),
                                isFirstRow = true,
                                modifier = if (backFrom == null) Modifier.focusRequester(firstSettingFocusRequester) else Modifier,
                                onCycle = { viewModel.setAudioOutput(cyclePreset(AudioOutputKind.CHOICES, settings.audioOutput)) },
                            )
                        }
                        if (settings.audioOutput.allowsPassthrough) {
                            item {
                                SettingToggleRow(
                                    title = "Passthrough (eARC / ARC)",
                                    subtitle = "Sends Dolby and DTS untouched to a soundbar or receiver, which then does the mixing. Off decodes them in " +
                                        "Harbor. Only for the Automatic and eARC / ARC outputs.",
                                    checked = settings.earcPassthroughEnabled,
                                    onToggle = { viewModel.setEarcPassthrough(!settings.earcPassthroughEnabled) },
                                )
                            }
                        }
                        item { SettingSectionHeader("MIX FOR ${audioOutput.kind.label.uppercase()}") }
                        item {
                            SettingStepperRow(
                                title = SPEAKER_LAYOUT_OPTION.title,
                                subtitle = SPEAKER_LAYOUT_OPTION.help,
                                valueText = SPEAKER_LAYOUT_OPTION.valueText(audioProfile),
                                onCycle = { viewModel.cycleAudioOption(audioOutput.kind, SPEAKER_LAYOUT_OPTION) },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Sound Levels",
                                subtitle = "Opens a page with dialogue, surround and bass levels, a volume boost and speaker fill.",
                                valueText = soundLevelsSummary(audioProfile),
                                modifier = if (backFrom == SettingsCategory.SOUND_LEVELS) {
                                    Modifier.focusRequester(firstSettingFocusRequester)
                                } else {
                                    Modifier
                                },
                                onCycle = { showCategory(SettingsCategory.SOUND_LEVELS) },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = SOUND_RANGE_OPTION.title,
                                subtitle = SOUND_RANGE_OPTION.help,
                                valueText = SOUND_RANGE_OPTION.valueText(audioProfile),
                                onCycle = { viewModel.cycleAudioOption(audioOutput.kind, SOUND_RANGE_OPTION) },
                            )
                        }
                        item { SettingSectionHeader("EVERY OUTPUT") }
                        item {
                            SettingToggleRow(
                                title = "Night Mode (Late-Night DRC)",
                                subtitle = "Softens loud peaks and lifts quiet dialogue. Off leaves the sound untouched. Has no effect on sound passed through over eARC.",
                                checked = settings.nightModeEnabled,
                                onToggle = { viewModel.setNightModeEnabled(!settings.nightModeEnabled) },
                            )
                        }
                        item {
                            val audioDisplay = if (settings.defaultAudioLanguage.equals("auto", ignoreCase = true) ||
                                settings.defaultAudioLanguage.isBlank()
                            ) {
                                "Media Default"
                            } else {
                                settings.defaultAudioLanguage.uppercase(Locale.US)
                            }
                            SettingStepperRow(
                                title = "Preferred Audio Language",
                                subtitle = "Media Default picks the container's default track; press OK to override",
                                valueText = audioDisplay,
                                isLastRow = true,
                                onCycle = {
                                    val next = cycleList(LANG_PRESETS, settings.defaultAudioLanguage.lowercase(Locale.US))
                                    viewModel.setDefaultAudioLanguage(next)
                                },
                            )
                        }
                    }

                    SettingsCategory.SOUND_LEVELS -> {
                        itemsIndexed(SOUND_LEVEL_OPTIONS) { index, option ->
                            SettingStepperRow(
                                title = option.title,
                                subtitle = "For ${audioOutput.kind.label}. ${option.help}",
                                valueText = option.valueText(audioProfile),
                                isFirstRow = index == 0,
                                isLastRow = index == SOUND_LEVEL_OPTIONS.lastIndex,
                                modifier = if (index == 0) Modifier.focusRequester(firstSettingFocusRequester) else Modifier,
                                onCycle = { viewModel.cycleAudioOption(audioOutput.kind, option) },
                            )
                        }
                    }

                    SettingsCategory.SUBTITLES -> {
                        item {
                            SettingStepperRow(
                                title = "Subtitle Color",
                                subtitle = "Applies to text subtitles (SRT / VTT / ASS) when supported; default matches SBS Australia yellow",
                                valueText = settings.subtitleColor.label,
                                swatchColor = Color(settings.subtitleColor.sdrRgb or 0xFF000000.toInt()),
                                isFirstRow = true,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onCycle = {
                                    val presets = SubtitleColorPreset.entries
                                    val next = presets[(settings.subtitleColor.ordinal + 1) % presets.size]
                                    viewModel.setSubtitleColor(next)
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Subtitle Font",
                                subtitle = "Press OK to switch between SBS Broadcast Sans, Bold, and system typefaces",
                                valueText = settings.subtitleFont.label,
                                onCycle = {
                                    val presets = SubtitleFontPreset.entries
                                    val next = presets[(settings.subtitleFont.ordinal + 1) % presets.size]
                                    viewModel.setSubtitleFont(next)
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Subtitle Outline",
                                subtitle = "SBS style uses a crisp black outline around yellow text",
                                valueText = settings.subtitleEdge.label,
                                onCycle = {
                                    val presets = SubtitleEdgePreset.entries
                                    val next = presets[(settings.subtitleEdge.ordinal + 1) % presets.size]
                                    viewModel.setSubtitleEdge(next)
                                },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Override Embedded Subtitle Colors",
                                subtitle = "Force Harbor's selected subtitle color instead of file-embedded text styling.",
                                checked = settings.overrideEmbeddedSubtitleStyles,
                                onToggle = { viewModel.setOverrideEmbeddedSubtitleStyles(!settings.overrideEmbeddedSubtitleStyles) },
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Ultrawide Letterbox Caption Shift",
                                subtitle = "Shift 2.39:1 / 2.35:1 frames upward so captions sit cleanly inside the lower black bar.",
                                checked = settings.ultrawideSubtitleShiftEnabled,
                                onToggle = { viewModel.setUltrawideSubtitleShift(!settings.ultrawideSubtitleShiftEnabled) },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Subtitle Font Size",
                                subtitle = "Press OK to cycle text size",
                                valueText = "${settings.subtitleFontSizeSp.toInt()} sp",
                                onCycle = {
                                    val next = cycleNearestFloat(FONT_SIZE_PRESETS, settings.subtitleFontSizeSp)
                                    viewModel.setSubtitleFontSize(next)
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Subtitle Opacity",
                                subtitle = "Press OK to cycle opacity",
                                valueText = "${(settings.subtitleOpacity * 100f).roundToInt()}%",
                                onCycle = {
                                    val next = cycleNearestFloat(OPACITY_PRESETS, settings.subtitleOpacity)
                                    viewModel.setSubtitleOpacity(next)
                                },
                            )
                        }
                        item {
                            SettingStepperRow(
                                title = "Subtitle Vertical Position",
                                subtitle = "Distance above bottom edge of screen",
                                valueText = "${(settings.subtitleVerticalOffsetFraction * 100f).roundToInt()}%",
                                onCycle = {
                                    val next = cycleNearestFloat(OFFSET_PRESETS, settings.subtitleVerticalOffsetFraction)
                                    viewModel.setSubtitleVerticalOffset(next)
                                },
                            )
                        }
                        item {
                            val subDisplay = if (settings.defaultSubtitleLanguage.equals("auto", ignoreCase = true) ||
                                settings.defaultSubtitleLanguage.isBlank()
                            ) {
                                "Forced Only"
                            } else {
                                settings.defaultSubtitleLanguage.uppercase(Locale.US)
                            }
                            SettingStepperRow(
                                title = "Preferred Subtitle Language",
                                subtitle = "Forced Only ignores default full subtitles and keeps forced tracks active",
                                valueText = subDisplay,
                                isLastRow = true,
                                onCycle = {
                                    val next = cycleList(LANG_PRESETS, settings.defaultSubtitleLanguage.lowercase(Locale.US))
                                    viewModel.setDefaultSubtitleLanguage(next)
                                },
                            )
                        }
                    }

                    SettingsCategory.LIBRARY -> {
                        item { SettingSectionHeader("LIBRARY SCANNING") }
                        item {
                            SettingActionRow(
                                title = "Scan & Scrape All Library Folders",
                                subtitle = if (libraryFolders.isEmpty()) {
                                    "No folders marked yet (go to Sources -> Mark Folder), scrapes unmatched indexed items"
                                } else {
                                    "Scan ${libraryFolders.size} marked folder(s) (Films & TV Shows) and scrape TMDB metadata"
                                },
                                actionLabel = "Scan & Scrape",
                                isFirstRow = true,
                                onClick = { viewModel.scanAndScrapeAllLibraryFolders() },
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Scan on Launch",
                                subtitle = "Look for new files in your marked folders and scrape them when Harbor opens, or when you come back " +
                                    "to it after half an hour. It runs quietly and only speaks up if it adds something.",
                                checked = settings.scanOnLaunch,
                                onToggle = { viewModel.setScanOnLaunch(!settings.scanOnLaunch) },
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Clean Unscraped Cache",
                                subtitle = "Remove browsed/unmarked items that have no TMDB metadata from library cache",
                                actionLabel = "Clean",
                                onClick = { viewModel.cleanUnscrapedEntries() },
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Excluded Library Items",
                                subtitle = if (excludedItems.isEmpty()) {
                                    "No items removed & excluded from library scans"
                                } else {
                                    "${excludedItems.size} item(s) hidden from future scans — restore anytime"
                                },
                                actionLabel = if (excludedItems.isEmpty()) "0 Items" else "Manage (${excludedItems.size})",
                                isLastRow = libraryFolders.isEmpty(),
                                onClick = { showExcludedDialog = true },
                            )
                        }
                        item { SettingSectionHeader("MARKED SCRAPE FOLDERS") }
                        if (libraryFolders.isEmpty()) {
                            item {
                                Text(
                                    text = "Open Sources, navigate to a Film or TV Shows folder, and select Mark Folder to manage scrape paths here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = HarborColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                )
                            }
                        } else {
                            itemsIndexed(libraryFolders, key = { _, it -> "${it.sourceId}::${it.folderId}" }) { idx, folder ->
                                val typeLabel = when (folder.contentType) {
                                    LibraryContentType.MOVIES -> "Films"
                                    LibraryContentType.TV_SHOWS -> "TV Shows"
                                    else -> "Auto-Sort"
                                }
                                SettingActionRow(
                                    title = "${folder.sourceName}: ${folder.folderPath}",
                                    subtitle = "Marked as $typeLabel",
                                    actionLabel = "Remove",
                                        isLastRow = idx == libraryFolders.lastIndex,
                                    onClick = {
                                        scope.launch { firstSettingFocusRequester.requestFocusWithRetry() }
                                        viewModel.unmarkLibraryFolder(folder.sourceId, folder.folderId)
                                    },
                                )
                            }
                        }
                    }

                    SettingsCategory.METADATA -> {
                        item { SettingSectionHeader("TMDB CREDENTIALS") }
                        item {
                            val masked = if (settings.tmdbApiKey.isBlank()) {
                                "Not configured (tap OK to enter)"
                            } else {
                                "Configured (••••${settings.tmdbApiKey.takeLast(4)})"
                            }
                            SettingActionRow(
                                title = "TMDB API Key / Bearer Token",
                                subtitle = masked,
                                actionLabel = "Edit",
                                isFirstRow = true,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onClick = { editingTmdbKey = true },
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Test TMDB Connection",
                                subtitle = "Verify API key / read access token against api.themoviedb.org",
                                actionLabel = "Test",
                                onClick = { viewModel.testTmdbKey(settings.tmdbApiKey) },
                            )
                        }
                        item { SettingSectionHeader("TITLES AND DESCRIPTIONS") }
                        item {
                            SettingStepperRow(
                                title = "Language",
                                subtitle = "For titles, descriptions and posters fetched from now on. Untranslated descriptions stay in English",
                                valueText = tmdbLanguageLabel(settings.tmdbLanguage),
                                onCycle = { viewModel.setTmdbLanguage(cycleList(TMDB_LANGUAGES, settings.tmdbLanguage)) },
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Refresh All Titles",
                                subtitle = "Fetch every title you already have again, in this language. Keeps your own names and ratings",
                                actionLabel = "Refresh",
                                onClick = { viewModel.refreshMatchedTitles() },
                            )
                        }
                        item { SettingSectionHeader("TMDB ACCOUNT (FOR RATINGS)") }
                        item {
                            val isSignedIn = settings.tmdbSessionId.isNotBlank()
                            SettingActionRow(
                                title = "TMDB Account Sign-In",
                                subtitle = if (isSignedIn) {
                                    "Signed in as ${settings.tmdbAccountName.ifBlank { "TMDB User" }} (syncs ratings)"
                                } else {
                                    "Not signed in — QR code approval required to submit & update TMDB ratings"
                                },
                                actionLabel = if (isSignedIn) "Sign Out" else "Sign In (QR)",
                                isLastRow = true,
                                onClick = {
                                    if (isSignedIn) viewModel.signOutTmdbAccount()
                                    else showTmdbSignIn = true
                                },
                            )
                        }
                        item {
                            Text(
                                text = "Manage marked scrape folders and start library scans under Library.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = HarborColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                    }

                    SettingsCategory.SYNC -> {
                        item {
                            SettingToggleRow(
                                title = "Sync Through Beacon",
                                subtitle = "Share with other TVs running Harbor through your Beacon server (0.9 or newer). " +
                                    "A TV that joins takes over the shared settings and keeps the newest watch history.",
                                checked = settings.syncEnabled,
                                isFirstRow = true,
                                isLastRow = !settings.syncEnabled,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onToggle = { viewModel.setSyncEnabled(!settings.syncEnabled) },
                            )
                        }
                        if (settings.syncEnabled) {
                            item {
                                SettingActionRow(
                                    title = "Sync Now",
                                    subtitle = "$syncStatus. Harbor also syncs by itself: after changes here, and every minute for changes from other TVs.",
                                    actionLabel = "Sync",
                                    onClick = { viewModel.syncNow() },
                                )
                            }
                            item { SettingSectionHeader("WHAT THIS TV SHARES") }
                            item {
                                SettingToggleRow(
                                    title = "Settings",
                                    subtitle = "Theme, views, Home, side menu, subtitles and languages. eARC, night mode, the audio output, frame rate " +
                                        "matching and ambient effects stay per TV because they depend on the TV and its speakers.",
                                    checked = settings.syncSettings,
                                    onToggle = { viewModel.setSyncSettings(!settings.syncSettings) },
                                )
                            }
                            item {
                                SettingToggleRow(
                                    title = "Watch History",
                                    subtitle = "Resume points and watched marks, so you can stop on one TV and continue on another",
                                    checked = settings.syncHistory,
                                    onToggle = { viewModel.setSyncHistory(!settings.syncHistory) },
                                )
                            }
                            item {
                                SettingToggleRow(
                                    title = "Playlists",
                                    subtitle = "Playlists and their pins. Deleting a playlist here deletes it on every TV that shares playlists.",
                                    checked = settings.syncPlaylists,
                                    onToggle = { viewModel.setSyncPlaylists(!settings.syncPlaylists) },
                                )
                            }
                            item {
                                SettingToggleRow(
                                    title = "Library Folders",
                                    subtitle = "Marked folders on Beacon and other DLNA servers. Unmarking one here unmarks it on every TV that shares " +
                                        "folders. SMB and USB folders stay on this TV, and SMB passwords are never sent.",
                                    checked = settings.syncFolders,
                                    onToggle = { viewModel.setSyncFolders(!settings.syncFolders) },
                                )
                            }
                            item {
                                SettingToggleRow(
                                    title = "TMDB Sign-In",
                                    subtitle = "Your TMDB key and account session. Beacon has no login, so anyone on your home network could read them.",
                                    checked = settings.syncTmdb,
                                    isLastRow = true,
                                    onToggle = { viewModel.setSyncTmdb(!settings.syncTmdb) },
                                )
                            }
                        }
                    }

                    SettingsCategory.WEB_CONFIG -> {
                        item {
                            WebConfigPane(viewModel = viewModel, firstFocusRequester = firstSettingFocusRequester)
                        }
                    }

                    SettingsCategory.STORAGE -> {
                        val mb = String.format(Locale.US, "%.1f MB", cacheBytes / (1024f * 1024f))
                        item {
                            SettingActionRow(
                                title = "Clear Artwork Disk Cache",
                                subtitle = "Current Coil cache usage: $mb (512 MB max)",
                                actionLabel = "Clear",
                                isFirstRow = true,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onClick = { viewModel.clearImageCache() },
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Export Database to USB / Local",
                                subtitle = "Save watch history, metadata, playlists and sources to a .db file. The file includes SMB share passwords: keep it private.",
                                actionLabel = "Export",
                                onClick = { exportDbLauncher.launch(DatabaseBackupManager.defaultBackupFilename()) },
                            )
                        }
                        item {
                            SettingActionRow(
                                title = "Restore Database from USB / Local",
                                subtitle = "Import a previously exported Harbor SQLite backup",
                                actionLabel = "Restore",
                                isLastRow = smbSources.isEmpty(),
                                onClick = { importDbLauncher.launch(arrayOf("*/*")) },
                            )
                        }
                        if (smbSources.isNotEmpty()) {
                            val safeSmbIdx = selectedSmbBackupIdx.coerceIn(0, smbSources.lastIndex)
                            val targetSmb = smbSources[safeSmbIdx]
                            if (smbSources.size > 1) {
                                item {
                                    SettingActionRow(
                                        title = "SMB Backup Target Share",
                                        subtitle = "${targetSmb.name} (//${targetSmb.host}/${targetSmb.shareName})",
                                        actionLabel = "Next",
                                                onClick = { selectedSmbBackupIdx = (safeSmbIdx + 1) % smbSources.size },
                                    )
                                }
                            }
                            item {
                                SettingActionRow(
                                    title = "SMB Backup Filename (${targetSmb.name})",
                                    subtitle = smbBackupPath,
                                    actionLabel = "Edit",
                                        onClick = { editingSmbPath = true },
                                )
                            }
                            item {
                                SettingActionRow(
                                    title = "Export Database to SMB Share",
                                    subtitle = "Write $smbBackupPath to //${targetSmb.host}/${targetSmb.shareName} (includes SMB passwords: keep the share private)",
                                    actionLabel = "Export",
                                        onClick = { viewModel.exportBackupToSmb(targetSmb, smbBackupPath) },
                                )
                            }
                            item {
                                SettingActionRow(
                                    title = "Restore Database from SMB Share",
                                    subtitle = "Load $smbBackupPath from //${targetSmb.host}/${targetSmb.shareName}",
                                    actionLabel = "Restore",
                                        isLastRow = true,
                                    onClick = { confirmSmbRestoreTarget = targetSmb },
                                )
                            }
                        }
                    }

                    SettingsCategory.ABOUT -> {
                        item {
                            SettingActionRow(
                                title = "Harbor TV Player",
                                subtitle = "Hardware MediaCodec SurfaceView pipeline with NextLib FFmpeg audio fallback, SSDP/SOAP UPnP, SMBj 32 MB ring buffer, and Room FTS4.",
                                actionLabel = "v${BuildConfig.VERSION_NAME}",
                                isFirstRow = true,
                                isLastRow = lastCrash == null,
                                modifier = Modifier.focusRequester(firstSettingFocusRequester),
                                onClick = {},
                            )
                        }
                        lastCrash?.let { crash ->
                            item {
                                SettingActionRow(
                                    title = "Last crash",
                                    subtitle = crash.lines().take(2).joinToString("\n").take(300),
                                    actionLabel = "View",
                                    isLastRow = true,
                                    onClick = { showLastCrash = true },
                                )
                            }
                        }
                        item {
                            Text(
                                text = "Package: ${BuildConfig.APPLICATION_ID}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = HarborColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    lastCrash?.takeIf { showLastCrash }?.let { crash ->
        ConfirmActionDialog(
            title = "Last crash",
            message = crash.lines().joinToString("\n") { it.trim() },
            messageStyle = MaterialTheme.typography.bodyMedium,
            confirmLabel = "Clear",
            destructive = false,
            defaultFocusCancel = true,
            onConfirm = {
                // Its row is about to go, so the highlight moves first
                firstSettingFocusRequester.requestFocus()
                CrashLog.clear(context)
                lastCrash = null
            },
            onDismiss = { showLastCrash = false },
        )
    }

    if (editingTmdbKey) {
        SettingTextInputDialog(
            title = "TMDB API Key / Bearer Token",
            label = "v3 API Key or v4 Read Token",
            initialValue = settings.tmdbApiKey,
            onSave = {
                viewModel.updateTmdbKey(it)
                editingTmdbKey = false
            },
            onDismiss = { editingTmdbKey = false },
        )
    }

    if (editingSmbPath) {
        SettingTextInputDialog(
            title = "SMB Backup Filename",
            label = "Relative path inside share",
            initialValue = smbBackupPath,
            onSave = {
                if (it.isNotBlank()) smbBackupPath = it.trim()
                editingSmbPath = false
            },
            onDismiss = { editingSmbPath = false },
        )
    }

    if (showTmdbSignIn) {
        TmdbAccountSignInDialog(
            viewModel = viewModel,
            onSignedIn = { showTmdbSignIn = false },
            onDismiss = { showTmdbSignIn = false },
        )
    }

    if (showExcludedDialog) {
        ExcludedItemsDialog(
            items = excludedItems,
            onRestore = { fp -> viewModel.restoreExcludedItem(fp) },
            onRestoreAll = {
                viewModel.clearAllExcludedItems()
                showExcludedDialog = false
            },
            onDismiss = { showExcludedDialog = false },
        )
    }

    confirmSmbRestoreTarget?.let { targetSmb ->
        ConfirmActionDialog(
            title = "Restore Database from SMB?",
            message = "This will replace your current Harbor library, watch history, and playlists with //${targetSmb.host}/${targetSmb.shareName}/$smbBackupPath.",
            confirmLabel = "Restore",
            destructive = true,
            defaultFocusCancel = true,
            onConfirm = {
                viewModel.importBackupFromSmb(targetSmb, smbBackupPath, onBeforeRestore = onBeforeDbRestore)
            },
            onDismiss = { confirmSmbRestoreTarget = null },
        )
    }

    confirmUriRestoreTarget?.let { targetUri ->
        ConfirmActionDialog(
            title = "Restore Database Backup?",
            message = "This will replace your current Harbor library, watch history, and playlists with the selected backup file.",
            confirmLabel = "Restore",
            destructive = true,
            defaultFocusCancel = true,
            onConfirm = {
                viewModel.importBackupFromUri(targetUri, onBeforeRestore = onBeforeDbRestore)
            },
            onDismiss = { confirmUriRestoreTarget = null },
        )
    }
}

@Composable
private fun ExcludedItemsDialog(
    items: List<com.harbor.tv.data.db.ExcludedLibraryItemEntity>,
    onRestore: (String) -> Unit,
    onRestoreAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    LaunchedEffect(items.isEmpty()) {
        if (items.isEmpty()) {
            closeFocus.requestFocusWithRetry()
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 500.dp, max = 680.dp)
                .heightIn(max = 460.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(22.dp)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Excluded Library Items (${items.size})", style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            if (items.isEmpty()) {
                Text(
                    "No items are currently excluded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HarborColors.TextSecondary,
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                ) {
                    itemsIndexed(items, key = { _, it -> it.fingerprint }) { idx, entry ->
                        Surface(
                            onClick = { onRestore(entry.fingerprint) },
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = HarborColors.Bg,
                                focusedContainerColor = HarborColors.SurfaceHighlight,
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(8.dp)),
                            ),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { if (idx == 0) it.focusRequester(firstFocus) else it }
                                .listEdgeProperties(
                                    index = idx,
                                    totalCount = items.size,
                                    blockLeft = true,
                                    blockRight = true,
                                    blockDownOnLast = false,
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(entry.displayTitle.ifBlank { entry.relativePath }, style = MaterialTheme.typography.titleMedium, color = HarborColors.TextPrimary)
                                    if (entry.relativePath.isNotBlank()) {
                                        Text(entry.relativePath, style = MaterialTheme.typography.labelMedium, color = HarborColors.TextMuted)
                                    }
                                }
                                Text("Restore", style = MaterialTheme.typography.labelMedium, color = HarborColors.Cyan)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (items.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onRestoreAll,
                        modifier = Modifier.containFocusEdges(blockLeft = true, blockDown = true),
                    ) { Text("Restore All") }
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .focusRequester(closeFocus)
                        .let { if (items.isEmpty()) it.focusRequester(firstFocus) else it }
                        .containFocusEdges(blockRight = true, blockDown = true),
                ) { Text("Close") }
            }
        }
    }
}

@Composable
private fun SettingSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = HarborColors.Cyan,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp),
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    isFirstRow: Boolean = false,
    isLastRow: Boolean = false,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) = SettingRow(title, subtitle, isFirstRow, isLastRow, onToggle, modifier) {
    Text(
        text = if (checked) "ON" else "OFF",
        style = MaterialTheme.typography.labelMedium,
        color = if (checked) HarborColors.Cyan else HarborColors.TextMuted,
    )
    Switch(checked = checked, onCheckedChange = null)
}

@Composable
private fun SettingStepperRow(
    title: String,
    subtitle: String,
    valueText: String,
    swatchColor: Color? = null,
    isFirstRow: Boolean = false,
    isLastRow: Boolean = false,
    onCycle: () -> Unit,
    modifier: Modifier = Modifier,
) = SettingRow(title, subtitle, isFirstRow, isLastRow, onCycle, modifier) {
    if (swatchColor != null) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(swatchColor),
        )
    }
    Text(valueText, style = MaterialTheme.typography.titleMedium, color = HarborColors.Cyan, maxLines = 1)
    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HarborColors.TextSecondary, modifier = Modifier.size(18.dp))
}

@Composable
private fun SettingActionRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    isFirstRow: Boolean = false,
    isLastRow: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = SettingRow(title, subtitle, isFirstRow, isLastRow, onClick, modifier) {
    Text(actionLabel, style = MaterialTheme.typography.titleMedium, color = HarborColors.Cyan, maxLines = 1)
}

/** One line per setting. [subtitle] shows in the side panel while the row is highlighted. */
@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    isFirstRow: Boolean,
    isLastRow: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    value: @Composable RowScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val help = LocalSettingHelp.current
    if (focused) SideEffect { help.value = SettingHelp(title, subtitle) }
    Surface(
        onClick = onClick,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = HarborColors.Surface.copy(alpha = 0.6f),
            focusedContainerColor = HarborColors.SurfaceHighlight,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(12.dp)),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .containFocusEdges(blockRight = true, blockUp = isFirstRow, blockDown = isLastRow)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = HarborColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            value()
        }
    }
}

internal fun hdrPreferenceLabel(preferHdr10: Boolean) = if (preferHdr10) "HDR10+ / HDR10" else "Dolby Vision"

internal fun spotlightTimerLabel(seconds: Int) = if (seconds == 0) "Timer off" else "$seconds seconds"

/** The first Settings screen: one tile per category, each showing its current state. */
@Composable
private fun SettingsHub(
    selected: SettingsCategory,
    selectedFocusRequester: FocusRequester,
    summary: (SettingsCategory) -> String,
    onOpen: (SettingsCategory) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 10.dp, top = 18.dp, end = 10.dp, bottom = 22.dp)
            .riseIn(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = HarborColors.TextPrimary)
        val rows = SettingsCategory.entries.filter { it.parent == null }.chunked(HUB_COLUMNS)
        rows.forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.weight(1f)) {
                row.forEachIndexed { column, category ->
                    Surface(
                        onClick = { onOpen(category) },
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = HarborColors.Surface.copy(alpha = 0.6f),
                            focusedContainerColor = HarborColors.SurfaceHighlight,
                        ),
                        border = ClickableSurfaceDefaults.border(
                            focusedBorder = Border(BorderStroke(2.dp, HarborColors.Cyan), shape = RoundedCornerShape(16.dp)),
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(16.dp)),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .let { if (category == selected) it.focusRequester(selectedFocusRequester) else it }
                            .containFocusEdges(
                                blockUp = rowIndex == 0,
                                blockDown = rowIndex == rows.lastIndex,
                                blockRight = column == row.lastIndex,
                            ),
                    ) {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            Icon(
                                imageVector = category.icon,
                                contentDescription = null,
                                tint = HarborColors.Cyan,
                                modifier = Modifier.size(30.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            Text(category.label, style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary, maxLines = 2)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = summary(category),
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

/** One category at full width: rows on the left, an explanation of the highlighted one on the right. */
@Composable
private fun SettingsPage(
    category: SettingsCategory,
    firstRowFocusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    rows: LazyListScope.() -> Unit,
) {
    val help = remember { mutableStateOf<SettingHelp?>(null) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 10.dp, top = 18.dp, end = 10.dp)
            .riseIn(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(category.icon, contentDescription = null, tint = HarborColors.Cyan, modifier = Modifier.size(24.dp))
            Text(category.label, style = MaterialTheme.typography.headlineMedium, color = HarborColors.TextPrimary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), modifier = Modifier.weight(1f)) {
            CompositionLocalProvider(LocalSettingHelp provides help) {
                LazyColumn(
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusRestorer(firstRowFocusRequester)
                        .focusGroup()
                        .onFocusChanged { onFocusChanged(it.hasFocus) },
                    content = rows,
                )
            }
            // Web Config needs the full width for its QR code
            if (category != SettingsCategory.WEB_CONFIG) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .width(256.dp)
                        .padding(top = 12.dp),
                ) {
                    help.value?.let {
                        Text(it.title, style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
                        Text(it.text, style = MaterialTheme.typography.bodyLarge, color = HarborColors.TextSecondary)
                    }
                    Text("Back returns to ${category.parent?.label ?: "all settings"}", style = MaterialTheme.typography.labelMedium, color = HarborColors.TextMuted)
                }
            }
        }
    }
}

@Composable
private fun SettingTextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstFocus.requestFocusWithRetry()
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(min = 440.dp, max = 600.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(HarborColors.Surface)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = HarborColors.TextPrimary)
            HarborTextField(
                value = value,
                onValueChange = { value = it },
                label = label,
                modifier = Modifier.focusRequester(firstFocus),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onSave(value.trim()) }) { Text("Save") }
                OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}

private fun cycleList(options: List<String>, current: String): String {
    val idx = options.indexOf(current)
    return if (idx < 0) options.first() else options[(idx + 1) % options.size]
}

private fun cycleNearestFloat(options: List<Float>, current: Float): Float {
    val idx = options.indices.minByOrNull { kotlin.math.abs(options[it] - current) } ?: 0
    return options[(idx + 1) % options.size]
}

@Composable
private fun WebConfigPane(
    viewModel: HarborViewModel,
    firstFocusRequester: FocusRequester,
) {
    val context = LocalContext.current
    val app = context.applicationContext as HarborApplication
    val server = remember { WebConfigServer(app, viewModel) }
    val state by server.state.collectAsState()
    var restartNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(restartNonce) {
        server.start()
    }
    DisposableEffect(Unit) {
        onDispose {
            server.stop()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(HarborColors.Surface)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Scan with your phone, or open the address below on the same network, to manage sources, playlists and settings there. Keep this page open while you do.",
            style = MaterialTheme.typography.bodyLarge,
            color = HarborColors.TextSecondary,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isRunning && state.url.isNotBlank()) {
                QrCodeView(
                    content = state.url,
                    modifier = Modifier.size(190.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (state.isRunning) "SERVER ACTIVE (auto-stops when leaving this screen)" else "Server Stopped / Starting...",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.isRunning) HarborColors.Success else HarborColors.TextMuted,
                )
                if (state.url.isNotBlank()) {
                    Text(
                        text = state.url.substringBefore("#"),
                        style = MaterialTheme.typography.headlineSmall,
                        color = HarborColors.Cyan,
                    )
                    Text(
                        text = "Session PIN: ${state.pin}",
                        style = MaterialTheme.typography.titleMedium,
                        color = HarborColors.TextPrimary,
                    )
                }
                state.lastEvent?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = HarborColors.Success)
                }
                state.error?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodyMedium, color = HarborColors.Danger)
                }
                OutlinedButton(
                    onClick = { restartNonce++ },
                    modifier = Modifier
                        .focusRequester(firstFocusRequester)
                        .containFocusEdges(blockRight = true, blockUp = true, blockDown = true),
                ) {
                    Text("Restart Server & New PIN")
                }
            }
        }
    }
}
