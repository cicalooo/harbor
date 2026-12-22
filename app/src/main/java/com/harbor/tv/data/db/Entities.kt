package com.harbor.tv.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

object SourceType {
    const val UPNP = "UPNP"
    const val SMB = "SMB"
    const val USB = "USB"
}

object MediaKind {
    const val MOVIE = "MOVIE"
    const val EPISODE = "EPISODE"
    const val UNSCRAPED = "UNSCRAPED"
}

object LibraryContentType {
    const val MOVIES = "MOVIES"
    const val TV_SHOWS = "TV_SHOWS"
    const val AUTO = "AUTO"
}

@Entity(
    tableName = "library_folders",
    primaryKeys = ["sourceId", "folderId"],
    indices = [Index(value = ["contentType"])],
)
data class LibraryFolderEntity(
    val sourceId: String,
    val folderId: String,
    val sourceName: String = "",
    val folderPath: String = "",
    val contentType: String = LibraryContentType.AUTO,
    val lastScannedEpoch: Long = 0L,
)

enum class ViewMode(val id: String, val label: String) {
    POSTER_GRID("POSTER_GRID", "Poster Grid"),
    WIDE_GRID("WIDE_GRID", "Wide Grid"),
    DETAILED_LIST("DETAILED_LIST", "Detailed List"),
    COMPACT_WALL("COMPACT_WALL", "Compact Wall");

    companion object {
        fun fromId(id: String?): ViewMode = entries.firstOrNull { it.id == id } ?: POSTER_GRID
    }
}

enum class FileBrowserViewMode(val id: String, val label: String) {
    LIST("FILE_LIST", "List"),
    DETAILS("FILE_DETAILS", "Details"),
    TILES("FILE_TILES", "Tiles");

    companion object {
        fun fromId(id: String?): FileBrowserViewMode = when (id) {
            LIST.id, ViewMode.DETAILED_LIST.id, ViewMode.COMPACT_WALL.id -> LIST
            DETAILS.id -> DETAILS
            TILES.id, ViewMode.WIDE_GRID.id, ViewMode.POSTER_GRID.id -> TILES
            else -> LIST
        }
    }
}

enum class SortOrder(val id: String, val label: String) {
    TITLE_ASC("TITLE_ASC", "Title (A–Z)"),
    DATE_ADDED_DESC("DATE_ADDED_DESC", "Recently Added"),
    YEAR_DESC("YEAR_DESC", "Year (Newest)"),
    RATING_DESC("RATING_DESC", "Rating"),
    LENGTH_ASC("LENGTH_ASC", "Length (Shortest)"),
    LAST_WATCHED_DESC("LAST_WATCHED_DESC", "Last Watched");

    companion object {
        fun fromId(id: String?): SortOrder = entries.firstOrNull { it.id == id } ?: TITLE_ASC
    }
}

@Entity(tableName = "media_sources")
data class MediaSourceEntity(
    @PrimaryKey val id: String,
    val type: String,
    val name: String,
    val udn: String = "",
    val host: String = "",
    val port: Int = 0,
    val baseUrl: String = "",
    val controlUrl: String = "",
    val shareName: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val treeUri: String = "",
    val rootPath: String = "",
    val macAddress: String = "",
    val lastSeenEpoch: Long = 0L,
    val isDefault: Boolean = false,
)

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["sourceId", "parentId"]),
        Index(value = ["mediaType"]),
        Index(value = ["showKey", "seasonNumber", "episodeNumber"]),
        Index(value = ["dateAddedEpoch"]),
    ],
)
data class MediaItemEntity(
    @PrimaryKey val fingerprint: String,
    val sourceId: String,
    val objectId: String,
    val parentId: String,
    val uri: String,
    val title: String,
    val normalizedTitle: String,
    val mediaType: String = MediaKind.UNSCRAPED,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val resolution: String = "",
    val videoCodec: String = "",
    val audioCodec: String = "",
    val hdrFormat: String = "",
    val container: String = "",
    val showKey: String = "",
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val parsedTitle: String = "",
    val parsedYear: Int? = null,
    val thumbUrl: String = "",
    val sidecarSubtitlesJson: String = "[]",
    val dateAddedEpoch: Long = 0L,
    val relativePath: String = "",
    // Last time TMDB was asked about this file; lets "Scan all" skip files that never match.
    val scrapeAttemptEpoch: Long = 0L,
)

