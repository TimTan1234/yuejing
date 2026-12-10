package com.yuejing.reader.core.readerengine

import com.yuejing.reader.core.parser.ParagraphBlock
import com.yuejing.reader.core.parser.StyleSpan
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentBuilderTest {
    @Test
    fun txtKeepsTrimmedOffsetsAndDropsTheNextVolumeHeading() {
        val raw = "\r\n\u3000第一 章\u00A0\r\n\t正文  𠮷。\u00A0\r\u3000\n 第二 段 \n\u3000第二 卷\t\r\n"
        val expected = listOf(
            ContentBlock.Title("第一 章", raw.indexOf("第一 章")),
            ContentBlock.Paragraph("正文  𠮷。", raw.indexOf("正文")),
            ContentBlock.Paragraph("第二 段", raw.indexOf("第二 段")),
        )
        assertEquals(expected, ContentBuilder.fromTxt(raw, "第一章", "第二卷"))
    }

    @Test
    fun txtAddsSyntheticTitleAndKeepsUnmatchedLines() {
        val raw = " \t开场\n 第一卷不是下一卷 "
        assertEquals(
            listOf(
                ContentBlock.Title("序", 0),
                ContentBlock.Paragraph("开场", raw.indexOf("开场")),
                ContentBlock.Paragraph("第一卷不是下一卷", raw.indexOf("第一卷")),
            ),
            ContentBuilder.fromTxt(raw, "序", "第二卷"),
        )
        assertEquals(listOf(ContentBlock.Title("序", 0)), ContentBuilder.fromTxt("\r\n\u00a0", "序", null))
    }

    @Test
    fun epubCountsUtf16AndNewlinesAndCountsEvenSkippedImages() {
        val blocks = listOf(
            ParagraphBlock.Title("章首", 1),
            ParagraphBlock.Text("开𠮷", listOf(StyleSpan(0, 1, StyleSpan.Style.BOLD))),
            ParagraphBlock.Image("images/missing.jpg"),
            ParagraphBlock.Image("images/map.jpg"),
            ParagraphBlock.Title("小节", 2),
            ParagraphBlock.Text("结束", emptyList()),
        )
        assertEquals(
            listOf(
                ContentBlock.Title("章首", 0),
                ContentBlock.Paragraph("开𠮷", 3),
                ContentBlock.Image("images/map.jpg", 200, 100, 9),
                ContentBlock.Title("小节", 11),
                ContentBlock.Paragraph("结束", 14),
            ),
            ContentBuilder.fromEpub(blocks, "目录章名") { if (it.endsWith("map.jpg")) 200 to 100 else null },
        )
    }

    @Test
    fun epubPrependsTitleWhenTextPrecedesAnyHeading() {
        val blocks = listOf(
            ParagraphBlock.Image("images/first.jpg"),
            ParagraphBlock.Text("开场", emptyList()),
            ParagraphBlock.Title("后续小节", 2),
        )
        assertEquals(
            listOf(
                ContentBlock.Title("合成标题", 0),
                ContentBlock.Image("images/first.jpg", 20, 10, 0),
                ContentBlock.Paragraph("开场", 2),
                ContentBlock.Title("后续小节", 5),
            ),
            ContentBuilder.fromEpub(blocks, "合成标题") { 20 to 10 },
        )
    }
}
