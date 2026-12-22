package com.harbor.tv.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Converts arbitrary user search text into a safe SQLite FTS4 MATCH expression.
 * Strips punctuation/operators and lowercases tokens so FTS4 uppercase keywords
 * (`AND`, `OR`, `NOT`, `NEAR`) are treated as literal prefix terms and never throw
 * `SQLiteException: malformed MATCH expression`.
 */
fun sanitizeFts4Query(raw: String): String {
    val tokens = Regex("[\\p{L}\\p{N}]+")
        .findAll(raw)
        .map { it.value.lowercase() }
        .filter { it.isNotBlank() }
        .toList()
    if (tokens.isEmpty()) return ""
    return tokens.joinToString(" ") { "${it}*" }
}

fun escapeSqlLikeQuery(raw: String): String =
    raw.trim()
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

@Dao
interface MediaSourceDao {
    @Query("SELECT * FROM media_sources ORDER BY lastSeenEpoch DESC, name ASC")
    fun observeAll(): Flow<List<MediaSourceEntity>>

    @Query("SELECT * FROM media_sources WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaSourceEntity?

    @Query("SELECT * FROM media_sources")
    suspend fun getAll(): List<MediaSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: MediaSourceEntity)

    @Query("DELETE FROM media_sources WHERE id = :id")
    suspend fun deleteById(id: String)
}

/**
 * Films in progress, plus one card per show: the episode in progress, or the next unwatched one after the last
 * episode finished. Specials (season 0) and numbered seasons don't lead into each other.
 */
internal const val CONTINUE_WATCHING_SQL = """
    WITH played AS (
        SELECT m.fingerprint, m.mediaType, m.showKey, p.watched, p.lastPlayedEpoch,
            COALESCE(m.seasonNumber, 0) * 100000000 + COALESCE(m.episodeNumber, 0) AS place
        FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        INNER JOIN playback_state p ON m.fingerprint = p.fingerprint
        WHERE p.lastPlayedEpoch > 0 AND (p.watched = 1 OR p.positionMs >= 15000)
    ),
    latest AS (
        SELECT fingerprint, showKey, watched, place, MAX(lastPlayedEpoch) AS lastPlayedEpoch
        FROM played WHERE mediaType = 'EPISODE' AND showKey <> '' GROUP BY showKey
    ),
    upcoming AS (
        SELECT m.fingerprint, l.lastPlayedEpoch,
            MIN(COALESCE(m.seasonNumber, 0) * 100000000 + COALESCE(m.episodeNumber, 0)) AS place
        FROM latest l
        INNER JOIN media_items m ON m.showKey = l.showKey AND m.mediaType = 'EPISODE'
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        LEFT JOIN playback_state p ON m.fingerprint = p.fingerprint
        WHERE l.watched = 1 AND COALESCE(p.watched, 0) = 0
            AND COALESCE(m.seasonNumber, 0) * 100000000 + COALESCE(m.episodeNumber, 0) > l.place
            AND (COALESCE(m.seasonNumber, 0) = 0) = (l.place < 100000000)
        GROUP BY l.showKey
    ),
    cards AS (
        SELECT fingerprint, lastPlayedEpoch FROM played WHERE watched = 0 AND (mediaType <> 'EPISODE' OR showKey = '')
        UNION ALL SELECT fingerprint, lastPlayedEpoch FROM latest WHERE watched = 0
        UNION ALL SELECT fingerprint, lastPlayedEpoch FROM upcoming
    )
    SELECT m.* FROM media_items m
    INNER JOIN cards c ON m.fingerprint = c.fingerprint
    ORDER BY c.lastPlayedEpoch DESC
    LIMIT :limit
"""

/**
 * Takes a film, or every episode of a show, out of Continue Watching by forgetting when it was last played. Playing it
 * again brings it back; watched marks and positions stay.
 */
internal const val REMOVE_FROM_CONTINUE_WATCHING_SQL = """
    UPDATE playback_state SET lastPlayedEpoch = 0
    WHERE fingerprint = :fingerprint
        OR (:showKey <> '' AND fingerprint IN (SELECT fingerprint FROM media_items WHERE mediaType = 'EPISODE' AND showKey = :showKey))
"""

