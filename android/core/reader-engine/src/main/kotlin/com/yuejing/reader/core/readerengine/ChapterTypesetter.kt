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
                    val halfEm = if (!isTitle && spec.punctuationCompression) 0.5f * spec.bodyFontPx else 0f
                    val breaks = breakBoundaries(text, advances, spacing)
                    val lastBodyChar = text.indexOfLast { !it.isTailPunctuation() }
                    var start = 0
                    do {
                        val firstLine = start == 0
                        val indent = if (!isTitle && firstLine && spec.firstLineIndent) 2f * spec.bodyFontPx else 0f
                        val fit = lineEnd(text, start, advances, spacing, indent, breaks, halfEm)
                        val end = when {
                            isTitle -> balanceTitle(text, start, fit, advances, breaks)
                            fit < text.length && fit > lastBodyChar -> {
                                // Reuse measured legal boundaries, including surrogate pairs and Latin words.
                                val borrow = (lastBodyChar downTo start + 1).firstOrNull {
                                    breaks[it] && permitsBreak(text, it) && !text[it].isTailPunctuation()
                                }
                                if (borrow != null && lineEnd(text, borrow, advances, spacing, 0f, breaks, halfEm) == text.length)
                                    borrow else fit
                            }
                            else -> avoidSingleTail(text, start, fit, breaks)
                        }
                        val top = pages.place(height, if (firstLine) gap else 0f, block.rawStart + start)
                        val line = makeLine(
                            text, start, end, advances, spacing, indent, isTitle, halfEm,
                            top, height, block.rawStart + start,
                        )
                        pages.addLine(line)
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
        halfEm: Float,
    ): Int {
        var end = start
        var lastFit = start
        var lastLegalFit = start
        var width = indent.toDouble()
        while (end < text.length) {
            if (halfEm > 0f && end > start) {
                width -= pairCompression(text, end - 1, end, advances, spacing, halfEm)
            }
            width += advances[end].toDouble() + spacing
            end = text.nextGlyph(end)
            if (width > spec.contentWidth) {
                // A narrow second mark can make the pair fit even when the first mark alone did not.
                if (halfEm > 0f && end < text.length) {
                    val reduction = pairCompression(text, end - 1, end, advances, spacing, halfEm)
                    if (reduction > 0.0 && width - reduction + (advances[end].toDouble() + spacing) <= spec.contentWidth) {
                        continue
                    }
                }
                break
            }
            if (breaks[end]) {
                lastFit = end
                if (halfEm > 0f && end < text.length && permitsBreak(text, end)) lastLegalFit = end
            }
        }
        if (lastFit == text.length) return lastFit
        if (lastFit == start) {
            // Even a glyph or indivisible token wider than the available line must make progress.
            while (!breaks[end]) end++
            return end
        }
        // Compressed prefixes can be narrower than earlier prefixes, so use only measured fits.
        if (halfEm > 0f) return if (lastLegalFit > start) lastLegalFit else lastFit

        var adjusted = lastFit
        while (adjusted > start) {
            if (breaks[adjusted] && permitsBreak(text, adjusted)) {
                return adjusted
            }
            adjusted--
        }
        // On a very narrow line, both punctuation constraints cannot always be satisfied.
        return lastFit
    }

    // Balance just the last two title lines. Earlier lines keep their normal width.
    private fun balanceTitle(
        text: String, start: Int, fit: Int, advances: FloatArray, breaks: BooleanArray,
    ): Int {
        if (fit == text.length || fit - start < 4) return fit
        var width = 0.0
        for (i in start until text.length) {
            width += advances[i]
            if (width > 2.0 * spec.contentWidth) return fit
        }
        var left = 0.0
        var best = fit
        var smallestDifference = Double.MAX_VALUE
        for (i in start + 1..fit) {
            left += advances[i - 1]
            if (width - left > spec.contentWidth || !breaks[i] || !permitsBreak(text, i)) continue
            if (text[i].isWhitespace()) continue
            val difference = kotlin.math.abs(2 * left - width)
            if (difference <= smallestDifference) {
                smallestDifference = difference
                best = i
            }
        }
        return best
    }

    // Borrow one ideograph only when justification has enough gaps to absorb its width.
    private fun avoidSingleTail(text: String, start: Int, fit: Int, breaks: BooleanArray): Int {
        if (!spec.justify || fit != text.lastIndex || fit - start < 10) return fit
        val candidate = fit - 1
        if (text[candidate] !in '㐀'..'鿿' || text[fit] !in '㐀'..'鿿') return fit
        if (!breaks[candidate] || !permitsBreak(text, candidate)) return fit
        var gaps = 0
        for (i in start + 1 until candidate) {
            if (!text[i].isLowSurrogate() && stretchesBetween(text[i - 1], text[i])) gaps++
        }
        return if (gaps >= 8) candidate else fit
    }

    private fun Char.isTailPunctuation() = isWhitespace() || this in FORBIDDEN_LINE_START ||
        this in "…—" || isFullWidthPunctuation()

    private fun permitsBreak(text: String, offset: Int): Boolean =
        text[offset] !in FORBIDDEN_LINE_START && text[offset - 1] !in FORBIDDEN_LINE_END

    private fun makeLine(
        text: String,
        start: Int,
        end: Int,
        advances: FloatArray,
        spacing: Float,
        indent: Float,
        isTitle: Boolean,
        halfEm: Float,
        top: Float,
        height: Float,
        rawStart: Int,
    ): Line {
        var extraPerGap = 0.0
        if (!isTitle && spec.justify && end < text.length) {
            var naturalWidth = indent.toDouble()
            var gaps = 0
            var index = start
            while (index < end) {
                val next = text.nextGlyph(index)
                naturalWidth += advances[index].toDouble() + spacing
                if (halfEm > 0f && next < end) naturalWidth -= pairCompression(text, index, next, advances, spacing, halfEm)
                if (next < end && stretchesBetween(text[index], text[next])) gaps++
                index = next
            }
            val extra = spec.contentWidth - naturalWidth
            if (gaps > 0 && extra > 0 && extra < 2.5 * spec.bodyFontPx) extraPerGap = extra / gaps
        }

        val x = FloatArray(end - start)
        var left = indent.toDouble()
        var index = start
        var lastGlyphAdvance = 0f
        while (index < end) {
            val next = text.nextGlyph(index)
            x[index - start] = left.toFloat()
            // A surrogate pair occupies one glyph position but two raw UTF-16 offsets.
            if (next - index == 2) x[index - start + 1] = left.toFloat()
            left += advances[index].toDouble() + spacing
            lastGlyphAdvance = advances[index]
            if (halfEm > 0f && next < end) left -= pairCompression(text, index, next, advances, spacing, halfEm)
            if (extraPerGap != 0.0 && next < end && stretchesBetween(text[index], text[next])) left += extraPerGap
            index = next
        }
        return Line(text, start, end, x, top, height, isTitle, rawStart).also {
            it.lastGlyphAdvance = lastGlyphAdvance
            it.justificationGap = extraPerGap.toFloat()
        }
    }

    private fun pairCompression(
        text: String,
        first: Int,
        second: Int,
        advances: FloatArray,
        spacing: Float,
        halfEm: Float,
    ): Double {
        if (!text[first].isFullWidthPunctuation() || !text[second].isFullWidthPunctuation()) return 0.0
        return minOf(halfEm.toDouble(), (advances[first].toDouble() + spacing).coerceAtLeast(0.0))
    }

    private fun Char.isFullWidthPunctuation(): Boolean {
        // …… and —— are drawn as continuous pairs; compressing them would break the line.
        if (this in "‘’“”·") return true
        if (this !in '\u3001'..'\u303F' && this !in '\uFF01'..'\uFF60') return false
        return when (category) {
            CharCategory.DASH_PUNCTUATION, CharCategory.START_PUNCTUATION, CharCategory.END_PUNCTUATION,
            CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
            CharCategory.CONNECTOR_PUNCTUATION, CharCategory.OTHER_PUNCTUATION -> true
            else -> false
        }
    }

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

internal fun stretchesBetween(left: Char, right: Char): Boolean =
    !(left == right && (left == '…' || left == '—')) &&
        (!left.isLatinWordChar() || !right.isLatinWordChar())

private fun Char.isLatinWordChar(): Boolean = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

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
