package com.harbor.tv.ui

import java.text.Normalizer

private val ACCENTS = Regex("\\p{Mn}+")
private val NOT_A_WORD = Regex("[^\\p{L}\\p{N}]+")
private val APOSTROPHES = Regex("['’‘`]")

/** What a title sounds like: "Spider-Man: Élan & Co" becomes "spider man elan and co". Speech has no punctuation. */
internal fun searchKey(text: String): String =
    Normalizer.normalize(text.replace("&", " and "), Normalizer.Form.NFD)
        .replace(ACCENTS, "").replace(APOSTROPHES, "").lowercase().replace(NOT_A_WORD, " ").trim()

/** How well a title fits, both as [searchKey]s: 0 starts with the query, 1 has it further on, null doesn't fit. */
internal fun searchRank(title: String, query: String): Int? {
    if (query.isEmpty()) return null
    val words = title.split(' ')
    // "spiderman" has to find "spider man", but only from the start of a word: "heart" is not in "the art"
    val joined = query.replace(" ", "")
    fun runsFrom(word: Int) = words.drop(word).joinToString("").startsWith(joined)
    return when {
        runsFrom(0) -> 0
        query.split(' ').all { it in title } || words.indices.any(::runsFrom) -> 1
        else -> null
    }
}
