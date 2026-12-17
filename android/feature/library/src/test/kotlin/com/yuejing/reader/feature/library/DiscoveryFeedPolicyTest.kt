package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryFeedPolicyTest {
    private fun book(id: String, status: String, rank: Int = id.toInt()) = RankedBook(
        id = id, title = "作品$id", author = "作者", category = "都市", intro = "简介。", cover = "",
        status = status, rank = rank, platform = DiscoveryPlatform.QIDIAN,
    )

    @Test
    fun shelfRankMatchRequiresBothTitleAndKnownAuthor() {
        val ranked = book("1", "连载")
        assertTrue(ranked.matchesShelfWork(" 作品1", "作者 "))
        assertFalse(ranked.matchesShelfWork("作品1", "其他"))
        assertFalse(ranked.copy(author = "").matchesShelfWork("作品1", ""))
    }

    private fun board(slug: String, books: List<RankedBook>) = BookBoard(
        slug = slug, name = slug, channel = "male", date = "2026-12-15", books = books,
        platform = DiscoveryPlatform.QIDIAN,
    )

    @Test
    fun finishedMoreIncludesAllBoardsWithoutDuplicatesOrOngoingBooks() {
        val boards = listOf(
            board("hot", (1..8).map { book("$it", "完本") }),
            board("monthly", listOf(book("7", "完结"), book("9", "连载"), book("10", "已完结"))),
        )
        assertEquals((1..8).map { "$it" } + "10", finishedCollection(boards).map { it.id })
        assertEquals(3, discoveryPreviewSections(boards, "qidian:1").single { it.coverGrid }.books.size)
    }

    @Test
    fun featuredBookAppearsInGuideAndOriginalTopThreeStayRankedOnlyOnce() {
        val top = (1..7).map { book("$it", if (it in 2..5) "完本" else "连载", it) }
        val sections = discoveryPreviewSections(listOf(board("hot", top)), "qidian:1")

        assertEquals(listOf(2, 3, 4), sections.first().books.map(RankedBook::rank))
        val books = sections.flatMap(DiscoveryPreviewSection::books)
        assertFalse(books.any { it.id == "1" })
        assertEquals(books.size, books.map(RankedBook::compositeId).distinct().size)
        assertTrue(sections.any { it.coverGrid })
        assertTrue(sections.first { it.coverGrid }.books.all { it.status == "完本" })
    }

    @Test
    fun omitsFinishedGroupWithoutExplicitFinishedStatuses() {
        val sections = discoveryPreviewSections(
            listOf(board("hot", (1..6).map { book("$it", if (it == 1) "完结" else "连载", it) })),
            "qidian:1",
        )
        assertFalse(sections.any { it.coverGrid })
    }

    @Test
    fun deduplicatesBooksAcrossAllPreviewSections() {
        val first = board("hot", (1..5).map { book("$it", "连载", it) })
        val second = board("monthly", listOf(book("3", "连载", 1), book("6", "连载", 2), book("7", "连载", 3)))
        val sections = discoveryPreviewSections(listOf(first, second), "qidian:1")
        val books = sections.flatMap(DiscoveryPreviewSection::books)

        assertEquals(books.size, books.map(RankedBook::compositeId).distinct().size)
        assertEquals(listOf("2", "3", "4", "5", "6", "7"), books.map(RankedBook::id))
    }

    @Test
    fun positionPrefersBookIdThenFallsBackToItsBoardAndClampsLastResort() {
        val keys = listOf("hero", "section:hot", "book:2", "section:monthly")
        assertEquals(2 to 18, restoreDiscoveryPosition(
            DiscoveryPosition("book:2", 18, 3, "hot"), keys, mapOf("hot" to "section:hot"),
        ))
        assertEquals(1 to 0, restoreDiscoveryPosition(
            DiscoveryPosition("book:gone", 18, 3, "hot"), keys, mapOf("hot" to "section:hot"),
        ))
        assertEquals(3 to 0, restoreDiscoveryPosition(
            DiscoveryPosition("book:gone", 18, 90, "missing"), keys, emptyMap(),
        ))
    }
}
