package com.harbor.tv.metadata

import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MetadataDao
import com.harbor.tv.data.db.MetadataEntity
import com.harbor.tv.util.suspendRunCatching
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.delay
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
import okhttp3.OkHttpClient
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

class TmdbScraper(
    private val metadataDaoProvider: () -> MetadataDao,
    okHttpClient: OkHttpClient? = null,
) {
    constructor(metadataDao: MetadataDao) : this(metadataDaoProvider = { metadataDao })

    private val metadataDao: MetadataDao
        get() = metadataDaoProvider()
    companion object {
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

    private val client = HttpClient(OkHttp) {
        if (okHttpClient != null) {
            engine { preconfigured = okHttpClient }
        }
        install(ContentNegotiation) {
            json(json)
        }
    }

    private val showCache = ConcurrentHashMap<String, TmdbTvDetails>()

    private fun putShowCache(key: String, details: TmdbTvDetails) {
        if (showCache.size >= 256) {
            showCache.clear()
        }
        showCache[key] = details
    }

    private suspend inline fun <reified T> requestJsonOrNull(
        allow404AsNull: Boolean = false,
        crossinline request: suspend () -> HttpResponse,
    ): T? {
        var resp = request()
        if (resp.status == HttpStatusCode.TooManyRequests) {
            val retrySec = resp.headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.coerceIn(1L, 5L)
            delay((retrySec ?: 2L) * 1000L)
            resp = request()
        }
        if (allow404AsNull && resp.status == HttpStatusCode.NotFound) {
            return null
        }
        ensureSuccess(resp)
        return resp.body<T>()
    }

    suspend fun testApiKey(apiKeyOrToken: String): Result<String> = suspendRunCatching {
        val clean = apiKeyOrToken.trim()
        require(clean.isNotBlank()) { "API key is empty" }
        val resp = client.get("$BASE_URL/configuration") {
            applyAuth(clean)
        }
        if (resp.status != HttpStatusCode.OK) {
            error("TMDB returned HTTP ${resp.status.value}")
        }
        "Connected to TMDB"
    }

    suspend fun scrapeItem(item: MediaItemEntity, apiKeyOrToken: String): MetadataEntity? {
        val key = apiKeyOrToken.trim()
        if (key.isBlank()) return null

        val parsed = FilenameParser.parse(item.title)
        val queryTitle = item.parsedTitle.ifBlank { parsed.title }
        val queryYear = item.parsedYear ?: parsed.year

        return suspendRunCatching {
            if (item.mediaType == MediaKind.EPISODE || parsed.isEpisode) {
                scrapeEpisode(item, queryTitle, queryYear, key)
            } else {
                scrapeMovie(item, queryTitle, queryYear, key)
            }
        }.getOrNull()?.let { meta ->
            upsertPreservingCustomFields(meta)
        }
    }

    suspend fun scrapeUnmatched(
        items: List<MediaItemEntity>,
        apiKeyOrToken: String,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Int {
        if (apiKeyOrToken.isBlank()) return 0
        var count = 0
        items.forEachIndexed { index, item ->
            if (scrapeItem(item, apiKeyOrToken) != null) {
                count++
            }
            onProgress?.invoke(index + 1, items.size)
            delay(120) // gentle rate limit on TV
        }
        return count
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
        val parsed = requestJsonOrNull<TmdbSearchResponse> {
            client.get(endpoint) {
                applyAuth(key)
                parameter("query", cleanQuery)
            }
        } ?: TmdbSearchResponse()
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
        val details = requestJsonOrNull<TmdbMovieDetails> {
            client.get("$BASE_URL/movie/$tmdbId") {
                applyAuth(key)
                parameter("append_to_response", "credits")
            }
        } ?: error("TMDB movie not found")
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
        val show = requestJsonOrNull<TmdbTvDetails> {
            client.get("$BASE_URL/tv/$showTmdbId") {
                applyAuth(key)
                parameter("append_to_response", "credits")
            }
        } ?: error("TMDB show not found")
        var updated = 0
        episodes.forEachIndexed { idx, ep ->
            val season = ep.seasonNumber ?: 1
            val episode = ep.episodeNumber ?: 1
            val epDetails = suspendRunCatching {
                requestJsonOrNull<TmdbEpisodeDetails>(allow404AsNull = true) {
                    client.get("$BASE_URL/tv/${show.id}/season/$season/episode/$episode") {
                        applyAuth(key)
                    }
                }
            }.getOrNull()
            val fresh = show.toEpisodeMetadataEntity(
                item = ep,
                epDetails = epDetails,
                fallbackTitle = ep.parsedTitle.ifBlank { ep.title },
                fallbackYear = ep.parsedYear,
            )
            upsertPreservingCustomFields(fresh)
            updated++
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
            val searchWithYear = requestJsonOrNull<TmdbSearchResponse> {
                client.get("$BASE_URL/search/tv") {
                    applyAuth(key)
                    parameter("query", cleanTitle)
                    if (year != null) parameter("first_air_date_year", year)
                }
            }
            val hit = searchWithYear?.results?.firstOrNull()
                ?: if (year != null) {
                    requestJsonOrNull<TmdbSearchResponse> {
                        client.get("$BASE_URL/search/tv") {
                            applyAuth(key)
                            parameter("query", cleanTitle)
                        }
                    }?.results?.firstOrNull()
                } else {
                    null
                }
            hit?.id
        }.getOrNull()
    }

    suspend fun createAuthToken(apiKeyOrToken: String): Result<TmdbAuthToken> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        require(key.isNotBlank()) { "Set your TMDB API key in Settings first." }
        val resp = client.get("$BASE_URL/authentication/token/new") {
            applyAuth(key)
        }
        ensureSuccess(resp)
        val body = resp.body<TmdbTokenResponse>()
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
        val resp = client.post("$BASE_URL/authentication/session/new") {
            applyAuth(key)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("request_token", requestToken) })
        }
        ensureSuccess(resp)
        val sessionBody = resp.body<TmdbSessionResponse>()
        require(sessionBody.success && sessionBody.sessionId.isNotBlank()) {
            "Token not approved yet. Open the QR link and click Approve first."
        }
        val acctResp = client.get("$BASE_URL/account") {
            applyAuth(key)
            parameter("session_id", sessionBody.sessionId)
        }
        ensureSuccess(acctResp)
        val acct = acctResp.body<TmdbAccountDetails>()
        TmdbAccountSession(
            sessionId = sessionBody.sessionId,
            username = acct.username.ifBlank { acct.name }.ifBlank { "TMDB Account" },
        )
    }

    suspend fun deleteSession(sessionId: String, apiKeyOrToken: String): Result<Unit> = suspendRunCatching {
        val key = apiKeyOrToken.trim()
        if (key.isBlank() || sessionId.isBlank()) return@suspendRunCatching
        val resp = client.delete("$BASE_URL/authentication/session") {
            applyAuth(key)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("session_id", sessionId) })
        }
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
        val state = requestJsonOrNull<TmdbAccountStateResponse> {
            client.get(url) {
                applyAuth(key)
                parameter("session_id", sessionId)
            }
        } ?: TmdbAccountStateResponse()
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
        val resp = client.post(url) {
            applyAuth(key)
            parameter("session_id", sessionId)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("value", normalized) })
        }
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
        val resp = client.delete(url) {
            applyAuth(key)
            parameter("session_id", sessionId)
        }
        ensureSuccess(resp)
    }

    private suspend fun ensureSuccess(resp: HttpResponse) {
        if (resp.status.value in 200..299) return
        val raw = suspendRunCatching { resp.bodyAsText() }.getOrDefault("")
        val apiMsg = runCatching { json.decodeFromString<TmdbStatusResponse>(raw).statusMessage }.getOrNull()
        error(apiMsg?.ifBlank { null } ?: "TMDB returned HTTP ${resp.status.value}")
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
        val searchWithYear = requestJsonOrNull<TmdbSearchResponse> {
            client.get("$BASE_URL/search/movie") {
                applyAuth(key)
                parameter("query", title)
                if (year != null) parameter("year", year)
            }
        }

        val hit = searchWithYear?.results?.firstOrNull()
            ?: if (year != null) {
                requestJsonOrNull<TmdbSearchResponse> {
                    client.get("$BASE_URL/search/movie") {
                        applyAuth(key)
                        parameter("query", title)
                    }
                }?.results?.firstOrNull()
            } else {
                null
            }
            ?: return null
        val details = requestJsonOrNull<TmdbMovieDetails>(allow404AsNull = true) {
            client.get("$BASE_URL/movie/${hit.id}") {
                applyAuth(key)
                parameter("append_to_response", "credits")
            }
        } ?: return null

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
        val cacheKey = "${cleanShowTitle.lowercase()}_${year ?: 0}"
        val show = showCache[cacheKey] ?: run {
            val searchWithYear = requestJsonOrNull<TmdbSearchResponse> {
                client.get("$BASE_URL/search/tv") {
                    applyAuth(key)
                    parameter("query", cleanShowTitle)
                    if (year != null) parameter("first_air_date_year", year)
                }
            }

            val hit = searchWithYear?.results?.firstOrNull()
                ?: if (year != null) {
                    requestJsonOrNull<TmdbSearchResponse> {
                        client.get("$BASE_URL/search/tv") {
                            applyAuth(key)
                            parameter("query", cleanShowTitle)
                        }
                    }?.results?.firstOrNull()
                } else {
                    null
                }
                ?: return@run null

            requestJsonOrNull<TmdbTvDetails>(allow404AsNull = true) {
                client.get("$BASE_URL/tv/${hit.id}") {
                    applyAuth(key)
                    parameter("append_to_response", "credits")
                }
            }?.also { fetched ->
                putShowCache(cacheKey, fetched)
            }
        } ?: return null

        val season = item.seasonNumber ?: 1
        val episode = item.episodeNumber ?: 1
        val epDetails = suspendRunCatching {
            requestJsonOrNull<TmdbEpisodeDetails>(allow404AsNull = true) {
                client.get("$BASE_URL/tv/${show.id}/season/$season/episode/$episode") {
                    applyAuth(key)
                }
            }
        }.getOrNull()

        return show.toEpisodeMetadataEntity(
            item = item,
            epDetails = epDetails,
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

    private fun io.ktor.client.request.HttpRequestBuilder.applyAuth(keyOrToken: String) {
        if (keyOrToken.startsWith("eyJ") || keyOrToken.length > 48) {
            header("Authorization", "Bearer $keyOrToken")
        } else {
            parameter("api_key", keyOrToken)
        }
    }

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