@Fts4(contentEntity = MediaItemEntity::class)
@Entity(tableName = "media_items_fts")
data class MediaItemFts(
    val title: String,
    val parsedTitle: String,
    val showKey: String,
    val hdrFormat: String,
    val videoCodec: String,
)

@Entity(tableName = "metadata")
data class MetadataEntity(
    @PrimaryKey val fingerprint: String,
    val tmdbId: Int = 0,
    val tmdbMediaType: String = "",
    val tmdbShowId: Int = 0,
    val title: String = "",
    val customTitle: String = "",
    val customEpisodeTitle: String = "",
    val isTitleLocked: Boolean = false,
    val overview: String = "",
    val releaseYear: Int? = null,
    val rating: Float = 0f,
    val userRating: Float? = null,
    val showRating: Float = 0f,
    val showUserRating: Float? = null,
    val castJson: String = "[]",
    val genresJson: String = "[]",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val episodeTitle: String = "",
    val stillUrl: String = "",
    val showPosterUrl: String = "",
    val showBackdropUrl: String = "",
    val scrapedAtEpoch: Long = 0L,
)

@Entity(
    tableName = "excluded_library_items",
    indices = [Index(value = ["sourceId", "relativePath"])],
)
data class ExcludedLibraryItemEntity(
    @PrimaryKey val fingerprint: String,
    val sourceId: String = "",
    val relativePath: String = "",
    val displayTitle: String = "",
    val mediaType: String = MediaKind.UNSCRAPED,
    val excludedAtEpoch: Long = 0L,
)

@Entity(
    tableName = "playback_state",
    indices = [Index(value = ["lastPlayedEpoch"])],
)
data class PlaybackStateEntity(
    @PrimaryKey val fingerprint: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watched: Boolean = false,
    val lastPlayedEpoch: Long = 0L,
    val selectedAudioTrackId: String? = null,
    val selectedSubtitleTrackId: String? = null,
    val subtitleOffsetMs: Long = 0L,
    val audioOffsetMs: Long = 0L,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val pinnedToHome: Boolean = false,
    val createdAtEpoch: Long = 0L,
)

@Entity(
    tableName = "playlist_entries",
    primaryKeys = ["playlistId", "fingerprint"],
    indices = [
        Index(value = ["playlistId", "sortOrder"]),
        Index(value = ["fingerprint"]),
    ],
)
data class PlaylistEntryEntity(
    val playlistId: String,
    val fingerprint: String,
    val sortOrder: Int,
)

@Entity(tableName = "view_preferences")
data class ViewPreferenceEntity(
    @PrimaryKey val screenKey: String,
    val viewMode: String = ViewMode.POSTER_GRID.id,
    val sortOrder: String = SortOrder.TITLE_ASC.id,
    val lastFocusedIndex: Int = 0,
    val lastFolderId: String = "",
    val lastFolderPath: String = "",
)

@Entity(tableName = "track_rule_overrides")
data class TrackRuleOverrideEntity(
    @PrimaryKey val scopeKey: String,
    val audioLanguage: String? = null,
    val subtitleLanguage: String? = null,
    val subtitlesDisabled: Boolean? = null,
    val subtitleOffsetMs: Long? = null,
    val audioOffsetMs: Long? = null,
    val updatedAtEpoch: Long = 0L,
)

/** The value of a shared record as Beacon last knew it. Anything that differs locally is a change to send. */
@Entity(tableName = "sync_base", primaryKeys = ["kind", "key"])
data class SyncBaseEntity(
    val kind: String,
    val key: String,
    val value: String,
)

