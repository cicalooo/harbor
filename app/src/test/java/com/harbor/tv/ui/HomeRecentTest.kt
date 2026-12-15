package com.harbor.tv.ui

import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.ShowSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeRecentTest {

    private fun item(fp: String, kind: String, added: Long = 0L, season: Int? = null, episode: Int? = null) =
        MediaItemWithDetails(
            item = MediaItemEntity(
                fingerprint = fp,
                sourceId = "s",
                objectId = fp,
                parentId = "p",
                uri = "u",
                title = fp,
                normalizedTitle = fp,
                mediaType = kind,
                seasonNumber = season,
                episodeNumber = episode,
                dateAddedEpoch = added,
            ),
            metadata = null,
            playbackState = null,
        )

    private fun show(key: String, latestAdded: Long) = ShowSummary(
        showKey = key,
        showTitle = key,
        episodeCount = 3,
        watchedCount = 0,
        posterUrl = "",
        backdropUrl = "",
        releaseYear = null,
        latestAddedEpoch = latestAdded,
    )

    @Test
    fun recentRowMixesMoviesAndSeriesNewestFirst() {
        val merged = mergeHomeRecent(
            movies = listOf(item("old-movie", MediaKind.MOVIE, added = 10), item("new-movie", MediaKind.MOVIE, added = 30)),
            shows = listOf(show("dark", latestAdded = 20)),
            limit = 2,
        )
        assertEquals(
            listOf("new-movie", "show:dark"),
            merged.map {
                when (it) {
                    is HomeRecentEntry.Movie -> it.item.item.fingerprint
                    is HomeRecentEntry.Series -> "show:${it.show.showKey}"
                }
            },
        )
    }

    @Test
    fun episodeTagIsSeasonByPaddedEpisode() {
        assertEquals("1x03", item("e", MediaKind.EPISODE, season = 1, episode = 3).episodeTag)
        assertEquals("2x12", item("e", MediaKind.EPISODE, season = 2, episode = 12).episodeTag)
        assertEquals("1x07", item("e", MediaKind.EPISODE, episode = 7).episodeTag)
        assertNull(item("e", MediaKind.EPISODE, season = 1).episodeTag)
        assertNull(item("m", MediaKind.MOVIE, season = 1, episode = 3).episodeTag)
    }
}
