package com.harbor.tv.ui

import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatPlaysNextTest {
    private fun title(id: String, kind: String, season: Int? = null) = MediaItemWithDetails(
        item = MediaItemEntity(
            fingerprint = id, sourceId = "s", objectId = id, parentId = "", uri = "", title = id, normalizedTitle = id,
            mediaType = kind, seasonNumber = season,
        ),
        metadata = null,
        playbackState = null,
    )

    @Test
    fun aShowCarriesOnIntoTheNextSeasonButSpecialsStaySeparate() {
        val special = title("s0", MediaKind.EPISODE, 0)
        val (last, first) = title("1x02", MediaKind.EPISODE, 1) to title("2x01", MediaKind.EPISODE, 2)
        val all = listOf(special, last, first)

        val request = episodeRequest(all, last, resume = true)!!
        assertEquals(listOf("1x02", "2x01"), request.queue.map { it.item.fingerprint })
        assertEquals(0, request.startIndex)
        assertEquals(listOf("s0"), episodeRequest(all, special, resume = true)!!.queue.map { it.item.fingerprint })
        // Never start a different episode because the asked one is missing
        assertNull(episodeRequest(listOf(first), last, resume = true))
    }

    @Test
    fun aFilmLeadsToAnotherTitleOnlyInAPlaylist() {
        val films = listOf(title("a", MediaKind.MOVIE), title("b", MediaKind.MOVIE))
        val episodes = listOf(title("1", MediaKind.EPISODE, 1), title("2", MediaKind.EPISODE, 1))
        assertNull(PlayerUiState(queue = films).autoNextItem)
        assertEquals("b", PlayerUiState(queue = films, isPlaylist = true).autoNextItem?.item?.fingerprint)
        assertEquals("2", PlayerUiState(queue = episodes).autoNextItem?.item?.fingerprint)
        assertNull(PlayerUiState(queue = episodes, currentIndex = 1).autoNextItem)
    }
}
