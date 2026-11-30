package com.harbor.tv.data.db

import org.junit.Assert.assertEquals
import org.junit.Test

class FtsQuerySanitizerTest {

    @Test
    fun sanitizesSpecialCharactersAndUppercaseFtsOperators() {
        assertEquals("spider* man*", sanitizeFts4Query("Spider-Man"))
        assertEquals("mission* impossible*", sanitizeFts4Query("Mission: Impossible"))
        assertEquals("4k* dv*", sanitizeFts4Query("4K/DV"))
        assertEquals("harry* potter* and*", sanitizeFts4Query("Harry Potter AND"))
        assertEquals("foo* bar*", sanitizeFts4Query("\"foo\" (bar)*"))
        assertEquals("", sanitizeFts4Query("---:::()\""))
    }

    @Test
    fun escapesSqlLikeWildcards() {
        assertEquals("100\\%\\_test\\\\ok", escapeSqlLikeQuery("100%_test\\ok"))
    }
}
