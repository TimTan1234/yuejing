package com.yuejing.reader.core.data

import com.yuejing.reader.core.readerengine.ContentBlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnnotationLogicTest {
    @Test
    fun bookmarkRangeIsHalfOpen() {
        assertTrue(bookmarkOffsetInPage(100, 100, 200))
        assertTrue(bookmarkOffsetInPage(199, 100, 200))
        assertFalse(bookmarkOffsetInPage(200, 100, 200))
        assertFalse(bookmarkOffsetInPage(99, 100, 200))
    }

    @Test
    fun overlapExcludesTouching() {
        assertTrue(rangesOverlap(0, 10, 9, 20))
        assertFalse(rangesOverlap(0, 10, 10, 20))
        assertFalse(rangesOverlap(10, 20, 0, 10))
    }

    @Test
    fun mergeTakesUnion() {
        assertEquals(10 to 20, mergeRanges(10, 20, emptyList()))
        assertEquals(5 to 30, mergeRanges(10, 20, listOf(5 to 12, 18 to 30)))
        assertEquals(10 to 20, mergeRanges(10, 20, listOf(12 to 15)))
    }

    @Test
    fun noteMerge() {
        assertEquals("new", mergedNote("new", listOf("old")))
        assertEquals("old", mergedNote(null, listOf(null, "old")))
        assertEquals("old", mergedNote("", listOf("old")))
        assertEquals(null, mergedNote(null, listOf(null, "")))
    }

    @Test
    fun searchOrderWraps() {
        assertEquals(listOf(2, 3, 4, 0, 1), searchOrder(5, 2))
        assertEquals(listOf(0, 1, 2), searchOrder(3, 0))
    }

    @Test
    fun chapterTextSpansBlocksWithoutNewlines() {
        val blocks = listOf(
            ContentBlock.Title("第一章", 0),
            ContentBlock.Paragraph("甲乙丙丁", 4),
            ContentBlock.Paragraph("戊己", 9),
        )
        assertEquals("乙丙", chapterTextOf(blocks, 5, 7))
        assertEquals("章甲乙丙丁戊", chapterTextOf(blocks, 2, 10))
    }
}
