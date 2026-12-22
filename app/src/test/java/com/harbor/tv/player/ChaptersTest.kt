package com.harbor.tv.player

import androidx.media3.common.Label
import androidx.media3.extractor.metadata.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChaptersTest {
    private fun chapter(start: Long, title: String? = null, end: Long? = null, hidden: Boolean = false): Chapter =
        Chapter.Builder().setStartTimeMs(start).setHidden(hidden)
            .apply { end?.let { setEndTimeMs(it) }; title?.let { setTitle(Label("en", it)) } }.build()

    @Test
    fun chapterMarks_areInOrderOnceEachWithNamesAndEnds() {
        val found = listOf(chapter(90_000), chapter(0, "Cold open"), chapter(0, "Cold open"), chapter(30_000, "Intro"), chapter(50_000, "secret", hidden = true))
        assertEquals(
            listOf(ChapterMark(0, 30_000, "Cold open"), ChapterMark(30_000, 90_000, "Intro"), ChapterMark(90_000, null, "Chapter 3")),
            chapterMarks(found),
        )
        assertEquals(100_000L, chapterMarks(listOf(chapter(90_000, end = 100_000))).single().endMs)
    }

    @Test
    fun introEnd_onlyWhileAShortIntroPlays() {
        val marks = listOf(ChapterMark(0, 30_000, "Cold open"), ChapterMark(30_000, 90_000, "Intro"), ChapterMark(90_000, null, "Part 1"))
        assertNull(marks.introEnd(29_000))
        assertEquals(90_000L, marks.introEnd(30_000))
        assertNull(marks.introEnd(89_500))
        assertNull(marks.introEnd(90_000))
        assertNull(emptyList<ChapterMark>().introEnd(0))
        for (name in listOf("OP", "Opening", "opening credits", "Main Title Sequence", "Introduction")) {
            assertEquals(name, 60_000L, listOf(ChapterMark(0, 60_000, name)).introEnd(1_000))
        }
        for (name in listOf("Chapter 1", "The Opening Gambit", "Operation", "Outro")) {
            assertNull(name, listOf(ChapterMark(0, 60_000, name)).introEnd(1_000))
        }
        assertNull("a film's first scene", listOf(ChapterMark(0, 400_000, "Opening")).introEnd(1_000))
    }
}
