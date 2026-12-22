package com.harbor.tv.metadata

import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MetadataDao
import com.harbor.tv.data.db.MetadataEntity
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy

class TmdbLanguageTest {
    private val saved = mutableMapOf<String, MetadataEntity>()
    private val asked = mutableListOf<HttpUrl>()

    private val dao = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MetadataDao::class.java)) { _, method, args ->
        when (method.name) {
            "getByFingerprint" -> saved[args[0]]
            "upsert" -> (args[0] as MetadataEntity).let { saved[it.fingerprint] = it }
            else -> error("Unexpected ${method.name}")
        }
    } as MetadataDao

    /** [answer] returns the JSON for a request, null for "not found", or throws like a dropped connection. */
    private fun scraper(language: String, answer: (HttpUrl) -> String?) = TmdbScraper(
        metadataDaoProvider = { dao },
        http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.also { asked += it }
            val body = answer(url)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
                .code(if (body == null) 404 else 200).body((body ?: "{}").toResponseBody()).build()
        }.build(),
        language = { language },
    )

    private fun title(id: String, kind: String, meta: MetadataEntity, episode: Int? = null): MediaItemWithDetails {
        saved[id] = meta
        val item = MediaItemEntity(
            fingerprint = id, sourceId = "s", objectId = id, parentId = "", uri = "", title = id, normalizedTitle = id,
            mediaType = kind, seasonNumber = episode?.let { 1 }, episodeNumber = episode,
        )
        return MediaItemWithDetails(item, meta, null)
    }

    @Test
    fun aMissingTranslationFallsBackToTheEnglishDescription() = runTest {
        val film = title("film", MediaKind.MOVIE, MetadataEntity(fingerprint = "film", tmdbId = 7, tmdbMediaType = "movie", title = "Old", userRating = 9f))
        val updated = scraper("de") { url ->
            val german = url.queryParameter("language") == "de"
            """{"id":7,"title":"${if (german) "Der Film" else "The Film"}","overview":"${if (german) "" else "In English"}"}"""
        }.refreshMatched(listOf(film), "key")

        assertEquals(1, updated)
        assertEquals("Der Film", saved.getValue("film").title)
        assertEquals("In English", saved.getValue("film").overview)
        assertEquals(9f, saved.getValue("film").userRating)
    }

    @Test
    fun englishAsksForNoLanguageAndNothingTwice() = runTest {
        val film = title("film", MediaKind.MOVIE, MetadataEntity(fingerprint = "film", tmdbId = 7, tmdbMediaType = "movie", title = "Old"))
        scraper("en") { """{"id":7,"title":"The Film","overview":""}""" }.refreshMatched(listOf(film), "key")
        assertNull(asked.single().queryParameter("language"))
    }

    @Test
    fun aDroppedConnectionKeepsWhatWasThere() = runTest {
        fun meta(id: String, tmdb: Int) =
            MetadataEntity(fingerprint = id, tmdbId = tmdb, tmdbMediaType = "tv", tmdbShowId = 5, title = "Show", episodeTitle = "Old name")
        val episodes = listOf(title("e1", MediaKind.EPISODE, meta("e1", 51), 1), title("e2", MediaKind.EPISODE, meta("e2", 52), 2))
        val updated = scraper("de") { url ->
            when {
                url.encodedPath.endsWith("/episode/1") -> """{"id":51,"name":"Neuer Name","overview":"x"}"""
                url.encodedPath.endsWith("/episode/2") -> throw IOException("offline")
                else -> """{"id":5,"name":"Serie","overview":"x"}"""
            }
        }.refreshMatched(episodes, "key")

        assertEquals(1, updated)
        assertEquals("Neuer Name", saved.getValue("e1").episodeTitle)
        assertEquals("Old name", saved.getValue("e2").episodeTitle)
    }
}
