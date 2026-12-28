package com.harbor.tv.webconfig

import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.ViewMode
import com.harbor.tv.data.settings.AppSettings
import com.harbor.tv.data.settings.AudioOutputKind
import com.harbor.tv.data.settings.HarborThemePreset
import com.harbor.tv.data.settings.HomeHeroStyle
import com.harbor.tv.data.settings.HomeRowCardStyle
import com.harbor.tv.data.settings.RatingDisplayMode
import com.harbor.tv.data.settings.SpotlightTransition
import com.harbor.tv.data.settings.SubtitleColorPreset
import com.harbor.tv.data.settings.SubtitleEdgePreset
import com.harbor.tv.data.settings.SubtitleFontPreset
import com.harbor.tv.player.AspectZoomMode
import com.harbor.tv.ui.HarborViewModel
import com.harbor.tv.ui.screens.FONT_SIZE_PRESETS
import com.harbor.tv.ui.screens.LANG_PRESETS
import com.harbor.tv.ui.screens.TMDB_LANGUAGES
import com.harbor.tv.ui.screens.hdrPreferenceLabel
import com.harbor.tv.ui.screens.tmdbLanguageLabel
import com.harbor.tv.ui.screens.OFFSET_PRESETS
import com.harbor.tv.ui.screens.OPACITY_PRESETS
import com.harbor.tv.ui.screens.SPOTLIGHT_COUNT_PRESETS
import com.harbor.tv.ui.screens.SPOTLIGHT_SECONDS_PRESETS
import com.harbor.tv.ui.screens.spotlightTimerLabel
import kotlinx.coroutines.Job
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One setting on the web page. [options] is empty for a switch, whose value is then 0 or 1;
 * otherwise the value is the chosen option's index, or -1 when the stored value isn't in the list.
 */
internal class WebSetting(
    val title: String,
    val help: String,
    val options: List<String>,
    val read: (AppSettings) -> Int,
    val write: HarborViewModel.(Int) -> Job,
)

private fun switch(
    title: String,
    read: (AppSettings) -> Boolean,
    write: HarborViewModel.(Boolean) -> Job,
    help: String = "",
) = WebSetting(title, help, emptyList(), { if (read(it)) 1 else 0 }, { write(it == 1) })

private fun <T> choice(
    title: String,
    values: List<T>,
    label: (T) -> String,
    read: (AppSettings) -> T,
    write: HarborViewModel.(T) -> Job,
    help: String = "",
) = WebSetting(title, help, values.map(label), { values.indexOf(read(it)) }, { write(values[it]) })

/** Like the TV, shows the preset closest to the stored number. */
private fun nearest(
    title: String,
    values: List<Float>,
    label: (Float) -> String,
    read: (AppSettings) -> Float,
    write: HarborViewModel.(Float) -> Job,
    help: String = "",
) = choice(title, values, label, { s -> values.minBy { abs(it - read(s)) } }, write, help)

private fun percent(value: Float) = "${(value * 100f).roundToInt()}%"

private fun languageLabel(code: String, auto: String) = when (code) {
    "auto" -> auto
    "und" -> "Unlabelled tracks"
    else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH)
}

private fun language(stored: String) = stored.lowercase(Locale.US).ifBlank { "auto" }

