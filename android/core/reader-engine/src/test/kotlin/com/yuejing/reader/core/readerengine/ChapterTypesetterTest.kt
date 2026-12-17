package com.yuejing.reader.core.readerengine

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChapterTypesetterTest {
    @Test
    fun punctuationTailBorrowsWithoutChangingUtf16Offsets() {
        val text = "😀" + "字".repeat(14) + "……”"
        val lines = paragraph(text)
        assertEquals(text, lines.joinToString("") { it.slice })
        assertEquals("字……”", lines.last().slice)
        assertEquals(text.length - 4, lines.last().rawStart)
    }

    @Test
    fun balancedTitleKeepsOffsetsAndDoesNotSplitWordsOrClosingMarks() {
        val title = "第十二章 雨后的渡口"
        val lines = ChapterTypesetter(spec.copy(contentWidth = 130f), fixedMeasurer(), fixedMeasurer(14f))
            .layout(0, listOf(ContentBlock.Title(title, 31)), null).contentPages.flatMap { it.lines }
        assertEquals(listOf("第十二章 ", "雨后的渡口"), lines.map { it.slice })
        assertEquals(listOf(31, 36), lines.map { it.rawStart })
        for (text in listOf("甲乙丙丁戊。己庚辛壬", "甲乙丙ABC丁戊己庚")) {
            val rows = ChapterTypesetter(spec.copy(contentWidth = 80f), fixedMeasurer(), fixedMeasurer())
                .layout(0, listOf(ContentBlock.Title(text, 0)), null).contentPages.flatMap { it.lines }
            assertEquals(text, rows.joinToString("") { it.slice })
            assertTrue(rows.none { it.slice.startsWith("。") })
            if ("ABC" in text) assertTrue(rows.any { "ABC" in it.slice })
        }
    }

    @Test
    fun justifiedChineseParagraphAvoidsAnIsolatedLastCharacter() {
        val lines = paragraph("字".repeat(17), spec.copy(justify = true))
        assertEquals(listOf(15, 2), lines.map { it.slice.length })
        assertEquals(15, lines.last().rawStart)
        assertEquals(160f, lines.first().x.last() + 10f, absoluteTolerance = 0.01f)
    }

    @Test
    fun justificationKeepsPairedPunctuationContinuous() {
        for (pair in listOf("……", "——")) {
            val first = paragraph("甲${pair}乙丙丁", spec.copy(contentWidth = 45f, justify = true)).first()
            assertEquals(10f, first.x[2] - first.x[1])
            assertEquals(45f, first.x.last() + 10f)
        }
    }

    @Test
    fun sixteenFullWidthCharactersFitIn160Pixels() {
        val lines = paragraph("字".repeat(17))
        assertEquals(listOf(16, 1), lines.map { it.end - it.start })
        assertEquals(150f, lines[0].x.last())
    }

    @Test
    fun closingPunctuationMovesWithPrecedingCharacterAndOpeningPunctuationMovesDown() {
        assertEquals(listOf("甲乙", "丙。丁"), paragraph("甲乙丙。丁", spec.copy(contentWidth = 30f)).map { it.slice })
        assertEquals(listOf("甲乙", "“丙丁"), paragraph("甲乙“丙丁", spec.copy(contentWidth = 30f)).map { it.slice })
        assertEquals(
            listOf("甲", "乙。”", "丙"),
            paragraph("甲乙。”丙", spec.copy(contentWidth = 30f)).map { it.slice },
        )
    }

    @Test
    fun pairedEllipsisAndDashMayStartALineWithoutSplitting() {
        for (pair in listOf("……", "——")) {
            assertEquals(listOf("甲乙", "${pair}丙"), paragraph("甲乙${pair}丙", spec.copy(contentWidth = 30f)).map { it.slice })
            assertEquals(listOf(pair, "丙"), paragraph("${pair}丙", spec.copy(contentWidth = 10f)).map { it.slice })
        }
    }

    @Test
    fun latinWordsMoveWholeUnlessTheyAreWiderThanTheLine() {
        assertEquals(
            listOf("甲乙", "abc甲"),
            paragraph("甲乙abc甲", spec.copy(contentWidth = 30f)).map { it.slice },
        )
        assertEquals(
            listOf("abcdef", "g1"),
            paragraph("abcdefg1", spec.copy(contentWidth = 30f)).map { it.slice },
        )
    }

    @Test
    fun justificationFillsNonFinalLineWithoutStretchingInsideLatinWords() {
        val lines = paragraph("甲ab乙丙丁", spec.copy(contentWidth = 35f, justify = true))
        assertEquals("甲ab乙", lines[0].slice)
        assertEquals(5f, lines[0].x[2] - lines[0].x[1])
        assertEquals(35f, lines[0].x.last() + 10f, absoluteTolerance = 0.009f)
        assertContentEquals(floatArrayOf(0f, 10f), lines[1].x)
    }

    @Test
    fun indentationAppliesOnlyToParagraphStartsAndLetterSpacingOnlyOncePerGlyph() {
        val spec = spec.copy(contentWidth = 43f, firstLineIndent = true, letterSpacingPx = 1f)
        val lines = paragraph("甲𠮷乙丙丁", spec)
        assertEquals("甲𠮷", lines[0].slice)
        assertContentEquals(floatArrayOf(20f, 31f, 31f), lines[0].x)
        assertContentEquals(floatArrayOf(0f, 11f, 22f), lines[1].x)
        assertEquals(3, lines[1].rawStart)
    }

    @Test
    fun compressionReducesOnlyTheFirstFullWidthMarkInEachPair() {
        val text = "甲！”乙。"
        val normal = paragraph(text).single()
        val compressed = paragraph(text, spec.copy(punctuationCompression = true)).single()
        assertContentEquals(floatArrayOf(0f, 10f, 20f, 30f, 40f), normal.x)
        assertContentEquals(floatArrayOf(0f, 10f, 15f, 25f, 35f), compressed.x)
        assertContentEquals(
            paragraph("A!?B").single().x,
            paragraph("A!?B", spec.copy(punctuationCompression = true)).single().x,
        )
    }

    @Test
    fun compressionFitsClosingMarksBeforeKinsokuMovesThePrecedingCharacter() {
        val text = "甲乙！”丙"
        val narrow = spec.copy(contentWidth = 35f)
        assertEquals(listOf("甲", "乙！”", "丙"), paragraph(text, narrow).map { it.slice })
        val compressed = paragraph(text, narrow.copy(punctuationCompression = true))
        assertEquals(listOf("甲乙！”", "丙"), compressed.map { it.slice })
        assertContentEquals(floatArrayOf(0f, 10f, 20f, 25f), compressed[0].x)
    }

    @Test
    fun justificationUsesCompressionOnlyWhenBothMarksAreOnTheSameLine() {
        val compressed = spec.copy(contentWidth = 25f, justify = true, punctuationCompression = true)
        val aloneAtEnd = paragraph("甲，“乙", compressed)
        assertEquals(listOf("甲，", "“乙"), aloneAtEnd.map { it.slice })
        assertContentEquals(floatArrayOf(0f, 15f), aloneAtEnd[0].x)

        val paired = paragraph("甲！”乙", compressed.copy(contentWidth = 27f))
        assertEquals(listOf("甲！”", "乙"), paired.map { it.slice })
        assertContentEquals(floatArrayOf(0f, 11f, 17f), paired[0].x)
    }

    @Test
    fun kinsokuDoesNotChooseAnOverfullPrefixAheadOfANarrowCompressedPair() {
        val fixed = fixedMeasurer()
        val widths = GlyphMeasurer { text, out ->
            fixed.advances(text, out)
            for (index in text.indices) if (text[index] == '“') out[index] = 2f
        }
        val compressed = spec.copy(contentWidth = 28f, punctuationCompression = true)
        val lines = ChapterTypesetter(compressed, widths, widths)
            .layout(0, listOf(ContentBlock.Paragraph("甲乙，“丙", 0)), null)
            .contentPages.single().lines
        assertEquals(listOf("甲", "乙，“丙"), lines.map { it.slice })
    }

    @Test
    fun pageBreakKeepsContinuationOffsetAndSkipsParagraphGapAtTopOfPage() {
        val blocks = listOf(
            ContentBlock.Paragraph("甲乙丙丁戊己", 12),
            ContentBlock.Paragraph("后文", 25),
        )
        val layout = ChapterTypesetter(
            spec.copy(contentWidth = 40f, contentHeight = 20f, firstLineIndent = true),
            fixedMeasurer(), fixedMeasurer(),
        ).layout(0, blocks, null)
        val pages = layout.contentPages
        assertEquals(listOf(12, 14, 25), pages.map { it.rawStart })
        assertEquals(0f, pages[1].lines.single().x.first())
        assertEquals(0f, pages[1].lines.single().top)
        assertEquals(20f, pages[2].lines.single().x.first())
        assertEquals(0f, pages[2].lines.single().top)
    }

    @Test
    fun titleUsesItsOwnMeasuredSizeAndLineHeightWithGapBeforeBody() {
        val blocks = listOf(
            ContentBlock.Title("标题标题", 0),
            ContentBlock.Paragraph("正文", 10),
            ContentBlock.Paragraph("下一段", 20),
        )
        val lines = ChapterTypesetter(
            spec.copy(contentWidth = 45f, firstLineIndent = true, justify = true),
            fixedMeasurer(), fixedMeasurer(fullWidth = 14f),
        ).layout(0, blocks, null).contentPages.single().lines
        assertEquals(listOf("标题标", "题", "正文", "下一", "段"), lines.map { it.slice })
        assertContentEquals(floatArrayOf(0f, 14f, 28f), lines[0].x)
        assertEquals(listOf(0f, 28f, 76f, 103f, 123f), lines.map { it.top })
        assertEquals(listOf(28f, 28f, 20f, 20f, 20f), lines.map { it.height })
        assertEquals(listOf(true, true, false, false, false), lines.map { it.isTitle })
    }

    @Test
    fun coverPrecedesTitleOnlyContentPageAndOffsetChoosesLastMatchingPage() {
        val cover = VolumeCover("书名", "正文卷")
        val layout = ChapterTypesetter(spec, fixedMeasurer(), fixedMeasurer())
            .layout(7, listOf(ContentBlock.Title("章节名", 0)), cover)
        assertEquals(7, layout.chapterIndex)
        assertSame(cover, (layout.pages.first() as Page.Cover).cover)
        assertEquals("章节名", layout.contentPages.single().lines.single().slice)
        assertEquals(1, layout.pageIndexForOffset(0))
        assertEquals(1, layout.pageIndexForOffset(-1))
        val positions = ChapterLayout(0, listOf(Page.Cover(cover), Page.Content(emptyList(), emptyList(), 5),
            Page.Content(emptyList(), emptyList(), 18)))
        assertEquals(0, positions.pageIndexForOffset(0))
        assertEquals(1, positions.pageIndexForOffset(17))
        assertEquals(2, positions.pageIndexForOffset(18))
        assertEquals(2, positions.pageIndexForOffset(99))
    }

    @Test
    fun imagesFitProportionallyAndMoveWholeToAnotherPage() {
        val blocks = listOf(
            ContentBlock.Title("图片章", 0),
            ContentBlock.Image("tall.jpg", 300, 300, 4),
            ContentBlock.Image("small.jpg", 40, 20, 6),
        )
        val pages = ChapterTypesetter(
            spec.copy(contentWidth = 160f, contentHeight = 100f), fixedMeasurer(), fixedMeasurer(),
        ).layout(0, blocks, null).contentPages
        assertEquals(listOf(0, 4, 6), pages.map { it.rawStart })
        val tall = pages[1].images.single()
        val small = pages[2].images.single()
        assertEquals(listOf(30f, 0f, 100f, 100f), listOf(tall.left, tall.top, tall.width, tall.height))
        assertEquals(listOf(60f, 0f, 40f, 20f), listOf(small.left, small.top, small.width, small.height))
    }

    @Test
    fun measuresEachTextBlockOnceEvenAcrossPages() {
        var bodyCalls = 0
        var titleCalls = 0
        val widths = fixedMeasurer()
        val body = GlyphMeasurer { text, out -> bodyCalls++; widths.advances(text, out) }
        val title = GlyphMeasurer { text, out -> titleCalls++; widths.advances(text, out) }
        val layout = ChapterTypesetter(spec.copy(contentHeight = 28f), body, title).layout(
            0,
            listOf(
                ContentBlock.Title("这是长标题".repeat(10), 0),
                ContentBlock.Paragraph("正文".repeat(100), 100),
                ContentBlock.Paragraph("最后", 500),
            ),
            null,
        )
        assertTrue(layout.pages.size > 3)
        assertEquals(2, bodyCalls)
        assertEquals(1, titleCalls)
    }

    @Test
    fun timesOneLayoutOfTenThousandCharactersOnTheJvm() {
        val paragraph = "入夜之后，窗外风声渐起，书页停在故事的最后一行。".repeat(10).take(200)
        val blocks = listOf(ContentBlock.Title("第一章", 0)) + List(50) { index ->
            ContentBlock.Paragraph(paragraph, 4 + index * 201)
        }
        val engine = ChapterTypesetter(
            spec.copy(contentHeight = 500f, justify = true, firstLineIndent = true), fixedMeasurer(), fixedMeasurer(14f),
        )
        repeat(10) { engine.layout(0, blocks, null) }
        val start = System.nanoTime()
        val layout = engine.layout(0, blocks, null)
        val elapsed = System.nanoTime() - start
        assertEquals(10_000, layout.contentPages.sumOf { page ->
            page.lines.filterNot { it.isTitle }.sumOf { it.end - it.start }
        })
        println("10,000-character chapter layout (JVM, warmed): ${elapsed / 1_000_000.0} ms")
    }

    private fun paragraph(text: String, spec: TypesetSpec = this.spec): List<Line> =
        ChapterTypesetter(spec, fixedMeasurer(), fixedMeasurer())
            .layout(0, listOf(ContentBlock.Paragraph(text, 0)), null)
            .contentPages.flatMap { it.lines }

    private val ChapterLayout.contentPages get() = pages.filterIsInstance<Page.Content>()
    private val Line.slice get() = text.substring(start, end)

    private fun fixedMeasurer(fullWidth: Float = 10f) = GlyphMeasurer { text, out ->
        for (index in text.indices) {
            out[index] = when {
                text[index].isLowSurrogate() && index > 0 && text[index - 1].isHighSurrogate() -> 0f
                text[index].code < 128 -> fullWidth / 2f
                else -> fullWidth
            }
        }
    }

    private val spec = TypesetSpec(
        contentWidth = 160f,
        contentHeight = 200f,
        bodyFontPx = 10f,
        lineHeightPx = 20f,
        paragraphSpacingPx = 7f,
        letterSpacingPx = 0f,
        firstLineIndent = false,
        justify = false,
        titleFontPx = 14f,
        titleLineHeightPx = 28f,
        titleGapAfterPx = 20f,
    )
}
