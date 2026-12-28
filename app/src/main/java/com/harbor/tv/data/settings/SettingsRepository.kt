package com.harbor.tv.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.harbor.tv.data.db.FileBrowserViewMode
import com.harbor.tv.data.db.ViewMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "harbor_settings")

enum class SubtitleColorPreset(
    val id: String,
    val label: String,
    val sdrRgb: Int,
    val hdrSafeRgb: Int,
) {
    YELLOW("YELLOW", "SBS Yellow", 0xFFE600, 0xB8A81A),
    WHITE("WHITE", "White", 0xECEFF4, 0xA8ADB8),
    CYAN("CYAN", "Harbor Cyan", 0x24B9FA, 0x5CA4C7),
    GREEN("GREEN", "Green", 0x4ADE80, 0x4A9E6B);

    companion object {
        fun fromId(id: String?): SubtitleColorPreset =
            entries.firstOrNull { it.id == id } ?: YELLOW
    }
}

enum class SubtitleFontPreset(val id: String, val label: String) {
    SBS_REGULAR("SBS_REGULAR", "SBS Broadcast (Sans)"),
    SBS_BOLD("SBS_BOLD", "SBS Broadcast Bold"),
    SYSTEM_SANS("SYSTEM_SANS", "System Sans"),
    SYSTEM_SERIF("SYSTEM_SERIF", "Serif");

    companion object {
        fun fromId(id: String?): SubtitleFontPreset =
            entries.firstOrNull { it.id == id } ?: SBS_REGULAR
    }
}

enum class SubtitleEdgePreset(val id: String, val label: String) {
    OUTLINE("OUTLINE", "Black Outline (SBS)"),
    DROP_SHADOW("DROP_SHADOW", "Drop Shadow"),
    NONE("NONE", "None");

    companion object {
        fun fromId(id: String?): SubtitleEdgePreset =
            entries.firstOrNull { it.id == id } ?: OUTLINE
    }
}

enum class HarborThemePreset(
    val id: String,
    val label: String,
    val accentRgb: Int,
) {
    HARBOR_CYAN("HARBOR_CYAN", "Harbor Cyan", 0x24B9FA),
    MIDNIGHT_AMBER("MIDNIGHT_AMBER", "Cinema Amber", 0xF59E0B),
    EMERALD_SLATE("EMERALD_SLATE", "Emerald Slate", 0x34D399),
    CRIMSON_NOIR("CRIMSON_NOIR", "Crimson Noir", 0xF43F5E),
    AMETHYST_DUSK("AMETHYST_DUSK", "Amethyst Dusk", 0xA78BFA),
    PURE_OLED("PURE_OLED", "Pure OLED Mono", 0xE2E8F0);

    companion object {
        fun fromId(id: String?): HarborThemePreset =
            entries.firstOrNull { it.id == id } ?: HARBOR_CYAN
    }
}

enum class HomeHeroStyle(val id: String, val label: String) {
    FULL("FULL", "Full Banner"),
    COMPACT("COMPACT", "Compact Banner"),
    HIDDEN("HIDDEN", "Hidden");

    companion object {
        fun fromId(id: String?): HomeHeroStyle =
            entries.firstOrNull { it.id == id } ?: FULL
    }
}

enum class SpotlightTransition(val id: String, val label: String) {
    FADE("FADE", "Crossfade"),
    SLIDE("SLIDE", "Slide"),
    RISE("RISE", "Rise"),
    ZOOM("ZOOM", "Cinematic Zoom"),
    NONE("NONE", "Instant");

    companion object {
        fun fromId(id: String?): SpotlightTransition =
            entries.firstOrNull { it.id == id } ?: FADE
    }
}

enum class HomeRowCardStyle(val id: String, val label: String) {
    POSTER("POSTER", "Poster (2:3)"),
    WIDE("WIDE", "Wide (16:9)");

    companion object {
        fun fromId(id: String?): HomeRowCardStyle =
            entries.firstOrNull { it.id == id } ?: POSTER
    }
}

enum class RatingDisplayMode(val id: String, val label: String) {
    OFF("OFF", "Off"),
    TMDB("TMDB", "TMDB Rating"),
    USER("USER", "My Rating"),
    BOTH("BOTH", "Both (TMDB & Mine)");

    companion object {
        fun fromId(id: String?): RatingDisplayMode =
            entries.firstOrNull { it.id == id } ?: OFF
    }
}

