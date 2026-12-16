package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.*
import org.junit.Assert.*
import org.junit.Test

class PersonalPicksTest {
    @Test fun readingSignalsAreBounded() {
        assertEquals(0, readingWeight(ReadStatus.UNREAD, 0f, 0))
        assertEquals(3, readingWeight(ReadStatus.READING, 50f, 1800))
        assertEquals(6, readingWeight(ReadStatus.FINISHED, 100f, Long.MAX_VALUE))
    }
    private fun ranked(id: String, author: String = "作者$id", genre: String = "都市", tag: String = "") =
        RankedBook(id, "书$id", author, genre, "", "", "", 1, tags = listOf(tag))
    private val saved = Book("1", "k", "书1", "作者1", SourceType.LOCAL_TXT, 1, null, ReadStatus.READING,
        null, false, null, 2L, 1L, 1L, false)

    @Test fun personalReasonsAndDeduplication() {
        val pool = listOf(ranked("1", tag = "推理"), ranked("2"), ranked("3", tag = "推理"),
            ranked("4", author = "作者1"), ranked("3", tag = "推理"))
        val picks = personalPicks(pool, listOf(saved))
        assertEquals(listOf("4", "3", "2"), picks.map { it.book.id })
        assertTrue(picks[0].reason.contains("作者1"))
        assertTrue(picks[1].reason.contains("推理"))
        assertTrue(picks[2].reason.contains("都市"))
    }

    @Test fun noInventedReasonsForEmptyDeletedOrMismatchedHistory() {
        val pool = listOf(ranked("1", author = "另一作者"), ranked("2"))
        assertTrue(personalPicks(pool, emptyList()).isEmpty())
        assertTrue(personalPicks(pool, listOf(saved)).isEmpty())
        assertTrue(personalPicks(pool, listOf(saved.copy(isDeleted = true))).isEmpty())
    }
}
