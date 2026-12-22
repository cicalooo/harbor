package com.harbor.tv.data.db

import com.harbor.tv.ui.searchKey
import com.harbor.tv.ui.searchRank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibrarySearchTest {
    private fun rank(title: String, query: String) = searchRank(searchKey(title), searchKey(query))

    @Test
    fun spokenTitlesMatchWrittenOnes() {
        assertEquals(0, rank("Avengers: Endgame", "avengers endgame"))
        assertEquals(0, rank("Spider-Man: No Way Home", "spiderman"))
        assertEquals(1, rank("The Amazing Spider-Man", "Spiderman"))
        assertEquals(0, rank("Amélie", "amelie"))
        assertEquals(0, rank("Fast & Furious", "fast and furious"))
        assertEquals(0, rank("Schindler's List", "schindlers list"))
        assertEquals(0, rank("WALL·E", "wall-e"))
        assertEquals(1, rank("The Lord of the Rings", "rings lord"))
    }

    @Test
    fun typingFindsPartsOfWordsButNotAcrossThem() {
        assertEquals(0, rank("Avengers: Endgame", "ave"))
        assertEquals(1, rank("Avengers: Endgame", "game"))
        assertNull(rank("The Art of War", "heart"))
        assertNull(rank("Avengers: Endgame", "avengers ultron"))
        assertNull(rank("Avengers: Endgame", "%"))
    }

    /** Runs the real query on desktop SQLite. */
    @Test
    fun namesAreTheOnesShownInTheLibrary() {
        val conn = createAt(7)
        fun add(id: String, kind: String, vararg meta: Pair<String, Any?>) {
            conn.insertRow("media_items", "fingerprint" to id, "mediaType" to kind, "title" to "$id.WEB-DL.mkv", "parsedTitle" to "Parsed $id")
            conn.insertRow("metadata", "fingerprint" to id, *meta)
        }
        add("film", MediaKind.MOVIE, "title" to "A Film")
        add("renamed", MediaKind.MOVIE, "title" to "Wrong", "customTitle" to "Right")
        add("unnamed", MediaKind.MOVIE)
        // An episode goes by its own name; its show has a card of its own
        add("episode", MediaKind.EPISODE, "title" to "The Show", "episodeTitle" to "Pilot")
        add("other", MediaKind.UNSCRAPED, "title" to "Not in the library")

        val names = conn.prepareStatement(TITLE_NAMES_SQL).executeQuery().let { rs ->
            generateSequence { if (rs.next()) rs.getString("fingerprint") to rs.getString("name") else null }.toMap()
        }
        assertEquals(mapOf("film" to "A Film", "renamed" to "Right", "unnamed" to "Parsed unnamed", "episode" to "Pilot"), names)
    }
}