data class MediaItemWithDetails(
    @Embedded val item: MediaItemEntity,
    @Relation(parentColumn = "fingerprint", entityColumn = "fingerprint")
    val metadata: MetadataEntity?,
    @Relation(parentColumn = "fingerprint", entityColumn = "fingerprint")
    val playbackState: PlaybackStateEntity?,
) {
    val displayTitle: String
        get() = when {
            item.mediaType == MediaKind.EPISODE && !metadata?.customEpisodeTitle.isNullOrBlank() ->
                metadata.customEpisodeTitle
            item.mediaType == MediaKind.EPISODE && !metadata?.episodeTitle.isNullOrBlank() ->
                metadata.episodeTitle
            !metadata?.customTitle.isNullOrBlank() -> metadata.customTitle
            !metadata?.title.isNullOrBlank() -> metadata.title
            item.parsedTitle.isNotBlank() -> item.parsedTitle
            else -> item.title
        }

    /** "1x03"-style tag for episodes with a known episode number, else null. */
    val episodeTag: String?
        get() {
            if (item.mediaType != MediaKind.EPISODE) return null
            val episode = item.episodeNumber ?: return null
            return "${item.seasonNumber ?: 1}x${episode.toString().padStart(2, '0')}"
        }

    val effectiveShowTitle: String
        get() = metadata?.customTitle?.ifBlank { null }
            ?: metadata?.title?.ifBlank { null }
            ?: item.parsedTitle.ifBlank { item.title }

    val tmdbRating: Float
        get() = metadata?.rating ?: 0f

    val myRating: Float?
        get() = metadata?.userRating

    val displayYear: Int?
        get() = metadata?.releaseYear ?: item.parsedYear

    val effectivePosterUrl: String
        get() = metadata?.posterUrl?.ifBlank { metadata.showPosterUrl }?.ifBlank { item.thumbUrl }
            ?: item.thumbUrl

    val effectiveBackdropUrl: String
        get() = metadata?.backdropUrl
            ?.ifBlank { metadata.stillUrl }
            ?.ifBlank { metadata.showBackdropUrl }
            ?.ifBlank { item.thumbUrl }
            ?: item.thumbUrl

    val effectiveDurationMs: Long
        get() = item.durationMs.takeIf { it > 0L } ?: playbackState?.durationMs ?: 0L

    val progressFraction: Float
        get() {
            val dur = effectiveDurationMs
            val pos = playbackState?.positionMs ?: 0L
            if (dur <= 0L || pos <= 0L) return 0f
            return (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }

    val isWatched: Boolean
        get() = playbackState?.watched == true

    val hasResume: Boolean
        get() = playbackState != null && !playbackState.watched && playbackState.positionMs >= 15_000L
}

data class ShowSummary(
    val showKey: String,
    val showTitle: String,
    val episodeCount: Int,
    val watchedCount: Int,
    val posterUrl: String,
    val backdropUrl: String,
    val releaseYear: Int?,
    val latestAddedEpoch: Long,
    val tmdbShowId: Int = 0,
    val rating: Float = 0f,
    val userRating: Float? = null,
    val isTitleLocked: Boolean = false,
    val genresJson: String = "[]",
)

data class PlaylistWithCount(
    @Embedded val playlist: PlaylistEntity,
    val itemCount: Int,
)

data class PlaylistEntryWithDetails(
    val playlistId: String,
    val sortOrder: Int,
    @Embedded val item: MediaItemEntity,
    @Relation(parentColumn = "fingerprint", entityColumn = "fingerprint")
    val metadata: MetadataEntity?,
    @Relation(parentColumn = "fingerprint", entityColumn = "fingerprint")
    val playbackState: PlaybackStateEntity?,
) {
    fun toMediaItemWithDetails(): MediaItemWithDetails =
        MediaItemWithDetails(item = item, metadata = metadata, playbackState = playbackState)
}
