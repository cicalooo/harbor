package com.harbor.tv.data.sync

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncRecordsTest {

    private val theme = SyncKey(SyncKind.SETTINGS, "theme_preset")
    private val film = SyncKey(SyncKind.PLAYBACK, "f1")
    private val list = SyncKey(SyncKind.PLAYLIST, "p1")

    private fun played(epoch: Long, pos: Long = 0L) =
        syncJson.encodeToString(SyncPlayback(positionMs = pos, lastPlayedEpoch = epoch))

    private fun plan(
        local: Map<SyncKey, String> = emptyMap(),
        base: Map<SyncKey, String> = emptyMap(),
        remote: Map<SyncKey, String?> = emptyMap(),
    ) = planSync(local, base, remote)

    private val nothing = SyncPlan(emptyMap(), emptyMap())

    @Test
    fun firstTvSendsEverythingAndThenHasNothingToDo() {
        val local = mapOf(theme to "\"A\"", film to played(1))
        assertEquals(SyncPlan(emptyMap(), local), plan(local = local))
        assertEquals(nothing, plan(local = local, base = local))
        assertEquals(nothing, plan(local = local, base = local, remote = local))
    }

    @Test
    fun aJoiningTvTakesOverSharedSettingsAndKeepsTheNewestHistory() {
        val result = plan(
            local = mapOf(theme to "\"mine\"", film to played(200)),
            remote = mapOf(theme to "\"shared\"", film to played(100)),
        )
        assertEquals(mapOf<SyncKey, String?>(theme to "\"shared\""), result.apply)
        assertEquals(mapOf<SyncKey, String?>(film to played(200)), result.push)
    }

    @Test
    fun changesTravelInWhicheverDirectionTheyWereMade() {
        val base = mapOf(theme to "\"A\"")
        assertEquals(SyncPlan(emptyMap(), mapOf(theme to "\"B\"")), plan(mapOf(theme to "\"B\""), base))
        assertEquals(SyncPlan(mapOf(theme to "\"C\""), emptyMap()), plan(base, base, mapOf(theme to "\"C\"")))
        // Changed on both: the TV someone is holding the remote for wins
        assertEquals(SyncPlan(emptyMap(), mapOf(theme to "\"B\"")), plan(mapOf(theme to "\"B\""), base, mapOf(theme to "\"C\"")))
    }

    @Test
    fun historyChangedOnBothTvsKeepsTheMostRecentlyPlayed() {
        val base = mapOf(film to played(1))
        assertEquals(SyncPlan(mapOf(film to played(9)), emptyMap()), plan(mapOf(film to played(5)), base, mapOf(film to played(9))))
        assertEquals(SyncPlan(emptyMap(), mapOf(film to played(9))), plan(mapOf(film to played(9)), base, mapOf(film to played(5))))
    }

    @Test
    fun deletingAPlaylistTravelsButMissingHistoryNeverDoes() {
        val base = mapOf(list to "{}", film to played(1))
        assertEquals(SyncPlan(emptyMap(), mapOf(list to null)), plan(base = base))
        assertEquals(SyncPlan(mapOf(list to null), emptyMap()), plan(base, base, mapOf(list to null)))
        // History missing here but updated on another TV comes back
        assertEquals(mapOf<SyncKey, String?>(film to played(2)), plan(base = base, remote = mapOf(film to played(2))).apply)
    }

    @Test
    fun valuesFromOtherVersionsAreRewrittenAndNonsenseIsDropped() {
        val newer = syncJson.parseToJsonElement("""{"lastPlayedEpoch":5,"someFutureField":1,"watched":true}""")
        assertEquals(
            syncJson.encodeToString(SyncPlayback(watched = true, lastPlayedEpoch = 5)),
            normalizeSyncValue(SyncKind.PLAYBACK, newer),
        )
        assertEquals("true", normalizeSyncValue(SyncKind.SETTINGS, JsonPrimitive(true)))
        assertNull(normalizeSyncValue(SyncKind.SETTINGS, newer))
        assertNull(normalizeSyncValue(SyncKind.PLAYLIST, newer))
        assertNull(normalizeSyncValue(SyncKind.PLAYBACK, JsonNull))
        assertNull(normalizeSyncValue("from_the_future", JsonPrimitive(1)))
    }
}