/** What Search looks through: films by title, episodes by their own name. */
internal const val TITLE_NAMES_SQL = """
    SELECT m.fingerprint, m.mediaType,
        CASE WHEN m.mediaType = 'EPISODE' THEN COALESCE(NULLIF(md.customEpisodeTitle, ''), md.episodeTitle)
            ELSE COALESCE(NULLIF(md.customTitle, ''), NULLIF(md.title, ''), m.parsedTitle) END AS name
    FROM media_items m
    INNER JOIN metadata md ON m.fingerprint = md.fingerprint
    WHERE m.mediaType IN ('MOVIE', 'EPISODE')
"""

data class TitleName(val fingerprint: String, val mediaType: String, val name: String)

@Dao
interface MediaItemDao {
    @Query(TITLE_NAMES_SQL)
    fun observeTitleNames(): Flow<List<TitleName>>

    @Transaction
    @Query("SELECT * FROM media_items WHERE fingerprint IN (:fingerprints)")
    fun observeByFingerprints(fingerprints: List<String>): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query("SELECT m.* FROM media_items m INNER JOIN metadata md ON m.fingerprint = md.fingerprint WHERE md.tmdbId > 0")
    suspend fun getMatched(): List<MediaItemWithDetails>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        INNER JOIN playback_state p ON m.fingerprint = p.fingerprint
        WHERE p.watched = 0 AND p.positionMs >= 15000 AND p.lastPlayedEpoch > 0
        ORDER BY p.lastPlayedEpoch DESC
        LIMIT 1
        """
    )
    fun observeResumeLastWatched(): Flow<MediaItemWithDetails?>

    @Transaction
    @Query(CONTINUE_WATCHING_SQL)
    fun observeContinueWatching(limit: Int = 20): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType = 'MOVIE'
        ORDER BY m.dateAddedEpoch DESC
        LIMIT :limit
        """
    )
    fun observeRecentlyAddedMovies(limit: Int = 24): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType = 'MOVIE'
        ORDER BY COALESCE(NULLIF(md.customTitle, ''), NULLIF(md.title, ''), NULLIF(m.parsedTitle, ''), m.title) ASC
        """
    )
    fun observeMovies(): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType = 'MOVIE'
          AND (
              m.rowid IN (SELECT rowid FROM media_items_fts WHERE media_items_fts MATCH :ftsQuery)
              OR md.title LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR md.customTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
          )
        ORDER BY COALESCE(NULLIF(md.customTitle, ''), NULLIF(md.title, ''), NULLIF(m.parsedTitle, ''), m.title) ASC
        """
    )
    fun searchMoviesCombined(ftsQuery: String, likeQuery: String): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType = 'MOVIE'
          AND (
              md.title LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR md.customTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR m.parsedTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR m.title LIKE '%' || :likeQuery || '%' ESCAPE '\'
          )
        ORDER BY COALESCE(NULLIF(md.customTitle, ''), NULLIF(md.title, ''), NULLIF(m.parsedTitle, ''), m.title) ASC
        """
    )
    fun searchMoviesByLike(likeQuery: String): Flow<List<MediaItemWithDetails>>

    @Query(
        """
        SELECT
            m.showKey AS showKey,
            MAX(COALESCE(NULLIF(md.customTitle, ''), NULLIF(md.title, ''), NULLIF(m.parsedTitle, ''), m.showKey)) AS showTitle,
            COUNT(m.fingerprint) AS episodeCount,
            SUM(CASE WHEN COALESCE(p.watched, 0) = 1 THEN 1 ELSE 0 END) AS watchedCount,
            MAX(COALESCE(NULLIF(md.showPosterUrl, ''), NULLIF(md.posterUrl, ''), m.thumbUrl)) AS posterUrl,
            MAX(COALESCE(NULLIF(md.showBackdropUrl, ''), NULLIF(md.showPosterUrl, ''), m.thumbUrl)) AS backdropUrl,
            MAX(COALESCE(md.releaseYear, m.parsedYear)) AS releaseYear,
            MAX(m.dateAddedEpoch) AS latestAddedEpoch,
            COALESCE(MAX(md.tmdbShowId), 0) AS tmdbShowId,
            COALESCE(MAX(CASE WHEN md.showRating > 0 THEN md.showRating ELSE md.rating END), 0.0) AS rating,
            MAX(md.showUserRating) AS userRating,
            COALESCE(MAX(md.isTitleLocked), 0) AS isTitleLocked,
            COALESCE(MAX(NULLIF(md.genresJson, '[]')), '[]') AS genresJson
        FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        LEFT JOIN playback_state p ON m.fingerprint = p.fingerprint
        WHERE m.mediaType = 'EPISODE' AND m.showKey != ''
        GROUP BY m.showKey
        ORDER BY showTitle ASC
        """
    )
    fun observeShowSummaries(): Flow<List<ShowSummary>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType = 'EPISODE' AND m.showKey = :showKey
        ORDER BY COALESCE(m.seasonNumber, 0) ASC, COALESCE(m.episodeNumber, 0) ASC, m.title ASC
        """
    )
    fun observeEpisodesForShow(showKey: String): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType = 'EPISODE' AND m.showKey = :showKey
        ORDER BY COALESCE(m.seasonNumber, 0) ASC, COALESCE(m.episodeNumber, 0) ASC, m.title ASC
        """
    )
    suspend fun getEpisodesForShow(showKey: String): List<MediaItemWithDetails>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        INNER JOIN playback_state p ON m.fingerprint = p.fingerprint
        ORDER BY p.lastPlayedEpoch DESC
        LIMIT :limit
        """
    )
    fun observeRecentlyPlayed(limit: Int = 50): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        LEFT JOIN playback_state p ON m.fingerprint = p.fingerprint
        WHERE COALESCE(p.watched, 0) = 0
        ORDER BY m.dateAddedEpoch DESC
        LIMIT :limit
        """
    )
    fun observeUnwatched(limit: Int = 100): Flow<List<MediaItemWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.hdrFormat != '' OR m.resolution LIKE '%2160%' OR m.resolution LIKE '%4K%'
        ORDER BY m.dateAddedEpoch DESC
        LIMIT :limit
        """
    )
    fun observe4kHdrItems(limit: Int = 100): Flow<List<MediaItemWithDetails>>

    /** Films and episodes by film, show or episode name. */
    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE m.mediaType IN ('MOVIE', 'EPISODE')
          AND (
              md.title LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR md.customTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR md.episodeTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR md.customEpisodeTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
              OR m.parsedTitle LIKE '%' || :likeQuery || '%' ESCAPE '\'
          )
        ORDER BY COALESCE(NULLIF(md.customTitle, ''), NULLIF(md.title, ''), NULLIF(m.parsedTitle, ''), m.title),
            m.seasonNumber, m.episodeNumber
        LIMIT :limit
        """
    )
    suspend fun searchLibrary(likeQuery: String, limit: Int): List<MediaItemWithDetails>

    @Transaction
    @Query("SELECT * FROM media_items WHERE fingerprint = :fingerprint LIMIT 1")
    fun observeByFingerprint(fingerprint: String): Flow<MediaItemWithDetails?>

    @Transaction
    @Query("SELECT * FROM media_items WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getWithDetailsByFingerprint(fingerprint: String): MediaItemWithDetails?

    @Query("SELECT * FROM media_items WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE fingerprint IN (:fingerprints)")
    suspend fun getByFingerprints(fingerprints: List<String>): List<MediaItemEntity>

    @Query("SELECT fingerprint FROM media_items WHERE sourceId = :sourceId")
    suspend fun getFingerprintsBySource(sourceId: String): List<String>

    @Query("SELECT fingerprint FROM media_items WHERE sourceId = :sourceId AND parentId = :parentId")
    suspend fun getFingerprintsBySourceAndParent(sourceId: String, parentId: String): List<String>

    @Query("UPDATE media_items SET scrapeAttemptEpoch = :epoch WHERE fingerprint IN (:fingerprints)")
    suspend fun markScrapeAttempted(fingerprints: List<String>, epoch: Long)

    @Query(
        """
        SELECT * FROM media_items
        WHERE sourceId = :sourceId
          AND (relativePath = :path OR SUBSTR(relativePath, 1, LENGTH(:path) + 1) = :path || '/')
        """
    )
    suspend fun getBySourceAndPathPrefix(sourceId: String, path: String): List<MediaItemEntity>

    @Query("DELETE FROM media_items WHERE fingerprint = :fingerprint")
    suspend fun deleteByFingerprint(fingerprint: String)

    @Query("DELETE FROM media_items WHERE fingerprint IN (:fingerprints)")
    suspend fun deleteByFingerprints(fingerprints: List<String>)

    @Query(
        """
        SELECT m.* FROM media_items m
        LEFT JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE md.fingerprint IS NULL AND m.scrapeAttemptEpoch < :attemptedBefore
        ORDER BY m.dateAddedEpoch DESC
        LIMIT :limit
        """
    )
    suspend fun getAllWithoutMetadata(attemptedBefore: Long, limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT m.* FROM media_items m
        LEFT JOIN metadata md ON m.fingerprint = md.fingerprint
        WHERE md.fingerprint IS NULL AND m.mediaType = :mediaType AND m.scrapeAttemptEpoch < :attemptedBefore
        ORDER BY m.dateAddedEpoch DESC
        LIMIT :limit
        """
    )
    suspend fun getAllWithoutMetadataByType(mediaType: String, attemptedBefore: Long, limit: Int): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MediaItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MediaItemEntity>)

    @Query("DELETE FROM media_items WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: String)

    @Query(
        """
        DELETE FROM media_items
        WHERE fingerprint NOT IN (SELECT fingerprint FROM metadata)
          AND fingerprint NOT IN (SELECT fingerprint FROM playlist_entries)
        """
    )
    suspend fun deleteUnscrapedOrphans(): Int
}

