package com.harbor.tv.data.db

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.sql.Connection

/** Columns not given get an empty text or 0. */
internal fun Connection.insertRow(table: String, vararg values: Pair<String, Any?>) {
    val given = values.toMap()
    val columns = schema(7).getValue("entities").jsonArray.map { it.jsonObject }.first { it.text("tableName") == table }
        .getValue("fields").jsonArray.map { it.jsonObject }.map { it.text("columnName") to it.text("affinity") }
    val sql = "INSERT INTO $table (${columns.joinToString { it.first }}) VALUES (${columns.joinToString { "?" }})"
    prepareStatement(sql).use { st ->
        columns.forEachIndexed { i, (name, affinity) ->
            st.setObject(i + 1, if (name in given) given[name] else if (affinity == "TEXT") "" else 0)
        }
        st.execute()
    }
}

/** Runs the real Continue Watching query on desktop SQLite. */
class ContinueWatchingTest {
    private val conn: Connection = createAt(7)

    private fun title(id: String, show: String = "", season: Int? = null, episode: Int? = null) {
        val kind = if (show.isEmpty()) MediaKind.MOVIE else MediaKind.EPISODE
        conn.insertRow("media_items", "fingerprint" to id, "mediaType" to kind, "showKey" to show, "seasonNumber" to season, "episodeNumber" to episode)
        conn.insertRow("metadata", "fingerprint" to id)
    }

    private fun played(id: String, at: Int, watched: Boolean = true, positionMs: Int = 60_000) =
        conn.insertRow("playback_state", "fingerprint" to id, "watched" to (if (watched) 1 else 0), "positionMs" to positionMs, "lastPlayedEpoch" to at)

    private fun row(limit: Int = 20): List<String> = conn.prepareStatement(CONTINUE_WATCHING_SQL.replace(":limit", "$limit")).use { st ->
        val rs = st.executeQuery()
        generateSequence { if (rs.next()) rs.getString("fingerprint") else null }.toList()
    }

    @Test
    fun finishedEpisodeIsReplacedByTheNextUnwatchedOne() {
        title("a1", "a", 1, 1); title("a2", "a", 1, 2); title("a3", "a", 1, 3); title("b1", "a", 2, 1)
        played("a1", at = 10)
        assertEquals(listOf("a2"), row())
        // Already seen, so it's skipped, across the season break too
        played("a2", at = 5); played("a3", at = 4)
        assertEquals(listOf("b1"), row())
        played("b1", at = 11)
        assertEquals(emptyList<String>(), row())
    }

    @Test
    fun eachShowHasOneCardAndNewestComesFirst() {
        title("a1", "a", 1, 1); title("a2", "a", 1, 2); title("a3", "a", 1, 3)
        title("c1", "c", 1, 1); title("c2", "c", 1, 2)
        title("film"); title("seen"); title("glanced")
        played("a1", at = 10, watched = false)
        played("a2", at = 30, watched = false)
        played("film", at = 20, watched = false)
        played("c1", at = 40)
        played("seen", at = 50)
        played("glanced", at = 60, watched = false, positionMs = 5_000)
        assertEquals(listOf("c2", "a2", "film"), row())
        assertEquals(listOf("c2"), row(limit = 1))
        // Opening the next episode for a moment doesn't lose the show
        played("c2", at = 70, watched = false, positionMs = 0)
        assertEquals(listOf("c2", "a2", "film"), row())
    }

    @Test
    fun specialsAndSeasonsDontLeadIntoEachOther() {
        title("s1", "a", 0, 1); title("a1", "a", 1, 1)
        played("s1", at = 10)
        assertEquals(emptyList<String>(), row())
    }

    @Test
    fun removedTitlesStayOutUntilPlayedAgain() {
        fun remove(id: String, show: String = "") = conn.createStatement().use {
            it.executeUpdate(REMOVE_FROM_CONTINUE_WATCHING_SQL.replace(":fingerprint", "'$id'").replace(":showKey", "'$show'"))
        }
        title("film"); title("other film")
        for (n in 1..3) title("a$n", show = "A", season = 1, episode = n)
        title("b1", show = "B", season = 1, episode = 1)
        played("film", at = 50, watched = false)
        played("other film", at = 40, watched = false)
        played("a1", at = 20)
        played("a2", at = 30, watched = false)
        played("b1", at = 10, watched = false)
        assertEquals(listOf("film", "other film", "a2", "b1"), row())

        // A show goes as a whole, or the episode before would take the card's place
        remove("a2", show = "A")
        remove("film")
        assertEquals(listOf("other film", "b1"), row())

        conn.createStatement().use { it.executeUpdate("UPDATE playback_state SET lastPlayedEpoch = 60, watched = 1 WHERE fingerprint = 'a2'") }
        assertEquals(listOf("a3", "other film", "b1"), row())
    }
}
