package com.harbor.tv.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.Chapter

/** [endMs] is null for a last chapter that doesn't say where it ends. */
data class ChapterMark(val startMs: Long, val endMs: Long?, val title: String)

/** Every track of a file repeats its chapters, so the same start counts once. */
@UnstableApi
fun chapterMarks(found: List<Chapter>): List<ChapterMark> {
    val chapters = found.filter { !it.isHidden && it.startTimeMs >= 0L }.sortedBy { it.startTimeMs }.distinctBy { it.startTimeMs }
    return chapters.mapIndexed { i, chapter ->
        ChapterMark(
            startMs = chapter.startTimeMs,
            endMs = chapters.getOrNull(i + 1)?.startTimeMs ?: chapter.endTimeMs.takeIf { it > chapter.startTimeMs },
            title = chapter.title?.value?.trim().orEmpty().ifEmpty { "Chapter ${i + 1}" },
        )
    }
}

fun List<ChapterMark>.at(positionMs: Long): ChapterMark? = lastOrNull { it.startMs <= positionMs }

private val INTRO_TITLE = Regex("""(intro|introduction|op(ening)?( \d+)?|opening (credits|titles?|theme|song)|(main )?title sequence)""", RegexOption.IGNORE_CASE)

/** Where to jump to while an intro plays. Long chapters are left alone: a film's "Opening" is often its first scene. */
fun List<ChapterMark>.introEnd(positionMs: Long): Long? {
    val chapter = at(positionMs) ?: return null
    val end = chapter.endMs ?: return null
    val isIntro = INTRO_TITLE.matches(chapter.title) && end - chapter.startMs in 5_000L..180_000L
    return end.takeIf { isIntro && positionMs < end - 1_000L }
}