@Dao
interface MetadataDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metadata: MetadataEntity)

    @Query("SELECT * FROM metadata WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): MetadataEntity?

    @Query("SELECT * FROM metadata WHERE fingerprint IN (:fingerprints)")
    suspend fun getByFingerprints(fingerprints: List<String>): List<MetadataEntity>

    @Query("DELETE FROM metadata WHERE fingerprint = :fingerprint")
    suspend fun deleteByFingerprint(fingerprint: String)

    @Query("DELETE FROM metadata WHERE fingerprint IN (:fingerprints)")
    suspend fun deleteByFingerprints(fingerprints: List<String>)

    @Query("UPDATE metadata SET customTitle = :customTitle, isTitleLocked = :locked WHERE fingerprint = :fingerprint")
    suspend fun updateCustomTitle(fingerprint: String, customTitle: String, locked: Boolean)

    @Query("UPDATE metadata SET customEpisodeTitle = :customEpisodeTitle, isTitleLocked = :locked WHERE fingerprint = :fingerprint")
    suspend fun updateCustomEpisodeTitle(fingerprint: String, customEpisodeTitle: String, locked: Boolean)

    @Query("UPDATE metadata SET customTitle = :customTitle, isTitleLocked = :locked WHERE fingerprint IN (:fingerprints)")
    suspend fun updateShowCustomTitle(fingerprints: List<String>, customTitle: String, locked: Boolean)

    @Query("UPDATE metadata SET userRating = :rating WHERE fingerprint = :fingerprint")
    suspend fun updateUserRating(fingerprint: String, rating: Float?)

    @Query("UPDATE metadata SET showUserRating = :rating WHERE fingerprint IN (:fingerprints)")
    suspend fun updateShowUserRating(fingerprints: List<String>, rating: Float?)

    @Query("UPDATE metadata SET tmdbShowId = :tmdbShowId WHERE fingerprint IN (:fingerprints)")
    suspend fun updateTmdbShowId(fingerprints: List<String>, tmdbShowId: Int)
}

