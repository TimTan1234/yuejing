package com.yuejing.reader.feature.library

import androidx.lifecycle.SavedStateHandle
import com.yuejing.reader.core.data.CatalogFilters
import com.yuejing.reader.core.data.CatalogQuery
import com.yuejing.reader.core.data.InsightBook
import com.yuejing.reader.core.data.InsightResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogStateTest {
    private val query = CatalogQuery("qimao", CatalogFilters(tags = listOf("种田", "系统"), tagMatch = "any", status = "completed"))
    private fun book(id: String) = InsightBook("qimao", "七猫", id, "https://daosearch.io/qimao/book/$id", "书$id")

    @Test
    fun conditionsAndResultsOutliveThePage() {
        val handle = SavedStateHandle()
        val state = CatalogState(handle)
        state.open = true
        state.query = query
        val results = state.results
        results.add(1, InsightResponse(books = listOf(book("1"), book("2")), last = 2))
        results.page = 2
        results.add(2, InsightResponse(books = listOf(book("2"), book("3")), last = 2))

        state.query = query.copy()
        assertSame(results, state.results)
        assertEquals(listOf("1", "2", "3"), results.books.map { it.id })
        assertEquals(2, results.loadedPage)

        val restored = CatalogState(handle)
        assertTrue(restored.open)
        assertEquals(query, restored.query)

        state.query = query.copy(sort = "words")
        assertNotSame(results, state.results)
    }

    @Test
    fun openedForATagStartsWithThatCondition() {
        val tag = CatalogQuery("qimao", CatalogFilters(tags = listOf("种田")))
        val state = CatalogState(SavedStateHandle(mapOf("catalog" to kotlinx.serialization.json.Json.encodeToString(
            CatalogQuery.serializer(), tag))))
        assertTrue(state.open)
        assertEquals(tag, state.query)
    }

    @Test
    fun updateTimeReadsAsAge() {
        val now = java.time.Instant.parse("2026-12-17T08:00:00Z")
        assertEquals(listOf("今天更新", "3 天前更新", "2 个月前更新", "1 年前更新", ""),
            listOf("2026-12-17T01:00:00Z", "2026-12-14T07:00:00+00:00", "2026-10-10T00:00:00Z", "2025-11-01T00:00:00Z", null)
                .map { updatedText(it, now) })
    }

    @Test
    fun largeNumbersAreShortened() {
        assertEquals(listOf("9.5", "9999", "1万", "84.9万", "375.8万", "2.3亿"),
            listOf<Number>(9.5, 9999L, 10000, 848768L, 3757961.0, 230000000L).map(::amount))
    }

    @Test
    fun newAccessCodeDropsFetchedResults() {
        val state = CatalogState(SavedStateHandle())
        state.useSession(1)
        val results = state.results
        state.useSession(1)
        assertSame(results, state.results)
        state.useSession(2)
        assertNotSame(results, state.results)
    }

    @Test
    fun removingOneConditionKeepsTheOthers() {
        val conditions = query.filters.conditions().toMap()
        assertEquals(CatalogFilters(tags = listOf("系统"), status = "completed"), conditions["种田"])
        assertEquals(query.filters.copy(status = null), conditions["完结"])
    }

    @Test fun membersKeepDirectoryAndCrossPlatformIds() {
        val state = CatalogState(SavedStateHandle())
        val ref = com.yuejing.reader.core.data.BookListRef("qimao", "4", "推荐")
        state.query = query.copy(action = "lists")
        val directory = state.results
        directory.add(1, InsightResponse(lists = listOf(ref)))
        state.openList(ref)
        state.members.add(1, InsightResponse(books = listOf(book("1"), book("1").copy(source = "fanqie"))))
        assertEquals(2, state.members.books.size)
        state.selected = null
        assertSame(directory.list, state.results.list)
        assertEquals(ref, state.results.lists.single())
    }

    @Test fun recommendationsByFrequencyWithoutShelfBooks() {
        val result = mergePicks(listOf(book("1"), book("2"), book("3"), book("2"), book("4").copy(author = "作者")),
            setOf("qimao:3"), setOf("书4" to "作者"))
        assertEquals(listOf("2", "1"), result.map { it.id })
    }
}
