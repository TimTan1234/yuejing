package com.yuejing.reader.core.readerengine

class ChapterTypesetter(
    private val spec: TypesetSpec,
    private val body: GlyphMeasurer,
    private val title: GlyphMeasurer,
) {
    fun layout(chapterIndex: Int, blocks: List<ContentBlock>, cover: VolumeCover?): ChapterLayout {
        val pages = ChapterPages(spec, cover)
        var advances = FloatArray(0)
        var previousWasTitle = false
        for (block in blocks) {
            val gap = if (previousWasTitle) spec.titleGapAfterPx else spec.paragraphSpacingPx
            when (block) {
                is ContentBlock.Image -> {
                    if (block.widthPx <= 0 || block.heightPx <= 0) continue
                    pages.addImage(block, gap)
                }
                is ContentBlock.Title, is ContentBlock.Paragraph -> {
                    val isTitle = block is ContentBlock.Title
                    val text = when (block) {
                        is ContentBlock.Title -> block.text
                        is ContentBlock.Paragraph -> block.text
                        else -> error("Expected a text block")
                    }
                    if (text.isEmpty() && !isTitle) continue
                    if (advances.size < text.length) advances = FloatArray(text.length)
                    val measurer = if (isTitle) title else body
                    measurer.advances(text, advances)
                    val height = if (isTitle) spec.titleLineHeightPx else spec.lineHeightPx
                    val spacing = if (isTitle) 0f else spec.letterSpacingPx
                    val breaks = breakBoundaries(text, advances, spacing)
                    var start = 0
                    do {
                        val firstLine = start == 0
                        val indent = if (!isTitle && firstLine && spec.firstLineIndent) 2f * spec.bodyFontPx else 0f
                        val end = lineEnd(text, start, advances, spacing, indent, breaks)
                        val x = positions(text, start, end, advances, spacing, indent, !isTitle && spec.justify)
                        val top = pages.place(height, if (firstLine) gap else 0f, block.rawStart + start)
                        pages.addLine(Line(text, start, end, x, top, height, isTitle, block.rawStart + start))
                        start = end
                    } while (start < text.length)
                }
            }
            previousWasTitle = block is ContentBlock.Title
        }
        return ChapterLayout(chapterIndex, pages.finish())
    }

    private fun breakBoundaries(text: String, advances: FloatArray, spacing: Float): BooleanArray {
        val allowed = BooleanArray(text.length + 1)
        allowed[0] = true
        var start = 0
        while (start < text.length) {
            val char = text[start]
            var end = text.nextGlyph(start)
            if (char.isLatinWordChar()) {
                var width = advances[start].toDouble() + spacing
                while (end < text.length && text[end].isLatinWordChar()) {
                    width += advances[end].toDouble() + spacing
                    end++
                }
                if (width > spec.contentWidth) {
                    for (index in start + 1 until end) allowed[index] = true
                }
            } else if ((char == '…' || char == '—') && end < text.length && text[end] == char) {
                end++
            }
            allowed[end] = true
            start = end
        }
        return allowed
    }

    private fun lineEnd(
        text: String,
        start: Int,
        advances: FloatArray,
        spacing: Float,
        indent: Float,
        breaks: BooleanArray,
    ): Int {
        var end = start
        var lastFit = start
        var width = indent.toDouble()
        while (end < text.length) {
            width += advances[end].toDouble() + spacing
            end = text.nextGlyph(end)
            if (width > spec.contentWidth) break
            if (breaks[end]) lastFit = end
        }
        if (lastFit == text.length) return lastFit
        if (lastFit == start) {
            // Even a glyph or indivisible token wider than the available line must make progress.
            while (!breaks[end]) end++
            return end
        }

        var adjusted = lastFit
        while (adjusted > start) {
            if (breaks[adjusted] && text[adjusted] !in FORBIDDEN_LINE_START &&
                text[adjusted - 1] !in FORBIDDEN_LINE_END
            ) {
                return adjusted
            }
            adjusted--
        }
        // On a very narrow line, both punctuation constraints cannot always be satisfied.
        return lastFit
    }

    private fun positions(
        text: String,
        start: Int,
        end: Int,
        advances: FloatArray,
        spacing: Float,
        indent: Float,
        justify: Boolean,
    ): FloatArray {
        var extraPerGap = 0.0
        if (justify && end < text.length) {
            var naturalWidth = indent.toDouble()
            var gaps = 0
            var index = start
            while (index < end) {
                val next = text.nextGlyph(index)
                naturalWidth += advances[index].toDouble() + spacing
                if (next < end && stretchesBetween(text[index], text[next])) gaps++
                index = next
            }
            val extra = spec.contentWidth - naturalWidth
            if (gaps > 0 && extra > 0 && extra < 2.5 * spec.bodyFontPx) extraPerGap = extra / gaps
        }

        val x = FloatArray(end - start)
        var left = indent.toDouble()
        var index = start
        while (index < end) {
            val next = text.nextGlyph(index)
            x[index - start] = left.toFloat()
            // A surrogate pair occupies one glyph position but two raw UTF-16 offsets.
            if (next - index == 2) x[index - start + 1] = left.toFloat()
            left += advances[index].toDouble() + spacing
            if (extraPerGap != 0.0 && next < end && stretchesBetween(text[index], text[next])) left += extraPerGap
            index = next
        }
        return x
    }

    private fun stretchesBetween(left: Char, right: Char): Boolean =
        !left.isLatinWordChar() || !right.isLatinWordChar()

    private fun Char.isLatinWordChar(): Boolean = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

    private fun String.nextGlyph(index: Int): Int =
        if (this[index].isHighSurrogate() && index + 1 < length && this[index + 1].isLowSurrogate()) {
            index + 2
        } else {
            index + 1
        }

    private companion object {
        const val FORBIDDEN_LINE_START = "，。！？；：、”’）】》」』·,.!?;:)]}"
        const val FORBIDDEN_LINE_END = "“‘（【《「『([{"
    }
}

private class ChapterPages(private val spec: TypesetSpec, cover: VolumeCover?) {
    private val pages = ArrayList<Page>().apply { if (cover != null) add(Page.Cover(cover)) }
    private var lines = ArrayList<Line>()
    private var images = ArrayList<PlacedImage>()
    private var pageStart = 0
    private var bottom = 0f
    private val hasContent: Boolean get() = lines.isNotEmpty() || images.isNotEmpty()

    fun place(height: Float, gap: Float, rawStart: Int): Float {
        var top = if (hasContent) bottom + gap else 0f
        if (hasContent && top + height > spec.contentHeight) {
            flush()
            top = 0f
        }
        if (!hasContent) pageStart = rawStart
        bottom = top + height
        return top
    }

    fun addLine(line: Line) {
        lines.add(line)
    }

    fun addImage(image: ContentBlock.Image, gap: Float) {
        val scale = minOf(1.0, spec.contentWidth.toDouble() / image.widthPx, spec.contentHeight.toDouble() / image.heightPx)
        val width = (image.widthPx * scale).toFloat()
        val height = (image.heightPx * scale).toFloat()
        val top = place(height, gap, image.rawStart)
        images.add(PlacedImage(image.zipPath, (spec.contentWidth - width) / 2f, top, width, height, image.rawStart))
    }

    fun finish(): List<Page> {
        if (hasContent || pages.none { it is Page.Content }) flush()
        return pages
    }

    private fun flush() {
        pages.add(Page.Content(lines, images, pageStart))
        lines = ArrayList()
        images = ArrayList()
        bottom = 0f
    }
}