@Dao
interface PlaybackStateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: PlaybackStateEntity)

    @Query("SELECT * FROM playback_state WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): PlaybackStateEntity?

    @Query("SELECT * FROM playback_state WHERE fingerprint IN (:fingerprints)")
    suspend fun getByFingerprints(fingerprints: List<String>): List<PlaybackStateEntity>

    @Query("SELECT * FROM playback_state WHERE fingerprint = :fingerprint LIMIT 1")
    fun observeByFingerprint(fingerprint: String): Flow<PlaybackStateEntity?>

    @Query("UPDATE playback_state SET watched = :watched, lastPlayedEpoch = :epoch WHERE fingerprint = :fingerprint")
    suspend fun updateWatched(fingerprint: String, watched: Boolean, epoch: Long)

    @Query(REMOVE_FROM_CONTINUE_WATCHING_SQL)
    suspend fun removeFromContinueWatching(fingerprint: String, showKey: String)

    @Query("SELECT * FROM playback_state")
    suspend fun getAll(): List<PlaybackStateEntity>

    @Query("DELETE FROM playback_state WHERE fingerprint = :fingerprint")
    suspend fun deleteByFingerprint(fingerprint: String)

    @Query("DELETE FROM playback_state WHERE fingerprint IN (:fingerprints)")
    suspend fun deleteByFingerprints(fingerprints: List<String>)
}

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.*, COUNT(m.fingerprint) AS itemCount
        FROM playlists p
        LEFT JOIN playlist_entries e ON p.id = e.playlistId
        LEFT JOIN media_items m ON e.fingerprint = m.fingerprint
        GROUP BY p.id
        ORDER BY p.pinnedToHome DESC, p.createdAtEpoch DESC
        """
    )
    fun observePlaylistsWithCount(): Flow<List<PlaylistWithCount>>

    @Query(
        """
        SELECT p.* FROM playlists p
        WHERE p.pinnedToHome = 1
          AND EXISTS (
              SELECT 1 FROM playlist_entries e
              INNER JOIN media_items m ON e.fingerprint = m.fingerprint
              WHERE e.playlistId = p.id
          )
        ORDER BY p.createdAtEpoch DESC
        """
    )
    fun observePinnedPlaylists(): Flow<List<PlaylistEntity>>

    @Transaction
    @Query(
        """
        SELECT e.playlistId, e.sortOrder, m.*
        FROM playlist_entries e
        INNER JOIN media_items m ON e.fingerprint = m.fingerprint
        WHERE e.playlistId = :playlistId
        ORDER BY e.sortOrder ASC
        """
    )
    fun observeEntries(playlistId: String): Flow<List<PlaylistEntryWithDetails>>

    @Query("SELECT * FROM playlists")
    suspend fun getAllPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_entries ORDER BY playlistId, sortOrder")
    suspend fun getAllEntries(): List<PlaylistEntryEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun nextSortOrder(playlistId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: String, name: String)

    @Query("UPDATE playlists SET pinnedToHome = :pinned WHERE id = :playlistId")
    suspend fun setPinned(playlistId: String, pinned: Boolean)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun clearEntries(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: PlaylistEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<PlaylistEntryEntity>)

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId AND fingerprint = :fingerprint")
    suspend fun removeEntry(playlistId: String, fingerprint: String)

    @Query("SELECT * FROM playlist_entries WHERE fingerprint = :fingerprint")
    suspend fun getEntriesByFingerprint(fingerprint: String): List<PlaylistEntryEntity>

    @Query("DELETE FROM playlist_entries WHERE fingerprint = :fingerprint")
    suspend fun removeEntriesByFingerprint(fingerprint: String)

    @Query("DELETE FROM playlist_entries WHERE fingerprint IN (:fingerprints)")
    suspend fun removeEntriesByFingerprints(fingerprints: List<String>)
}

@Dao
interface ViewPreferenceDao {
    @Query("SELECT * FROM view_preferences WHERE screenKey = :screenKey LIMIT 1")
    fun observe(screenKey: String): Flow<ViewPreferenceEntity?>

    @Query("SELECT * FROM view_preferences WHERE screenKey = :screenKey LIMIT 1")
    suspend fun get(screenKey: String): ViewPreferenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pref: ViewPreferenceEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(pref: ViewPreferenceEntity): Long

    @Query("UPDATE view_preferences SET viewMode = :viewMode WHERE screenKey = :screenKey")
    suspend fun updateViewMode(screenKey: String, viewMode: String)

    @Query("UPDATE view_preferences SET sortOrder = :sortOrder WHERE screenKey = :screenKey")
    suspend fun updateSortOrder(screenKey: String, sortOrder: String)

    @Query("UPDATE view_preferences SET lastFocusedIndex = :index WHERE screenKey = :screenKey")
    suspend fun updateFocusIndex(screenKey: String, index: Int)

    @Query("UPDATE view_preferences SET lastFolderId = :folderId, lastFolderPath = :folderPath WHERE screenKey = :screenKey")
    suspend fun updateLastFolder(screenKey: String, folderId: String, folderPath: String)

    @Query("UPDATE view_preferences SET viewMode = :viewMode WHERE screenKey LIKE :keyPattern")
    suspend fun updateViewModeByPattern(keyPattern: String, viewMode: String)
}

@Dao
interface LibraryFolderDao {
    @Query("SELECT * FROM library_folders ORDER BY sourceName ASC, folderPath ASC")
    fun observeAll(): Flow<List<LibraryFolderEntity>>

    @Query("SELECT * FROM library_folders ORDER BY sourceName ASC, folderPath ASC")
    suspend fun getAll(): List<LibraryFolderEntity>

    @Query("SELECT * FROM library_folders WHERE sourceId = :sourceId")
    suspend fun getBySource(sourceId: String): List<LibraryFolderEntity>

    @Query("SELECT * FROM library_folders WHERE sourceId = :sourceId AND folderId = :folderId LIMIT 1")
    suspend fun get(sourceId: String, folderId: String): LibraryFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: LibraryFolderEntity)

    @Query("UPDATE library_folders SET lastScannedEpoch = :epoch WHERE sourceId = :sourceId AND folderId = :folderId")
    suspend fun updateLastScanned(sourceId: String, folderId: String, epoch: Long)

    @Query("DELETE FROM library_folders WHERE sourceId = :sourceId AND folderId = :folderId")
    suspend fun delete(sourceId: String, folderId: String)

    @Query("DELETE FROM library_folders WHERE sourceId = :sourceId")
    suspend fun deleteBySource(sourceId: String)
}

@Dao
interface TrackRuleOverrideDao {
    @Query("SELECT * FROM track_rule_overrides WHERE scopeKey = :scopeKey LIMIT 1")
    suspend fun getByKey(scopeKey: String): TrackRuleOverrideEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: TrackRuleOverrideEntity)

    @Query("DELETE FROM track_rule_overrides WHERE scopeKey = :scopeKey")
    suspend fun deleteByKey(scopeKey: String)
}

@Dao
interface ExcludedLibraryItemDao {
    @Query("SELECT * FROM excluded_library_items ORDER BY excludedAtEpoch DESC")
    fun observeAll(): Flow<List<ExcludedLibraryItemEntity>>

    @Query("SELECT * FROM excluded_library_items ORDER BY excludedAtEpoch DESC")
    suspend fun getAll(): List<ExcludedLibraryItemEntity>

    @Query("SELECT * FROM excluded_library_items WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun getByFingerprint(fingerprint: String): ExcludedLibraryItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ExcludedLibraryItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<ExcludedLibraryItemEntity>)

    @Query("DELETE FROM excluded_library_items WHERE fingerprint = :fingerprint")
    suspend fun deleteByFingerprint(fingerprint: String)

    @Query("DELETE FROM excluded_library_items")
    suspend fun deleteAll()
}

@Dao
interface SyncBaseDao {
    @Query("SELECT * FROM sync_base")
    suspend fun getAll(): List<SyncBaseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<SyncBaseEntity>)

    @Query("DELETE FROM sync_base WHERE kind = :kind AND `key` = :key")
    suspend fun delete(kind: String, key: String)

    @Query("DELETE FROM sync_base")
    suspend fun clear()
}
