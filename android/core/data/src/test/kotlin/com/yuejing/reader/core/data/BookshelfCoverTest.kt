package com.yuejing.reader.core.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BookshelfCoverTest {
    @Test
    fun automaticCoverCanReuseOnlyAVerifiedMobileBookId() {
        assertEquals("12345", matchedMobileCover("qidian", "12345", "web")?.id)
        assertNull(matchedMobileCover("jjwxc", "12345", "web"))
        assertNull(matchedMobileCover("qidian", "12345", "daosearch"))
        assertNull(matchedMobileCover("qidian", "../12345", "web"))
    }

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

    @Test
    fun importedTxtOutsideRankingsCanResolveWithoutAuthorOrLookupServer() {
        assertEquals(setOf("1040855767"), exactCoverMatches("深空之影", "", verifiedCoverBooks))
        assertEquals(emptySet(), exactCoverMatches("深空之影", "其他作者", verifiedCoverBooks))
    }

    @Test
    fun mobileSearchKeepsAmbiguityAndIgnoresFuzzyResults() {
        fun row(id: String, title: String, author: String) = """
            <li class="y-list__item"><a data-bid="$id"><h2><mark>远山</mark>$title</h2>
                <p class="_searchBookAuthor_abc_429">$author</p></a></li>
        """
        val books = mobileCoverBooks(row("12345", "传", "甲") + row("12346", "", "乙") + row("12347", "", "甲"))
        assertEquals(setOf("12346", "12347"), exactCoverMatches("远山", "", books))
        assertEquals(setOf("12347"), exactCoverMatches("远山", "甲", books))
    }

    @Test
    fun unavailableSearchPageIsNotAnEmptyCatalog() {
        kotlin.test.assertFailsWith<java.io.IOException> { mobileCoverBooks("<title>访问受限</title>") }
    }
}