/** The TV's setting groups, in the TV's order. */
internal val WEB_SETTINGS: Map<String, List<WebSetting>> = linkedMapOf(
    "Appearance" to listOf(
        choice("Color theme", HarborThemePreset.entries, { it.label }, { it.themePreset }, { setThemePreset(it) }),
        switch("Ambient effects", { it.ambientEffectsEnabled }, { setAmbientEffects(it) }, "Blurred artwork behind every page"),
        choice("Movies view", ViewMode.entries, { it.label }, { it.defaultMoviesViewMode }, { setDefaultMoviesViewMode(it) }),
        choice("TV episodes view", ViewMode.entries, { it.label }, { it.defaultTvEpisodesViewMode }, { setDefaultTvEpisodesViewMode(it) }),
        choice("Files and sources view", FileBrowserViewMode.entries, { it.label }, { it.defaultSourcesViewMode }, { setDefaultSourcesViewMode(it) }),
        choice("Playlists view", ViewMode.entries, { it.label }, { it.defaultPlaylistsViewMode }, { setDefaultPlaylistsViewMode(it) }),
        choice("Ratings on posters", RatingDisplayMode.entries, { it.label }, { it.ratingDisplayMode }, { setRatingDisplayMode(it) }),
    ),
    "Home and menu" to listOf(
        choice("Spotlight size", HomeHeroStyle.entries, { it.label }, { it.homeHeroStyle }, { setHomeHeroStyle(it) }, "The large banner at the top of Home"),
        choice("Spotlight transition", SpotlightTransition.entries, { it.label }, { it.spotlightTransition }, { setSpotlightTransition(it) }),
        choice("Spotlight timer", SPOTLIGHT_SECONDS_PRESETS, ::spotlightTimerLabel, { it.spotlightSeconds }, { setSpotlightSeconds(it) }, "How long each title stays up"),
        choice("Titles in the spotlight", SPOTLIGHT_COUNT_PRESETS, { "$it" }, { it.spotlightCount }, { setSpotlightCount(it) }),
        switch("Keep cycling while highlighted", { it.spotlightCycleWhileFocused }, { setSpotlightCycleWhileFocused(it) }),
        switch("Codec and HDR badges", { it.homeShowHeroBadges }, { setHomeShowHeroBadges(it) }, "In the spotlight"),
        choice("Card style on Home", HomeRowCardStyle.entries, { it.label }, { it.homeRowCardStyle }, { setHomeRowCardStyle(it) }),
        switch("Continue Watching row", { it.homeShowContinueWatching }, { setHomeShowContinueWatching(it) }),
        switch("Recently Added row", { it.homeShowRecentlyAdded }, { setHomeShowRecentlyAdded(it) }),
        switch("Pinned playlists", { it.homeShowPinnedPlaylists }, { setHomeShowPinnedPlaylists(it) }),
        switch("Movies in the side menu", { it.showNavMovies }, { setShowNavMovies(it) }),
        switch("TV Shows in the side menu", { it.showNavTvShows }, { setShowNavTvShows(it) }),
        switch("Playlists in the side menu", { it.showNavPlaylists }, { setShowNavPlaylists(it) }),
        switch("Sources in the side menu", { it.showNavSources }, { setShowNavSources(it) }),
    ),
    "Playback and HDR" to listOf(
        choice("Aspect ratio", AspectZoomMode.entries, { it.label }, { AspectZoomMode.fromId(it.defaultAspectModeId) }, { setDefaultAspectMode(it) }),
        switch("Match frame rate", { it.autoFrameRateEnabled }, { setAutoFrameRate(it) }),
        choice("Preferred HDR format", listOf(false, true), { hdrPreferenceLabel(it) }, { it.preferHdr10 }, { setPreferHdr10(it) }, "For files that hold both"),
        switch("Dim controls and subtitles in HDR", { it.hdrSafeOsdEnabled }, { setHdrSafeOsd(it) }),
        switch("Next-up card", { it.nextUpEnabled }, { setNextUp(it) }, "Counts down before the next title"),
        switch("Cast to Harbor (DLNA)", { it.dlnaReceiverEnabled }, { setDlnaReceiverEnabled(it) }, "Lets phone apps play videos here while Harbor is open"),
    ),
    "Sound" to listOf(
        choice(
            "Audio output", AudioOutputKind.CHOICES, { it.label }, { it.audioOutput }, { setAudioOutput(it) },
            "Harbor keeps a mix for each one. Change it on the TV",
        ),
        switch("eARC passthrough", { it.earcPassthroughEnabled }, { setEarcPassthrough(it) }, "Sends the original audio to your receiver or soundbar. Only for Automatic and eARC / ARC"),
        switch("Night mode", { it.nightModeEnabled }, { setNightModeEnabled(it) }, "Softens loud peaks and lifts dialogue"),
        choice("Audio language", LANG_PRESETS, { languageLabel(it, "Media Default") }, { language(it.defaultAudioLanguage) }, { setDefaultAudioLanguage(it) }),
    ),
    "Subtitles" to listOf(
        choice("Color", SubtitleColorPreset.entries, { it.label }, { it.subtitleColor }, { setSubtitleColor(it) }),
        choice("Font", SubtitleFontPreset.entries, { it.label }, { it.subtitleFont }, { setSubtitleFont(it) }),
        choice("Outline", SubtitleEdgePreset.entries, { it.label }, { it.subtitleEdge }, { setSubtitleEdge(it) }),
        nearest("Size", FONT_SIZE_PRESETS, { "${it.toInt()} sp" }, { it.subtitleFontSizeSp }, { setSubtitleFontSize(it) }),
        nearest("Opacity", OPACITY_PRESETS, ::percent, { it.subtitleOpacity }, { setSubtitleOpacity(it) }),
        nearest("Height from the bottom", OFFSET_PRESETS, ::percent, { it.subtitleVerticalOffsetFraction }, { setSubtitleVerticalOffset(it) }),
        switch("Override colors in the file", { it.overrideEmbeddedSubtitleStyles }, { setOverrideEmbeddedSubtitleStyles(it) }),
        switch("Move ultrawide films up", { it.ultrawideSubtitleShiftEnabled }, { setUltrawideSubtitleShift(it) }, "Leaves room for subtitles in the lower black bar"),
        choice(
            "Subtitle language", LANG_PRESETS, { languageLabel(it, "Forced Only") }, { language(it.defaultSubtitleLanguage) },
            { setDefaultSubtitleLanguage(it) }, "Forced Only shows subtitles just for foreign dialogue",
        ),
    ),
    "Library" to listOf(
        switch("Scan on launch", { it.scanOnLaunch }, { setScanOnLaunch(it) }, "Looks for new files in your marked folders"),
    ),
    "Metadata (TMDB)" to listOf(
        choice(
            "Language", TMDB_LANGUAGES, ::tmdbLanguageLabel, { it.tmdbLanguage }, { setTmdbLanguage(it) },
            "For titles fetched from now on. To change the ones you have, use Refresh All Titles on the TV",
        ),
    ),
    "Sync between TVs" to listOf(
        switch("Sync through Beacon", { it.syncEnabled }, { setSyncEnabled(it) }, "Shares with other TVs running Harbor"),
        switch("Settings", { it.syncSettings }, { setSyncSettings(it) }),
        switch("Watch history", { it.syncHistory }, { setSyncHistory(it) }),
        switch("Playlists", { it.syncPlaylists }, { setSyncPlaylists(it) }),
        switch("Library folders", { it.syncFolders }, { setSyncFolders(it) }),
        switch("TMDB sign-in", { it.syncTmdb }, { setSyncTmdb(it) }, "Beacon has no login, so anyone on your home network could read it"),
    ),
)
