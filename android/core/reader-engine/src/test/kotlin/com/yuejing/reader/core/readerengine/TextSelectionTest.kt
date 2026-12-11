package com.yuejing.reader.core.readerengine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TextSelectionTest {
    @Test
    fun hitTestChecksLineStartActualLastAdvanceAndWhitespace() {
        val page = layout(listOf(ContentBlock.Paragraph("甲 ab", 10), ContentBlock.Paragraph("乙", 30))).single()
        assertNull(page.hitTest(19.9f, 0f))
        assertEquals(10, page.hitTest(20f, 0f))
        assertNull(page.hitTest(32f, 0f))
        assertEquals(13, page.hitTest(44.9f, 19.9f))
        assertNull(page.hitTest(45f, 0f))
        assertNull(page.hitTest(20f, 20f))
        assertNull(page.hitTest(20f, 25f))
        assertEquals(30, page.hitTest(20f, 27f))
        assertNull(page.hitTest(Float.NaN, 27f))
    }

    @Test
    fun hitTestAssignsJustificationGapToTheNearestCharacter() {
        val page = layout(
            listOf(ContentBlock.Paragraph("甲乙丙丁", 40)),
            spec.copy(contentWidth = 35f, firstLineIndent = false, justify = true),
        ).single()
        assertEquals(listOf(0f, 12.5f, 25f), page.lines.first().x.toList())
        assertEquals(40, page.hitTest(10.1f, 0f))
        assertEquals(40, page.hitTest(11.24f, 0f))
        assertEquals(41, page.hitTest(11.25f, 0f))
        assertEquals(41, page.hitTest(12.5f, 0f))
        assertEquals(42, page.hitTest(34.99f, 0f))
        assertNull(page.hitTest(35f, 0f))
    }

    @Test
    fun caretAndHitTestKeepSurrogatePairsTogether() {
        val page = layout(listOf(ContentBlock.Paragraph("甲𠮷a", 10))).single()
        assertEquals(11, page.hitTest(30f, 1f))
        assertEquals(11, page.hitTest(39.9f, 1f))
        assertEquals(13, page.hitTest(40f, 1f))
        val caret = assertNotNull(page.caretOf(12))
        assertEquals(listOf(30f, 0f, 20f), listOf(caret.x, caret.lineTop, caret.lineBottom))
        assertNull(page.caretOf(14))
        assertNull(page.caretOf(9))
    }

    @Test
    fun shortPhraseStopsAtPunctuationAndNewlinesAndRejectsHitsOnThem() {
        val text = "前句，短句内容！\r\n又一段「引文」"
        val blocks = listOf(ContentBlock.Image("intro.png", 1, 1, 0), ContentBlock.Paragraph(text, 10))
        assertEquals(13 until 17, shortPhraseRange(blocks, 15))
        for (index in text.indices.filter { text[it] in "，！\r\n「」" }) {
            assertNull(shortPhraseRange(blocks, 10 + index))
        }
        assertNull(shortPhraseRange(blocks, 0))
        assertNull(shortPhraseRange(blocks, 15, maxLength = 0))
    }

    @Test
    fun longPhrasesCenterFortyCharactersAndStayWithinTheirBlock() {
        val blocks = listOf(ContentBlock.Paragraph("文".repeat(100), 200))
        assertEquals(230 until 270, shortPhraseRange(blocks, 250))
        assertEquals(200 until 240, shortPhraseRange(blocks, 200))
        assertEquals(260 until 300, shortPhraseRange(blocks, 299))

        val supplementary = listOf(ContentBlock.Paragraph("𠮷".repeat(50), 10))
        assertEquals(20 until 100, shortPhraseRange(supplementary, 61))
    }

    @Test
    fun selectionSpanningThreeLinesReturnsThreeRectsAndClipsAtThePageBoundaries() {
        val text = ContentBlock.Paragraph("甲乙丙丁戊己庚辛壬", 100)
        val unindented = spec.copy(contentWidth = 30f, firstLineIndent = false)
        val whole = layout(listOf(text), unindented).single()
        assertEquals(
            listOf(
                listOf(10f, 0f, 30f, 20f),
                listOf(0f, 20f, 30f, 40f),
                listOf(0f, 40f, 20f, 60f),
            ),
            whole.selectionRects(101, 108).coordinates(),
        )

        val pages = layout(listOf(text), unindented.copy(contentHeight = 40f))
        assertEquals(listOf(listOf(0f, 0f, 20f, 20f)), pages[1].selectionRects(101, 108).coordinates())
        assertEquals(emptyList(), pages[1].selectionRects(101, 106))
        assertEquals(emptyList(), whole.selectionRects(105, 105))
    }

    private fun List<SelectionRect>.coordinates() = map { listOf(it.left, it.top, it.right, it.bottom) }

    private fun layout(blocks: List<ContentBlock>, spec: TypesetSpec = this.spec): List<Page.Content> =
        ChapterTypesetter(spec, measurer, measurer).layout(0, blocks, null).pages.filterIsInstance<Page.Content>()

    private val measurer = GlyphMeasurer { text, out ->
        text.forEachIndexed { index, char ->
            out[index] = when {
                char.isLowSurrogate() -> 0f
                char.code < 128 -> 5f
                else -> 10f
            }
        }
    }

    private val spec = TypesetSpec(
        contentWidth = 100f,
        contentHeight = 200f,
        bodyFontPx = 10f,
        lineHeightPx = 20f,
        paragraphSpacingPx = 7f,
        letterSpacingPx = 0f,
        firstLineIndent = true,
        justify = false,
        titleFontPx = 14f,
        titleLineHeightPx = 28f,
        titleGapAfterPx = 20f,
    )
}
