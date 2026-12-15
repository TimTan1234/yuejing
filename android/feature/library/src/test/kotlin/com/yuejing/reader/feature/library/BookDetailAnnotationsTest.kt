package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.HighlightNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookDetailAnnotationsTest {
    private fun bookmark(time: Long, deleted: Boolean = false) = Bookmark(
        "b$time", "book", 7, 143, null, "第八章", "书签原句", time, time, deleted,
    )

    private fun note(time: Long, content: String? = "我的笔记", deleted: Boolean = false) = HighlightNote(
        "n$time", "book", 12, 289, 300, null, null, "第十三章", "划线原句", content,
        "#ff0000", time, time, deleted,
    )

    @Test
    fun latestTwoAreMergedAcrossTypesAndKeepOriginalAnchors() {
        val items = recentDetailAnnotations(listOf(bookmark(1), bookmark(3)), listOf(note(2)))
        assertEquals(listOf(3L, 2L), items.map { it.createdAt })
        assertEquals(7 to 143, items[0].chapterIndex to items[0].charOffset)
        assertEquals(12 to 289, items[1].chapterIndex to items[1].charOffset)
        assertEquals("我的笔记", items[1].preview)
        assertTrue(items[0].isBookmark)
    }

    @Test
    fun deletedEntriesDoNotDisplaceOlderActiveEntries() {
        val items = recentDetailAnnotations(listOf(bookmark(5, true), bookmark(1)), listOf(note(4, deleted = true)))
        assertEquals(listOf(1L), items.map { it.createdAt })
        assertTrue(recentDetailAnnotations(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun HighlightWithoutNoteFallsBackToSelectedText() {
        assertEquals("划线原句", recentDetailAnnotations(emptyList(), listOf(note(1, "  "))).single().preview)
        assertEquals("划线原句", recentDetailAnnotations(emptyList(), listOf(note(1, null))).single().preview)
    }
}
