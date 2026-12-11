package com.yuejing.reader.core.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BookshelfCoverTest {
    @Test
    fun acceptsOfficialBookLinks() {
        assertEquals("1047811247", parseQidianBookId("https://www.qidian.com/book/1047811247/"))
        assertEquals("1047811247", parseQidianBookId(" https://m.qidian.com/book/1047811247?from=share "))
    }

    @Test
    fun rejectsOtherHostsPathsAndPorts() {
        assertNull(parseQidianBookId("https://www.qidian.com.example.org/book/1047811247/"))
        assertNull(parseQidianBookId("http://m.qidian.com/book/1047811247/"))
        assertNull(parseQidianBookId("https://m.qidian.com:8443/book/1047811247/"))
        assertNull(parseQidianBookId("https://m.qidian.com/chapter/1047811247/"))
        assertNull(parseQidianBookId("https://m.qidian.com/book/1047811247/extra"))
    }
    @Test
    fun matchesNormalizedTitlesAndRequiresAnExactKnownAuthor() {
        val books = listOf(
            CoverBookMatch("1047811247", "科幻 书", "甲"),
            CoverBookMatch("1047811248", "科幻书", "乙"),
            CoverBookMatch("abc", "科幻书", "乙"),
        )
        val title = normalizeCoverTitle(" 《科幻书》 ")
        assertEquals(setOf("1047811248"), exactCoverMatches(title, normalizeCoverAuthor("作者：乙 著"), books))
        assertEquals(emptySet(), exactCoverMatches(title, "乙乙", books))
        assertEquals(setOf("1047811247", "1047811248"), exactCoverMatches(title, "", books))
    }

    @Test
    fun multipleRankingsForOneBookDoNotCreateAmbiguity() {
        val book = CoverBookMatch("1047811247", "科幻书", "甲")
        assertEquals(setOf(book.id), exactCoverMatches("科幻书", "", listOf(book, book)))
    }
}
