package com.yuejing.reader.core.readerengine

import com.yuejing.reader.core.parser.ParagraphBlock

sealed interface ContentBlock {
    val rawStart: Int

    data class Title(val text: String, override val rawStart: Int) : ContentBlock
    data class Paragraph(val text: String, override val rawStart: Int) : ContentBlock
    data class Image(
        val zipPath: String,
        val widthPx: Int,
        val heightPx: Int,
        override val rawStart: Int,
    ) : ContentBlock
}

object ContentBuilder {
    fun fromTxt(raw: String, chapterTitle: String, dropTrailingLine: String?): List<ContentBlock> {
        val blocks = ArrayList<ContentBlock>()
        var lineStart = 0
        while (lineStart < raw.length) {
            var next = lineStart
            while (next < raw.length && raw[next] != '\r' && raw[next] != '\n') next++
            var start = lineStart
            var end = next
            while (start < end && raw[start].isLineWhitespace()) start++
            while (end > start && raw[end - 1].isLineWhitespace()) end--
            if (start < end) blocks.add(ContentBlock.Paragraph(raw.substring(start, end), start))
            lineStart = if (next + 1 < raw.length && raw[next] == '\r' && raw[next + 1] == '\n') {
                next + 2
            } else {
                next + 1
            }
        }

        val last = blocks.lastOrNull() as? ContentBlock.Paragraph
        if (last != null && dropTrailingLine != null &&
            last.text.withoutWhitespace() == dropTrailingLine.withoutWhitespace()
        ) {
            blocks.removeAt(blocks.lastIndex)
        }

        val first = blocks.firstOrNull() as? ContentBlock.Paragraph
        if (first != null && first.text.withoutWhitespace() == chapterTitle.withoutWhitespace()) {
            blocks[0] = ContentBlock.Title(first.text, first.rawStart)
        } else {
            blocks.add(0, ContentBlock.Title(chapterTitle, 0))
        }
        return blocks
    }

    fun fromEpub(
        blocks: List<ParagraphBlock>,
        chapterTitle: String,
        imageSize: (zipPath: String) -> Pair<Int, Int>?,
    ): List<ContentBlock> = buildList {
        val firstTextOrTitle = blocks.firstOrNull { it is ParagraphBlock.Text || it is ParagraphBlock.Title }
        if (firstTextOrTitle !is ParagraphBlock.Title) add(ContentBlock.Title(chapterTitle, 0))

        var rawStart = 0
        for (block in blocks) {
            when (block) {
                is ParagraphBlock.Title -> {
                    add(ContentBlock.Title(block.text, rawStart))
                    rawStart += block.text.length + 1
                }
                is ParagraphBlock.Text -> {
                    add(ContentBlock.Paragraph(block.text, rawStart))
                    rawStart += block.text.length + 1
                }
                is ParagraphBlock.Image -> {
                    val size = imageSize(block.zipPath)
                    if (size != null) add(ContentBlock.Image(block.zipPath, size.first, size.second, rawStart))
                    rawStart += 2
                }
            }
        }
    }

    private fun Char.isLineWhitespace(): Boolean = isWhitespace() || this == '\u3000' || this == '\u00A0'

    private fun String.withoutWhitespace(): String = filterNot { it.isLineWhitespace() }
}
