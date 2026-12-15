package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.ChapterEntity
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class BookDetailPreviewTest {
    // Preview loading must not touch unrelated book, file, source or progress queries.
    private inline fun <reified T> unusedDao(): T = Proxy.newProxyInstance(
        T::class.java.classLoader, arrayOf(T::class.java),
    ) { _, method, _ -> error("Unexpected query: ${method.name}") } as T

    private fun repository(chapters: FakeChapterDao) = BookDetailRepository(
        unusedDao(), unusedDao(), unusedDao(), chapters, unusedDao(), unusedDao(),
    )

    private fun chapters(count: Int) = FakeChapterDao().apply {
        rows += (0 until count).map { index ->
            ChapterEntity(bookId = "book", chapterIndex = index, title = "章$index", contentOffset = null,
                contentLength = null, globalCharStart = null, sourceUrl = null, isCached = false)
        }
        rows += ChapterEntity(bookId = "other", chapterIndex = 1, title = "别的书", contentOffset = null,
            contentLength = null, globalCharStart = null, sourceUrl = null, isCached = false)
    }

    @Test
    fun previewClipsAtBothEndsAndDoesNotIncludeAnotherBook() = runBlocking {
        val repo = repository(chapters(5))
        assertEquals(listOf(0, 1), repo.loadChapterPreview("book", 0).map { it.index })
        assertEquals(listOf(1, 2, 3), repo.loadChapterPreview("book", 2).map { it.index })
        assertEquals(listOf(3, 4), repo.loadChapterPreview("book", 4).map { it.index })
    }

    @Test
    fun singleChapterEmptyAndMissingProgressAreHandled() = runBlocking {
        assertEquals(listOf(0), repository(chapters(1)).loadChapterPreview("book", 0).map { it.index })
        assertEquals(emptyList(), repository(chapters(0)).loadChapterPreview("book", 0))
        assertEquals(emptyList(), repository(chapters(5)).loadChapterPreview("book", null))
    }
}