data class AppSettings(
    val tmdbApiKey: String = "",
    val tmdbSessionId: String = "",
    val tmdbAccountName: String = "",
    val ratingDisplayMode: RatingDisplayMode = RatingDisplayMode.OFF,
    val earcPassthroughEnabled: Boolean = false,
    val autoFrameRateEnabled: Boolean = true,
    val hdrSafeOsdEnabled: Boolean = true,
    val defaultAudioLanguage: String = "auto",
    val tmdbLanguage: String = "en",
    val defaultSubtitleLanguage: String = "auto",
    val subtitleFontSizeSp: Float = 24f,
    val subtitleOpacity: Float = 0.75f,
    val subtitleVerticalOffsetFraction: Float = 0.08f,
    val subtitleColor: SubtitleColorPreset = SubtitleColorPreset.YELLOW,
    val subtitleFont: SubtitleFontPreset = SubtitleFontPreset.SBS_REGULAR,
    val subtitleEdge: SubtitleEdgePreset = SubtitleEdgePreset.OUTLINE,
    val overrideEmbeddedSubtitleStyles: Boolean = true,
    val ultrawideSubtitleShiftEnabled: Boolean = false,
    val nightModeEnabled: Boolean = false,
    /** Key of the chosen audio device; blank follows the TV. */
    val audioDeviceKey: String = "",
    /** How sound is mixed for each audio device, by its key. */
    val audioProfiles: Map<String, AudioOutputProfile> = emptyMap(),
    val nextUpEnabled: Boolean = true,
    val themePreset: HarborThemePreset = HarborThemePreset.HARBOR_CYAN,
    val defaultMoviesViewMode: ViewMode = ViewMode.POSTER_GRID,
    val defaultTvEpisodesViewMode: ViewMode = ViewMode.WIDE_GRID,
    val defaultSourcesViewMode: FileBrowserViewMode = FileBrowserViewMode.LIST,
    val defaultPlaylistsViewMode: ViewMode = ViewMode.WIDE_GRID,
    val homeHeroStyle: HomeHeroStyle = HomeHeroStyle.FULL,
    val homeRowCardStyle: HomeRowCardStyle = HomeRowCardStyle.POSTER,
    val homeShowContinueWatching: Boolean = true,
    val homeShowRecentlyAdded: Boolean = true,
    val homeShowPinnedPlaylists: Boolean = true,
    val homeShowHeroBadges: Boolean = true,
    val showNavMovies: Boolean = true,
    val showNavTvShows: Boolean = true,
    val showNavPlaylists: Boolean = true,
    val showNavSources: Boolean = true,
    val defaultAspectModeId: String = "FIT",
    val spotlightTransition: SpotlightTransition = SpotlightTransition.FADE,
    /** Seconds each spotlight title stays up; 0 turns the timer off. */
    val spotlightSeconds: Int = 12,
    val spotlightCount: Int = 5,
    val spotlightCycleWhileFocused: Boolean = true,
    val ambientEffectsEnabled: Boolean = true,
    val scanOnLaunch: Boolean = true,
    /** Not synced: each TV decides for itself. */
    val dlnaReceiverEnabled: Boolean = false,
    /** For videos that hold both; off means Dolby Vision. Not synced: it depends on the TV. */
    val preferHdr10: Boolean = false,
    val syncEnabled: Boolean = false,
    val syncSettings: Boolean = true,
    val syncHistory: Boolean = true,
    val syncPlaylists: Boolean = true,
    val syncFolders: Boolean = true,
    val syncTmdb: Boolean = false,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val TMDB_SESSION_ID = stringPreferencesKey("tmdb_session_id")
        val TMDB_ACCOUNT_NAME = stringPreferencesKey("tmdb_account_name")
        val RATING_DISPLAY_MODE = stringPreferencesKey("rating_display_mode")
        val EARC_PASSTHROUGH = booleanPreferencesKey("earc_passthrough")
        val AUTO_FRAME_RATE = booleanPreferencesKey("auto_frame_rate")
        val HDR_SAFE_OSD = booleanPreferencesKey("hdr_safe_osd")
        val DEFAULT_AUDIO_LANG = stringPreferencesKey("default_audio_lang")
        val TMDB_LANGUAGE = stringPreferencesKey("tmdb_language")
        val DEFAULT_SUB_LANG = stringPreferencesKey("default_sub_lang")
        val SUB_FONT_SIZE = floatPreferencesKey("sub_font_size")
        val SUB_OPACITY = floatPreferencesKey("sub_opacity")
        val SUB_VERTICAL_OFFSET = floatPreferencesKey("sub_vertical_offset")
        val SUB_COLOR = stringPreferencesKey("sub_color")
        val SUB_FONT = stringPreferencesKey("sub_font")
        val SUB_EDGE = stringPreferencesKey("sub_edge")
        val SUB_OVERRIDE_STYLES = booleanPreferencesKey("sub_override_styles")
        val ULTRAWIDE_SUB_SHIFT = booleanPreferencesKey("ultrawide_sub_shift")
        val NIGHT_MODE_DRC = booleanPreferencesKey("night_mode_drc")
        val AUDIO_DEVICE = stringPreferencesKey("audio_device")
        val AUDIO_PROFILES = stringPreferencesKey("audio_profiles")
        val NEXT_UP_ENABLED = booleanPreferencesKey("next_up_enabled")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val DEFAULT_MOVIES_VIEW = stringPreferencesKey("default_movies_view")
        val DEFAULT_TV_EPISODES_VIEW = stringPreferencesKey("default_tv_episodes_view")
        val DEFAULT_SOURCES_VIEW = stringPreferencesKey("default_sources_view")
        val DEFAULT_PLAYLISTS_VIEW = stringPreferencesKey("default_playlists_view")
        val HOME_HERO_STYLE = stringPreferencesKey("home_hero_style")
        val HOME_ROW_CARD_STYLE = stringPreferencesKey("home_row_card_style")
        val HOME_SHOW_CONTINUE = booleanPreferencesKey("home_show_continue")
        val HOME_SHOW_RECENT = booleanPreferencesKey("home_show_recent")
        val HOME_SHOW_PINNED = booleanPreferencesKey("home_show_pinned")
        val HOME_SHOW_HERO_BADGES = booleanPreferencesKey("home_show_hero_badges")
        val SHOW_NAV_MOVIES = booleanPreferencesKey("show_nav_movies")
        val SHOW_NAV_TV_SHOWS = booleanPreferencesKey("show_nav_tv_shows")
        val SHOW_NAV_PLAYLISTS = booleanPreferencesKey("show_nav_playlists")
        val SHOW_NAV_SOURCES = booleanPreferencesKey("show_nav_sources")
        val DEFAULT_ASPECT_MODE = stringPreferencesKey("default_aspect_mode")
        val SPOTLIGHT_TRANSITION = stringPreferencesKey("spotlight_transition")
        val SPOTLIGHT_SECONDS = intPreferencesKey("spotlight_seconds")
        val SPOTLIGHT_COUNT = intPreferencesKey("spotlight_count")
        val SPOTLIGHT_CYCLE_FOCUSED = booleanPreferencesKey("spotlight_cycle_focused")
        val AMBIENT_EFFECTS = booleanPreferencesKey("ambient_effects")
        val SCAN_ON_LAUNCH = booleanPreferencesKey("scan_on_launch")
        val DLNA_RECEIVER_ENABLED = booleanPreferencesKey("dlna_receiver_enabled")
        val PREFER_HDR10 = booleanPreferencesKey("prefer_hdr10")
        val SYNC_ENABLED = booleanPreferencesKey("sync_enabled")
        val SYNC_SETTINGS = booleanPreferencesKey("sync_settings")
        val SYNC_HISTORY = booleanPreferencesKey("sync_history")
        val SYNC_PLAYLISTS = booleanPreferencesKey("sync_playlists")
        val SYNC_FOLDERS = booleanPreferencesKey("sync_folders")
        val SYNC_TMDB = booleanPreferencesKey("sync_tmdb")
    }

    // Shared between TVs through Beacon. An allow-list, so a new setting stays on this TV until someone decides
    // otherwise. Left out on purpose: eARC, night mode, the audio device options and frame-rate matching (they depend on
    // the TV and its speakers), visual effects (they depend on the TV's speed), and the sync switches themselves.
    private val syncedStrings = listOf(
        Keys.RATING_DISPLAY_MODE, Keys.DEFAULT_AUDIO_LANG, Keys.DEFAULT_SUB_LANG, Keys.SUB_COLOR, Keys.SUB_FONT,
        Keys.SUB_EDGE, Keys.THEME_PRESET, Keys.DEFAULT_MOVIES_VIEW, Keys.DEFAULT_TV_EPISODES_VIEW,
        Keys.DEFAULT_SOURCES_VIEW, Keys.DEFAULT_PLAYLISTS_VIEW, Keys.HOME_HERO_STYLE, Keys.HOME_ROW_CARD_STYLE,
        Keys.DEFAULT_ASPECT_MODE, Keys.SPOTLIGHT_TRANSITION, Keys.TMDB_LANGUAGE,
    )
    private val syncedBooleans = listOf(
        Keys.HDR_SAFE_OSD, Keys.SUB_OVERRIDE_STYLES, Keys.ULTRAWIDE_SUB_SHIFT, Keys.NEXT_UP_ENABLED,
        Keys.HOME_SHOW_CONTINUE, Keys.HOME_SHOW_RECENT, Keys.HOME_SHOW_PINNED, Keys.HOME_SHOW_HERO_BADGES,
        Keys.SHOW_NAV_MOVIES, Keys.SHOW_NAV_TV_SHOWS, Keys.SHOW_NAV_PLAYLISTS, Keys.SHOW_NAV_SOURCES,
        Keys.SPOTLIGHT_CYCLE_FOCUSED, Keys.SCAN_ON_LAUNCH,
    )
    private val syncedFloats = listOf(Keys.SUB_FONT_SIZE, Keys.SUB_OPACITY, Keys.SUB_VERTICAL_OFFSET)
    private val syncedInts = listOf(Keys.SPOTLIGHT_SECONDS, Keys.SPOTLIGHT_COUNT)
    private val tmdbStrings = listOf(Keys.TMDB_API_KEY, Keys.TMDB_SESSION_ID, Keys.TMDB_ACCOUNT_NAME)

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
        AppSettings(
            tmdbApiKey = prefs[Keys.TMDB_API_KEY] ?: "",
            tmdbSessionId = prefs[Keys.TMDB_SESSION_ID] ?: "",
            tmdbAccountName = prefs[Keys.TMDB_ACCOUNT_NAME] ?: "",
            ratingDisplayMode = RatingDisplayMode.fromId(prefs[Keys.RATING_DISPLAY_MODE]),
            earcPassthroughEnabled = prefs[Keys.EARC_PASSTHROUGH] ?: false,
            autoFrameRateEnabled = prefs[Keys.AUTO_FRAME_RATE] ?: true,
            hdrSafeOsdEnabled = prefs[Keys.HDR_SAFE_OSD] ?: true,
            defaultAudioLanguage = prefs[Keys.DEFAULT_AUDIO_LANG] ?: "auto",
            tmdbLanguage = prefs[Keys.TMDB_LANGUAGE] ?: "en",
            defaultSubtitleLanguage = prefs[Keys.DEFAULT_SUB_LANG] ?: "auto",
            subtitleFontSizeSp = (prefs[Keys.SUB_FONT_SIZE] ?: 24f).coerceIn(14f, 44f),
            subtitleOpacity = (prefs[Keys.SUB_OPACITY] ?: 0.75f).coerceIn(0.25f, 1f),
            subtitleVerticalOffsetFraction = (prefs[Keys.SUB_VERTICAL_OFFSET] ?: 0.08f).coerceIn(0.02f, 0.30f),
            subtitleColor = SubtitleColorPreset.fromId(prefs[Keys.SUB_COLOR]),
            subtitleFont = SubtitleFontPreset.fromId(prefs[Keys.SUB_FONT]),
            subtitleEdge = SubtitleEdgePreset.fromId(prefs[Keys.SUB_EDGE]),
            overrideEmbeddedSubtitleStyles = prefs[Keys.SUB_OVERRIDE_STYLES] ?: true,
            ultrawideSubtitleShiftEnabled = prefs[Keys.ULTRAWIDE_SUB_SHIFT] ?: false,
            nightModeEnabled = prefs[Keys.NIGHT_MODE_DRC] ?: false,
            audioDeviceKey = prefs[Keys.AUDIO_DEVICE] ?: "",
            audioProfiles = decodeAudioProfiles(prefs[Keys.AUDIO_PROFILES]),
            nextUpEnabled = prefs[Keys.NEXT_UP_ENABLED] ?: true,
            themePreset = HarborThemePreset.fromId(prefs[Keys.THEME_PRESET]),
            defaultMoviesViewMode = ViewMode.fromId(prefs[Keys.DEFAULT_MOVIES_VIEW] ?: ViewMode.POSTER_GRID.id),
            defaultTvEpisodesViewMode = ViewMode.fromId(prefs[Keys.DEFAULT_TV_EPISODES_VIEW] ?: ViewMode.WIDE_GRID.id),
            defaultSourcesViewMode = FileBrowserViewMode.fromId(prefs[Keys.DEFAULT_SOURCES_VIEW]),
            defaultPlaylistsViewMode = ViewMode.fromId(prefs[Keys.DEFAULT_PLAYLISTS_VIEW] ?: ViewMode.WIDE_GRID.id),
            homeHeroStyle = HomeHeroStyle.fromId(prefs[Keys.HOME_HERO_STYLE]),
            homeRowCardStyle = HomeRowCardStyle.fromId(prefs[Keys.HOME_ROW_CARD_STYLE]),
            homeShowContinueWatching = prefs[Keys.HOME_SHOW_CONTINUE] ?: true,
            homeShowRecentlyAdded = prefs[Keys.HOME_SHOW_RECENT] ?: true,
            homeShowPinnedPlaylists = prefs[Keys.HOME_SHOW_PINNED] ?: true,
            homeShowHeroBadges = prefs[Keys.HOME_SHOW_HERO_BADGES] ?: true,
            showNavMovies = prefs[Keys.SHOW_NAV_MOVIES] ?: true,
            showNavTvShows = prefs[Keys.SHOW_NAV_TV_SHOWS] ?: true,
            showNavPlaylists = prefs[Keys.SHOW_NAV_PLAYLISTS] ?: true,
            showNavSources = prefs[Keys.SHOW_NAV_SOURCES] ?: true,
            defaultAspectModeId = prefs[Keys.DEFAULT_ASPECT_MODE] ?: "FIT",
            spotlightTransition = SpotlightTransition.fromId(prefs[Keys.SPOTLIGHT_TRANSITION]),
            spotlightSeconds = (prefs[Keys.SPOTLIGHT_SECONDS] ?: 12).coerceIn(0, 120),
            spotlightCount = (prefs[Keys.SPOTLIGHT_COUNT] ?: 5).coerceIn(1, 20),
            spotlightCycleWhileFocused = prefs[Keys.SPOTLIGHT_CYCLE_FOCUSED] ?: true,
            ambientEffectsEnabled = prefs[Keys.AMBIENT_EFFECTS] ?: true,
            scanOnLaunch = prefs[Keys.SCAN_ON_LAUNCH] ?: true,
            dlnaReceiverEnabled = prefs[Keys.DLNA_RECEIVER_ENABLED] ?: false,
            preferHdr10 = prefs[Keys.PREFER_HDR10] ?: false,
            syncEnabled = prefs[Keys.SYNC_ENABLED] ?: false,
            syncSettings = prefs[Keys.SYNC_SETTINGS] ?: true,
            syncHistory = prefs[Keys.SYNC_HISTORY] ?: true,
            syncPlaylists = prefs[Keys.SYNC_PLAYLISTS] ?: true,
            syncFolders = prefs[Keys.SYNC_FOLDERS] ?: true,
            syncTmdb = prefs[Keys.SYNC_TMDB] ?: false,
        )
    }

    /** The shared settings that have been set on this TV, as JSON values. */
    suspend fun exportSynced(): Map<String, JsonPrimitive> = context.settingsDataStore.data.first().let { prefs ->
        buildMap {
            syncedStrings.forEach { k -> prefs[k]?.let { put(k.name, JsonPrimitive(it)) } }
            syncedBooleans.forEach { k -> prefs[k]?.let { put(k.name, JsonPrimitive(it)) } }
            syncedFloats.forEach { k -> prefs[k]?.let { put(k.name, JsonPrimitive(it)) } }
            syncedInts.forEach { k -> prefs[k]?.let { put(k.name, JsonPrimitive(it)) } }
        }
    }

    suspend fun exportTmdb(): Map<String, JsonPrimitive> = context.settingsDataStore.data.first().let { prefs ->
        buildMap { tmdbStrings.forEach { k -> prefs[k]?.let { put(k.name, JsonPrimitive(it)) } } }
    }

    /**
     * Stores settings from another TV; null removes one. Unknown names and wrong types are dropped: a value of
     * the wrong type would make every later read of the settings throw.
     */
    suspend fun importSynced(values: Map<String, JsonPrimitive?>) = update { prefs ->
        (syncedStrings + tmdbStrings).forEach { k ->
            if (k.name in values) values[k.name].let { v -> if (v == null) prefs.remove(k) else if (v.isString) prefs[k] = v.content }
        }
        syncedBooleans.forEach { k ->
            if (k.name in values) values[k.name].let { v -> if (v == null) prefs.remove(k) else v.booleanOrNull?.let { prefs[k] = it } }
        }
        syncedFloats.forEach { k ->
            if (k.name in values) values[k.name].let { v -> if (v == null) prefs.remove(k) else v.floatOrNull?.let { prefs[k] = it } }
        }
        syncedInts.forEach { k ->
            if (k.name in values) values[k.name].let { v -> if (v == null) prefs.remove(k) else v.intOrNull?.let { prefs[k] = it } }
        }
    }

    suspend fun setTmdbApiKey(key: String) = update { it[Keys.TMDB_API_KEY] = key.trim() }
    suspend fun setRatingDisplayMode(mode: RatingDisplayMode) = update { it[Keys.RATING_DISPLAY_MODE] = mode.id }
    suspend fun setTmdbAccountSession(sessionId: String, accountName: String) = update {
        it[Keys.TMDB_SESSION_ID] = sessionId.trim()
        it[Keys.TMDB_ACCOUNT_NAME] = accountName.trim()
    }
    suspend fun clearTmdbAccountSession() = update {
        it.remove(Keys.TMDB_SESSION_ID)
        it.remove(Keys.TMDB_ACCOUNT_NAME)
    }
    suspend fun setEarcPassthrough(enabled: Boolean) = update { it[Keys.EARC_PASSTHROUGH] = enabled }
    suspend fun setAutoFrameRate(enabled: Boolean) = update { it[Keys.AUTO_FRAME_RATE] = enabled }
    suspend fun setHdrSafeOsd(enabled: Boolean) = update { it[Keys.HDR_SAFE_OSD] = enabled }
    suspend fun setTmdbLanguage(lang: String) = update { it[Keys.TMDB_LANGUAGE] = lang }
    suspend fun setDefaultAudioLanguage(lang: String) = update { it[Keys.DEFAULT_AUDIO_LANG] = lang.trim() }
    suspend fun setDefaultSubtitleLanguage(lang: String) = update { it[Keys.DEFAULT_SUB_LANG] = lang.trim() }
    suspend fun setSubtitleFontSizeSp(size: Float) = update { it[Keys.SUB_FONT_SIZE] = size.coerceIn(14f, 44f) }
    suspend fun setSubtitleOpacity(opacity: Float) = update { it[Keys.SUB_OPACITY] = opacity.coerceIn(0.25f, 1.0f) }
    suspend fun setSubtitleVerticalOffsetFraction(fraction: Float) = update {
        it[Keys.SUB_VERTICAL_OFFSET] = fraction.coerceIn(0.02f, 0.30f)
    }
    suspend fun setSubtitleColor(preset: SubtitleColorPreset) = update { it[Keys.SUB_COLOR] = preset.id }
    suspend fun setSubtitleFont(preset: SubtitleFontPreset) = update { it[Keys.SUB_FONT] = preset.id }
    suspend fun setSubtitleEdge(preset: SubtitleEdgePreset) = update { it[Keys.SUB_EDGE] = preset.id }
    suspend fun setOverrideEmbeddedSubtitleStyles(enabled: Boolean) = update { it[Keys.SUB_OVERRIDE_STYLES] = enabled }
    suspend fun setUltrawideSubtitleShift(enabled: Boolean) = update { it[Keys.ULTRAWIDE_SUB_SHIFT] = enabled }
    suspend fun setNightModeEnabled(enabled: Boolean) = update { it[Keys.NIGHT_MODE_DRC] = enabled }
    suspend fun setAudioDevice(key: String) = update { it[Keys.AUDIO_DEVICE] = key }
    /** Changes the options of one audio device. The last value read is passed in, so quick presses don't get lost. */
    suspend fun updateAudioProfile(deviceKey: String, change: (AudioOutputProfile) -> AudioOutputProfile) = update {
        val profiles = decodeAudioProfiles(it[Keys.AUDIO_PROFILES])
        it[Keys.AUDIO_PROFILES] = encodeAudioProfiles(profiles + (deviceKey to change(profiles[deviceKey] ?: AudioOutputProfile())))
    }
    suspend fun setNextUpEnabled(enabled: Boolean) = update { it[Keys.NEXT_UP_ENABLED] = enabled }
    suspend fun setThemePreset(preset: HarborThemePreset) = update { it[Keys.THEME_PRESET] = preset.id }
    suspend fun setDefaultMoviesViewMode(mode: ViewMode) = update { it[Keys.DEFAULT_MOVIES_VIEW] = mode.id }
    suspend fun setDefaultTvEpisodesViewMode(mode: ViewMode) = update { it[Keys.DEFAULT_TV_EPISODES_VIEW] = mode.id }
    suspend fun setDefaultSourcesViewMode(mode: FileBrowserViewMode) = update { it[Keys.DEFAULT_SOURCES_VIEW] = mode.id }
    suspend fun setDefaultPlaylistsViewMode(mode: ViewMode) = update { it[Keys.DEFAULT_PLAYLISTS_VIEW] = mode.id }
    suspend fun setHomeHeroStyle(style: HomeHeroStyle) = update { it[Keys.HOME_HERO_STYLE] = style.id }
    suspend fun setHomeRowCardStyle(style: HomeRowCardStyle) = update { it[Keys.HOME_ROW_CARD_STYLE] = style.id }
    suspend fun setHomeShowContinueWatching(show: Boolean) = update { it[Keys.HOME_SHOW_CONTINUE] = show }
    suspend fun setHomeShowRecentlyAdded(show: Boolean) = update { it[Keys.HOME_SHOW_RECENT] = show }
    suspend fun setHomeShowPinnedPlaylists(show: Boolean) = update { it[Keys.HOME_SHOW_PINNED] = show }
    suspend fun setHomeShowHeroBadges(show: Boolean) = update { it[Keys.HOME_SHOW_HERO_BADGES] = show }
    suspend fun setShowNavMovies(show: Boolean) = update { it[Keys.SHOW_NAV_MOVIES] = show }
    suspend fun setShowNavTvShows(show: Boolean) = update { it[Keys.SHOW_NAV_TV_SHOWS] = show }
    suspend fun setShowNavPlaylists(show: Boolean) = update { it[Keys.SHOW_NAV_PLAYLISTS] = show }
    suspend fun setShowNavSources(show: Boolean) = update { it[Keys.SHOW_NAV_SOURCES] = show }
    suspend fun setDefaultAspectModeId(modeId: String) = update { it[Keys.DEFAULT_ASPECT_MODE] = modeId }

    suspend fun setSpotlightTransition(t: SpotlightTransition) = update { it[Keys.SPOTLIGHT_TRANSITION] = t.id }
    suspend fun setSpotlightSeconds(seconds: Int) = update { it[Keys.SPOTLIGHT_SECONDS] = seconds }
    suspend fun setSpotlightCount(count: Int) = update { it[Keys.SPOTLIGHT_COUNT] = count }
    suspend fun setSpotlightCycleWhileFocused(on: Boolean) = update { it[Keys.SPOTLIGHT_CYCLE_FOCUSED] = on }
    suspend fun setAmbientEffects(on: Boolean) = update { it[Keys.AMBIENT_EFFECTS] = on }
    suspend fun setScanOnLaunch(on: Boolean) = update { it[Keys.SCAN_ON_LAUNCH] = on }
    suspend fun setDlnaReceiverEnabled(on: Boolean) = update { it[Keys.DLNA_RECEIVER_ENABLED] = on }
    suspend fun setPreferHdr10(on: Boolean) = update { it[Keys.PREFER_HDR10] = on }
    suspend fun setSyncEnabled(on: Boolean) = update { it[Keys.SYNC_ENABLED] = on }
    suspend fun setSyncSettings(on: Boolean) = update { it[Keys.SYNC_SETTINGS] = on }
    suspend fun setSyncHistory(on: Boolean) = update { it[Keys.SYNC_HISTORY] = on }
    suspend fun setSyncPlaylists(on: Boolean) = update { it[Keys.SYNC_PLAYLISTS] = on }
    suspend fun setSyncFolders(on: Boolean) = update { it[Keys.SYNC_FOLDERS] = on }
    suspend fun setSyncTmdb(on: Boolean) = update { it[Keys.SYNC_TMDB] = on }

    private suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }
}
