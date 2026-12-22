package com.harbor.tv.metadata

import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MetadataDao
import com.harbor.tv.data.db.MetadataEntity
import com.harbor.tv.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class TmdbSearchCandidate(
    val id: Int,
    val mediaType: String, // "movie" or "tv"
    val title: String,
    val year: Int?,
    val rating: Float,
    val posterUrl: String,
    val overview: String,
)

data class TmdbAuthToken(
    val requestToken: String,
    val approvalUrl: String,
)

data class TmdbAccountSession(
    val sessionId: String,
    val username: String,
)

/** [unmatchedFingerprints]: files TMDB answered for with no match (network errors are not included). */
data class ScrapeOutcome(val matched: Int, val unmatchedFingerprints: List<String>)

class TmdbScraper(
    private val metadataDaoProvider: () -> MetadataDao,
    private val http: OkHttpClient,
    private val language: suspend () -> String = { ENGLISH },
) {
    private val metadataDao: MetadataDao
        get() = metadataDaoProvider()
    companion object {
        /** TMDB's own default, so it's the one language never asked for. */
        const val ENGLISH = "en"
        private const val GIVE_UP_AFTER = 5
        private const val BASE_URL = "https://api.themoviedb.org/3"
        private const val IMG_POSTER_THUMB = "https://image.tmdb.org/t/p/w185"
        private const val IMG_POSTER = "https://image.tmdb.org/t/p/w500"
        private const val IMG_BACKDROP = "https://image.tmdb.org/t/p/w1280"

        fun mergePreservedFields(fresh: MetadataEntity, existing: MetadataEntity?): MetadataEntity {
            if (existing == null) return fresh
            val hasCustomTitle = existing.isTitleLocked ||
                existing.customTitle.isNotBlank() ||
                existing.customEpisodeTitle.isNotBlank()
            val sameItemId = existing.tmdbId > 0 &&
                existing.tmdbId == fresh.tmdbId &&
                existing.tmdbMediaType == fresh.tmdbMediaType
            val sameShowId = fresh.tmdbShowId > 0 && existing.tmdbShowId == fresh.tmdbShowId
            return fresh.copy(
                customTitle = if (hasCustomTitle) existing.customTitle else "",
                customEpisodeTitle = if (hasCustomTitle) existing.customEpisodeTitle else "",
                isTitleLocked = hasCustomTitle,
                userRating = if (sameItemId) existing.userRating else null,
                showUserRating = if (sameShowId) existing.showUserRating else null,
            )
        }

        fun parseAccountStateRating(ratedElement: JsonElement?): Float? {
            if (ratedElement !is JsonObject) return null
            return ratedElement["value"]?.jsonPrimitive?.floatOrNull
        }

        fun normalizeTmdbRating(value: Float): Float {
            return ((value * 2f).roundToInt() / 2f).coerceIn(0.5f, 10.0f)
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private class TmdbResponse(val code: Int, val body: String, val retryAfterSec: Long?)

    private suspend fun send(
        method: String,
        url: String,
        key: String,
        params: List<Pair<String, Any?>> = emptyList(),
        jsonBody: JsonObject? = null,
    ): TmdbResponse = withContext(Dispatchers.IO) {
        val bearer = key.startsWith("eyJ") || key.length > 48
        val httpUrl = url.toHttpUrl().newBuilder().apply {
            if (!bearer) addQueryParameter("api_key", key)
            for ((name, value) in params) if (value != null) addQueryParameter(name, value.toString())
        }.build()
        val request = Request.Builder()
            .url(httpUrl)
            .apply { if (bearer) header("Authorization", "Bearer $key") }
            .method(method, jsonBody?.toString()?.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { resp ->
            TmdbResponse(resp.code, resp.body.string(), resp.header("Retry-After")?.toLongOrNull())
        }
    }

    private val showCache = ConcurrentHashMap<String, TmdbTvDetails>()

    private fun putShowCache(key: String, details: TmdbTvDetails) {
        if (showCache.size >= 256) {
            showCache.clear()
        }
        showCache[key] = details
    }

    private suspend inline fun <reified T> getJsonOrNull(
        url: String,
        key: String,
        vararg params: Pair<String, Any?>,
        allow404AsNull: Boolean = false,
        lang: String? = null,
    ): T? {
        val query = params.toList() + ("language" to (lang ?: language()).takeIf { it != ENGLISH })
        var resp = send("GET", url, key, query)
        if (resp.code == 429) {
            delay((resp.retryAfterSec?.coerceIn(1L, 5L) ?: 2L) * 1000L)
            resp = send("GET", url, key, query)
        }
        if (allow404AsNull && resp.code == 404) return null
        ensureSuccess(resp)
        return json.decodeFromString<T>(resp.body)
    }

    /** TMDB leaves the description empty when nobody has translated it. */
    private suspend fun overviewOrEnglish(url: String, key: String, overview: String?): String = overview.orEmpty().ifBlank {
        if (language() == ENGLISH) return@ifBlank ""
        suspendRunCatching { getJsonOrNull<TmdbOverview>(url, key, lang = ENGLISH) }.getOrNull()?.overview.orEmpty()
    }

    private suspend fun fetchMovie(id: Int, key: String): TmdbMovieDetails? {
        val url = "$BASE_URL/movie/$id"
        return getJsonOrNull<TmdbMovieDetails>(url, key, "append_to_response" to "credits", allow404AsNull = true)
            ?.let { it.copy(overview = overviewOrEnglish(url, key, it.overview)) }
    }

    private suspend fun fetchShow(id: Int, key: String): TmdbTvDetails? {
        val url = "$BASE_URL/tv/$id"
        return getJsonOrNull<TmdbTvDetails>(url, key, "append_to_response" to "credits", allow404AsNull = true)
            ?.let { it.copy(overview = overviewOrEnglish(url, key, it.overview)) }
    }

    /** Success(null) means TMDB doesn't have the episode; failure means the lookup itself failed. */
    private suspend fun fetchEpisode(showId: Int, item: MediaItemEntity, key: String): Result<TmdbEpisodeDetails?> = suspendRunCatching {
        val url = "$BASE_URL/tv/$showId/season/${item.seasonNumber ?: 1}/episode/${item.episodeNumber ?: 1}"
        getJsonOrNull<TmdbEpisodeDetails>(url, key, allow404AsNull = true)
            ?.let { it.copy(overview = overviewOrEnglish(url, key, it.overview)) }
    }

    /**
     * Fetches titles that already have a match again, for example in another language. The match, your own names and
     * your ratings stay, and a title that can't be fetched keeps what it had. Returns how many were updated.
     */
    suspend fun refreshMatched(
        items: List<MediaItemWithDetails>,
        apiKeyOrToken: String,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Int {
        val (episodes, films) = items.partition { it.metadata?.tmdbMediaType == "tv" }
        var updated = 0
        var done = 0
        var failuresInARow = 0
        fun record(result: Result<Int>, size: Int) {
            updated += result.getOrDefault(0)
            failuresInARow = if (result.getOrDefault(0) > 0) 0 else failuresInARow + 1
            done += size
            onProgress?.invoke(done, items.size)
        }
        for (film in films) {
            val id = film.metadata?.tmdbId?.takeIf { it > 0 } ?: continue
            record(scrapeMovieByTmdbId(film.item, id, apiKeyOrToken).map { 1 }, 1)
            if (failuresInARow >= GIVE_UP_AFTER) return updated // Offline, most likely
            delay(80)
        }
        for ((showId, ofShow) in episodes.groupBy { it.metadata?.tmdbShowId ?: 0 }) {
            if (showId <= 0) continue
            val before = done
            val result = scrapeEpisodesByShowTmdbId(ofShow.map { it.item }, showId, apiKeyOrToken) { n, _ ->
                onProgress?.invoke(before + n, items.size)
            }
            record(result, ofShow.size)
            if (failuresInARow >= GIVE_UP_AFTER) return updated
        }
        return updated
    }

    suspend fun testApiKey(apiKeyOrToken: String): Result<String> = suspendRunCatching {
        val clean = apiKeyOrToken.trim()
        require(clean.isNotBlank()) { "API key is empty" }
        val resp = send("GET", "$BASE_URL/configuration", clean)
        if (resp.code != 200) {
            error("TMDB returned HTTP ${resp.code}")
        }
        "Connected to TMDB"
    }

    /** Success(null) means TMDB answered with no match; failure means the lookup itself failed. */
    private suspend fun lookup(item: MediaItemEntity, key: String): Result<MetadataEntity?> {
        val parsed = FilenameParser.parse(item.title)
        val queryTitle = item.parsedTitle.ifBlank { parsed.title }
        val queryYear = item.parsedYear ?: parsed.year
        return suspendRunCatching {
            val meta = if (item.mediaType == MediaKind.EPISODE || parsed.isEpisode) {
                scrapeEpisode(item, queryTitle, queryYear, key)
            } else {
                scrapeMovie(item, queryTitle, queryYear, key)
            }
            meta?.let { upsertPreservingCustomFields(it) }
        }
    }

    suspend fun scrapeItem(item: MediaItemEntity, apiKeyOrToken: String): MetadataEntity? {
        val key = apiKeyOrToken.trim()
        if (key.isBlank()) return null
        return lookup(item, key).getOrNull()
    }

    suspend fun scrapeUnmatched(
        items: List<MediaItemEntity>,
        apiKeyOrToken: String,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): ScrapeOutcome {
        val key = apiKeyOrToken.trim()
        if (key.isBlank()) return ScrapeOutcome(0, emptyList())
        var matched = 0
        val unmatched = mutableListOf<String>()
        items.forEachIndexed { index, item ->
            lookup(item, key).onSuccess { meta ->
                if (meta != null) matched++ else unmatched += item.fingerprint
            }
            onProgress?.invoke(index + 1, items.size)
            delay(120) // gentle rate limit on TV
        }
        return ScrapeOutcome(matched, unmatched)
    }

    suspend fun searchCandidates(
        query: String,
        mediaType: String,
        apiKeyOrToken: String,
    ): Result<List<TmdbSearchCandidate>> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        val cleanQuery = query.trim()
        require(cleanQuery.isNotBlank()) { "Enter a search title" }
        val isTv = mediaType.equals("tv", ignoreCase = true)
        val endpoint = if (isTv) "$BASE_URL/search/tv" else "$BASE_URL/search/movie"
        val parsed = getJsonOrNull<TmdbSearchResponse>(endpoint, key, "query" to cleanQuery) ?: TmdbSearchResponse()
        parsed.results.take(15).map { hit ->
            val rawTitle = if (isTv) hit.name else hit.title
            val rawDate = if (isTv) hit.firstAirDate else hit.releaseDate
            TmdbSearchCandidate(
                id = hit.id,
                mediaType = if (isTv) "tv" else "movie",
                title = rawTitle.ifBlank { hit.originalTitle.ifBlank { hit.originalName } },
                year = rawDate?.take(4)?.toIntOrNull(),
                rating = hit.voteAverage,
                posterUrl = hit.posterPath?.let { "$IMG_POSTER_THUMB$it" }.orEmpty(),
                overview = hit.overview.orEmpty(),
            )
        }
    }

    suspend fun scrapeMovieByTmdbId(
        item: MediaItemEntity,
        tmdbId: Int,
        apiKeyOrToken: String,
    ): Result<MetadataEntity> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        val details = fetchMovie(tmdbId, key) ?: error("TMDB movie not found")
        val fresh = details.toMetadataEntity(
            fingerprint = item.fingerprint,
            fallbackTitle = item.parsedTitle.ifBlank { item.title },
            fallbackYear = item.parsedYear,
        )
        upsertPreservingCustomFields(fresh)
    }

    suspend fun scrapeEpisodesByShowTmdbId(
        episodes: List<MediaItemEntity>,
        showTmdbId: Int,
        apiKeyOrToken: String,
        onProgress: ((Int, Int) -> Unit)? = null,
    ): Result<Int> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        val show = fetchShow(showTmdbId, key) ?: error("TMDB show not found")
        var updated = 0
        episodes.forEachIndexed { idx, ep ->
            val epDetails = fetchEpisode(show.id, ep, key)
            // A dropped connection must not blank the name and picture this episode already has
            if (epDetails.isSuccess || metadataDao.getByFingerprint(ep.fingerprint)?.tmdbShowId != show.id) {
                val fresh = show.toEpisodeMetadataEntity(
                    item = ep,
                    epDetails = epDetails.getOrNull(),
                    fallbackTitle = ep.parsedTitle.ifBlank { ep.title },
                    fallbackYear = ep.parsedYear,
                )
                upsertPreservingCustomFields(fresh)
                updated++
            }
            onProgress?.invoke(idx + 1, episodes.size)
            if (idx < episodes.lastIndex) delay(80)
        }
        updated
    }

    suspend fun resolveShowTmdbId(
        showTitle: String,
        year: Int?,
        apiKeyOrToken: String,
    ): Int? {
        val key = apiKeyOrToken.trim()
        val cleanTitle = showTitle.trim()
        if (key.isBlank() || cleanTitle.isBlank()) return null
        return suspendRunCatching {
            val searchWithYear = getJsonOrNull<TmdbSearchResponse>("$BASE_URL/search/tv", key, "query" to cleanTitle, "first_air_date_year" to year)
            val hit = searchWithYear?.results?.firstOrNull()
                ?: if (year != null) {
                    getJsonOrNull<TmdbSearchResponse>("$BASE_URL/search/tv", key, "query" to cleanTitle)?.results?.firstOrNull()
                } else {
                    null
                }
            hit?.id
        }.getOrNull()
    }

    suspend fun createAuthToken(apiKeyOrToken: String): Result<TmdbAuthToken> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        val resp = send("GET", "$BASE_URL/authentication/token/new", key)
        ensureSuccess(resp)
        val body = json.decodeFromString<TmdbTokenResponse>(resp.body)
        require(body.success && body.requestToken.isNotBlank()) {
            "TMDB did not return a request token"
        }
        TmdbAuthToken(
            requestToken = body.requestToken,
            approvalUrl = "https://www.themoviedb.org/authenticate/${body.requestToken}",
        )
    }

    suspend fun completeAuthSession(requestToken: String, apiKeyOrToken: String): Result<TmdbAccountSession> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        val resp = send(
            "POST",
            "$BASE_URL/authentication/session/new",
            key,
            jsonBody = buildJsonObject { put("request_token", requestToken) },
        )
        ensureSuccess(resp)
        val sessionBody = json.decodeFromString<TmdbSessionResponse>(resp.body)
        require(sessionBody.success && sessionBody.sessionId.isNotBlank()) {
            "Token not approved yet. Open the QR link and click Approve first."
        }
        val acctResp = send("GET", "$BASE_URL/account", key, listOf("session_id" to sessionBody.sessionId))
        ensureSuccess(acctResp)
        val acct = json.decodeFromString<TmdbAccountDetails>(acctResp.body)
        TmdbAccountSession(
            sessionId = sessionBody.sessionId,
            username = acct.username.ifBlank { acct.name }.ifBlank { "TMDB Account" },
        )
    }

    suspend fun deleteSession(sessionId: String, apiKeyOrToken: String): Result<Unit> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        if (key.isBlank() || sessionId.isBlank()) return@suspendRunCatching
        val resp = send(
            "DELETE",
            "$BASE_URL/authentication/session",
            key,
            jsonBody = buildJsonObject { put("session_id", sessionId) },
        )
        ensureSuccess(resp)
    }

    suspend fun fetchMovieRating(tmdbId: Int, sessionId: String, apiKeyOrToken: String): Result<Float?> =
        fetchAccountState("$BASE_URL/movie/$tmdbId/account_states", sessionId, apiKeyOrToken)

    suspend fun fetchTvShowRating(tmdbShowId: Int, sessionId: String, apiKeyOrToken: String): Result<Float?> =
        fetchAccountState("$BASE_URL/tv/$tmdbShowId/account_states", sessionId, apiKeyOrToken)

    suspend fun fetchEpisodeRating(
        tmdbShowId: Int,
        season: Int,
        episode: Int,
        sessionId: String,
        apiKeyOrToken: String,
    ): Result<Float?> =
        fetchAccountState(
            "$BASE_URL/tv/$tmdbShowId/season/$season/episode/$episode/account_states",
            sessionId,
            apiKeyOrToken,
        )

    suspend fun submitMovieRating(tmdbId: Int, value: Float, sessionId: String, apiKeyOrToken: String): Result<Unit> =
        postRating("$BASE_URL/movie/$tmdbId/rating", value, sessionId, apiKeyOrToken)

    suspend fun deleteMovieRating(tmdbId: Int, sessionId: String, apiKeyOrToken: String): Result<Unit> =
        deleteRating("$BASE_URL/movie/$tmdbId/rating", sessionId, apiKeyOrToken)

    suspend fun submitTvShowRating(tmdbShowId: Int, value: Float, sessionId: String, apiKeyOrToken: String): Result<Unit> =
        postRating("$BASE_URL/tv/$tmdbShowId/rating", value, sessionId, apiKeyOrToken)

    suspend fun deleteTvShowRating(tmdbShowId: Int, sessionId: String, apiKeyOrToken: String): Result<Unit> =
        deleteRating("$BASE_URL/tv/$tmdbShowId/rating", sessionId, apiKeyOrToken)

    suspend fun submitEpisodeRating(
        tmdbShowId: Int,
        season: Int,
        episode: Int,
        value: Float,
        sessionId: String,
        apiKeyOrToken: String,
    ): Result<Unit> =
        postRating("$BASE_URL/tv/$tmdbShowId/season/$season/episode/$episode/rating", value, sessionId, apiKeyOrToken)

    suspend fun deleteEpisodeRating(
        tmdbShowId: Int,
        season: Int,
        episode: Int,
        sessionId: String,
        apiKeyOrToken: String,
    ): Result<Unit> =
        deleteRating("$BASE_URL/tv/$tmdbShowId/season/$season/episode/$episode/rating", sessionId, apiKeyOrToken)

    private suspend fun fetchAccountState(
        url: String,
        sessionId: String,
        apiKeyOrToken: String,
    ): Result<Float?> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank() && sessionId.isNotBlank()) { "Not signed into TMDB account" }
        val state = getJsonOrNull<TmdbAccountStateResponse>(url, key, "session_id" to sessionId) ?: TmdbAccountStateResponse()
        parseAccountStateRating(state.rated)
    }

    private suspend fun postRating(
        url: String,
        value: Float,
        sessionId: String,
        apiKeyOrToken: String,
    ): Result<Unit> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        require(sessionId.isNotBlank()) { "Sign in to TMDB first." }
        val normalized = normalizeTmdbRating(value)
        val resp = send("POST", url, key, listOf("session_id" to sessionId), buildJsonObject { put("value", normalized) })
        ensureSuccess(resp)
    }

    private suspend fun deleteRating(
        url: String,
        sessionId: String,
        apiKeyOrToken: String,
    ): Result<Unit> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        require(sessionId.isNotBlank()) { "Sign in to TMDB first." }
        val resp = send("DELETE", url, key, listOf("session_id" to sessionId))
        ensureSuccess(resp)
    }

    private fun ensureSuccess(resp: TmdbResponse) {
        if (resp.code in 200..299) return
        val apiMsg = runCatching { json.decodeFromString<TmdbStatusResponse>(resp.body).statusMessage }.getOrNull()
        error(apiMsg?.ifBlank { null } ?: "TMDB returned HTTP ${resp.code}")
    }

    private suspend fun upsertPreservingCustomFields(meta: MetadataEntity): MetadataEntity {
        val existing = metadataDao.getByFingerprint(meta.fingerprint)
        val merged = mergePreservedFields(meta, existing)
        metadataDao.upsert(merged)
        return merged
    }

    private suspend fun scrapeMovie(
        item: MediaItemEntity,
        title: String,
        year: Int?,
        key: String,
    ): MetadataEntity? {
        val searchWithYear = getJsonOrNull<TmdbSearchResponse>("$BASE_URL/search/movie", key, "query" to title, "year" to year)

        val hit = searchWithYear?.results?.firstOrNull()
            ?: if (year != null) {
                getJsonOrNull<TmdbSearchResponse>("$BASE_URL/search/movie", key, "query" to title)?.results?.firstOrNull()
            } else {
                null
            }
            ?: return null
        val details = fetchMovie(hit.id, key) ?: return null

        return details.toMetadataEntity(
            fingerprint = item.fingerprint,
            fallbackTitle = title,
            fallbackYear = year,
        )
    }

    private suspend fun scrapeEpisode(
        item: MediaItemEntity,
        showTitle: String,
        year: Int?,
        key: String,
    ): MetadataEntity? {
        val cleanShowTitle = showTitle.trim()
        if (cleanShowTitle.isBlank()) return null
        val cacheKey = "${language()}_${cleanShowTitle.lowercase()}_${year ?: 0}"
        val show = showCache[cacheKey] ?: run {
            val searchWithYear = getJsonOrNull<TmdbSearchResponse>("$BASE_URL/search/tv", key, "query" to cleanShowTitle, "first_air_date_year" to year)

            val hit = searchWithYear?.results?.firstOrNull()
                ?: if (year != null) {
                    getJsonOrNull<TmdbSearchResponse>("$BASE_URL/search/tv", key, "query" to cleanShowTitle)?.results?.firstOrNull()
                } else {
                    null
                }
                ?: return@run null

            fetchShow(hit.id, key)?.also { fetched ->
                putShowCache(cacheKey, fetched)
            }
        } ?: return null

        return show.toEpisodeMetadataEntity(
            item = item,
            epDetails = fetchEpisode(show.id, item, key).getOrNull(),
            fallbackTitle = showTitle,
            fallbackYear = year,
        )
    }

    private fun TmdbMovieDetails.toMetadataEntity(
        fingerprint: String,
        fallbackTitle: String,
        fallbackYear: Int?,
    ): MetadataEntity = MetadataEntity(
        fingerprint = fingerprint,
        tmdbId = id,
        tmdbMediaType = "movie",
        title = title.ifBlank { fallbackTitle },
        overview = overview.orEmpty(),
        releaseYear = releaseDate?.take(4)?.toIntOrNull() ?: fallbackYear,
        rating = voteAverage,
        castJson = json.encodeToString(credits?.cast?.take(8)?.map { it.name }.orEmpty()),
        genresJson = json.encodeToString(genres.map { it.name }),
        posterUrl = posterPath?.let { "$IMG_POSTER$it" }.orEmpty(),
        backdropUrl = backdropPath?.let { "$IMG_BACKDROP$it" }.orEmpty(),
        scrapedAtEpoch = System.currentTimeMillis(),
    )

    private fun TmdbTvDetails.toEpisodeMetadataEntity(
        item: MediaItemEntity,
        epDetails: TmdbEpisodeDetails?,
        fallbackTitle: String,
        fallbackYear: Int?,
    ): MetadataEntity = MetadataEntity(
        fingerprint = item.fingerprint,
        tmdbId = epDetails?.id?.takeIf { it > 0 } ?: id,
        tmdbMediaType = "tv",
        tmdbShowId = id,
        title = name.ifBlank { fallbackTitle },
        overview = epDetails?.overview?.ifBlank { overview.orEmpty() } ?: overview.orEmpty(),
        releaseYear = firstAirDate?.take(4)?.toIntOrNull() ?: fallbackYear,
        rating = epDetails?.voteAverage?.takeIf { it > 0f } ?: voteAverage,
        showRating = voteAverage,
        castJson = json.encodeToString(credits?.cast?.take(8)?.map { it.name }.orEmpty()),
        genresJson = json.encodeToString(genres.map { it.name }),
        posterUrl = posterPath?.let { "$IMG_POSTER$it" }.orEmpty(),
        backdropUrl = epDetails?.stillPath?.let { "$IMG_BACKDROP$it" }
            ?: backdropPath?.let { "$IMG_BACKDROP$it" }.orEmpty(),
        episodeTitle = epDetails?.name.orEmpty(),
        stillUrl = epDetails?.stillPath?.let { "$IMG_BACKDROP$it" }.orEmpty(),
        showPosterUrl = posterPath?.let { "$IMG_POSTER$it" }.orEmpty(),
        showBackdropUrl = backdropPath?.let { "$IMG_BACKDROP$it" }.orEmpty(),
        scrapedAtEpoch = System.currentTimeMillis(),
    )

    @Serializable
    private data class TmdbSearchResponse(
        val results: List<TmdbSearchHit> = emptyList(),
    )

    @Serializable
    private data class TmdbSearchHit(
        val id: Int,
        val title: String = "",
        val name: String = "",
        @SerialName("original_title") val originalTitle: String = "",
        @SerialName("original_name") val originalName: String = "",
        @SerialName("release_date") val releaseDate: String? = null,
        @SerialName("first_air_date") val firstAirDate: String? = null,
        @SerialName("vote_average") val voteAverage: Float = 0f,
        @SerialName("poster_path") val posterPath: String? = null,
        val overview: String? = null,
    )

    @Serializable
    private data class TmdbGenre(
        val name: String,
    )

    @Serializable
    private data class TmdbCastMember(
        val name: String,
    )

    @Serializable
    private data class TmdbCredits(
        val cast: List<TmdbCastMember> = emptyList(),
    )

    @Serializable
    private data class TmdbOverview(val overview: String? = null)

    @Serializable
    private data class TmdbMovieDetails(
        val id: Int,
        val title: String = "",
        val overview: String? = null,
        @SerialName("release_date") val releaseDate: String? = null,
        @SerialName("vote_average") val voteAverage: Float = 0f,
        @SerialName("poster_path") val posterPath: String? = null,
        @SerialName("backdrop_path") val backdropPath: String? = null,
        val genres: List<TmdbGenre> = emptyList(),
        val credits: TmdbCredits? = null,
    )

    @Serializable
    private data class TmdbTvDetails(
        val id: Int,
        val name: String = "",
        val overview: String? = null,
        @SerialName("first_air_date") val firstAirDate: String? = null,
        @SerialName("vote_average") val voteAverage: Float = 0f,
        @SerialName("poster_path") val posterPath: String? = null,
        @SerialName("backdrop_path") val backdropPath: String? = null,
        val genres: List<TmdbGenre> = emptyList(),
        val credits: TmdbCredits? = null,
    )

    @Serializable
    private data class TmdbEpisodeDetails(
        val id: Int = 0,
        val name: String = "",
        val overview: String? = null,
        @SerialName("still_path") val stillPath: String? = null,
        @SerialName("vote_average") val voteAverage: Float = 0f,
    )

    @Serializable
    private data class TmdbTokenResponse(
        val success: Boolean = false,
        @SerialName("request_token") val requestToken: String = "",
    )

    @Serializable
    private data class TmdbSessionResponse(
        val success: Boolean = false,
        @SerialName("session_id") val sessionId: String = "",
    )

    @Serializable
    private data class TmdbAccountDetails(
        val id: Int = 0,
        val username: String = "",
        val name: String = "",
    )

    @Serializable
    private data class TmdbAccountStateResponse(
        val rated: JsonElement? = null,
    )

    @Serializable
    private data class TmdbStatusResponse(
        @SerialName("status_message") val statusMessage: String = "",
    )
}
