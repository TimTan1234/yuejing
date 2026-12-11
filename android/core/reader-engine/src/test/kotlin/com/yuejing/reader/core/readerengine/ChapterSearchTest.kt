package com.yuejing.reader.core.readerengine

import kotlin.test.Test
import kotlin.test.assertEquals

class ChapterSearchTest {
    @Test
    fun findsMultipleCaseInsensitiveMatchesWithAbsoluteOffsetsAndClippedContext() {
        val blocks = listOf(
            ContentBlock.Title("cat", 2),
            ContentBlock.Paragraph("CAT xyz cAt", 50),
            ContentBlock.Image("cat.png", 1, 1, 80),
            ContentBlock.Paragraph("no match", 100),
        )
        assertEquals(
            listOf(
                SearchHit(7, 2, 5, "cat", 0),
                SearchHit(7, 50, 53, "CAT x", 0),
                SearchHit(7, 58, 61, "z cAt", 2),
            ),
            findMatches(7, blocks, "caT", contextChars = 2),
        )
    }

    @Test
    fun skipsEmptyQueriesAndMatchesSpanningMultipleBlocks() {
        val blocks = listOf(ContentBlock.Title("ab", 1), ContentBlock.Paragraph("cd", 10))
        assertEquals(emptyList(), findMatches(0, blocks, ""))
        assertEquals(emptyList(), findMatches(0, blocks, "bc"))
    }

    @Test
    fun contextKeepsSupplementaryCharactersWholeWhileOffsetsStayInUtf16() {
        val blocks = listOf(ContentBlock.Paragraph("前𠮷a𠮷后", 20))
        assertEquals(
            listOf(SearchHit(5, 23, 24, "𠮷a𠮷", 2)),
            findMatches(5, blocks, "A", contextChars = 1),
        )
    }
}
