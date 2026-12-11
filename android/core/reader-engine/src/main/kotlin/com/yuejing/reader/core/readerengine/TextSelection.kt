package com.yuejing.reader.core.readerengine

/** 命中：返回 (x, y) 处字符的原始偏移；坐标相对内容区左上角（滚动模式下由调用方换算）。行外或空白处返回 null。 */
fun Page.Content.hitTest(x: Float, y: Float): Int? {
    if (!x.isFinite() || !y.isFinite()) return null
    val line = lineAt(y) ?: return null
    if (line.x.isEmpty() || x < line.x[0] || x >= line.rightEdge) return null

    // Find the last origin at or to the left of x. Surrogate halves share an origin.
    var low = 0
    var high = line.x.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (line.x[mid] <= x) low = mid + 1 else high = mid
    }
    var index = line.glyphStart(low - 1)
    val next = line.nextGlyph(index)
    if (next < line.x.size && line.justificationGap > 0f &&
        stretchesBetween(line.text[line.start + index], line.text[line.start + next]) &&
        x >= line.x[next] - line.justificationGap / 2f
    ) {
        index = next
    }
    return if (line.text[line.start + index].isWhitespace()) null else line.rawStart + index
}

/** 以 rawOffset 为中心的短句选区 [start, end)，规则见 §0。blocks 为本章内容块。 */
fun shortPhraseRange(blocks: List<ContentBlock>, rawOffset: Int, maxLength: Int = 40): IntRange? {
    if (maxLength <= 0) return null
    // A synthetic chapter heading can share offsets with its first paragraph.
    val block = blocks.firstOrNull { it is ContentBlock.Paragraph && it.containsOffset(rawOffset) }
        ?: blocks.firstOrNull { it is ContentBlock.Title && it.containsOffset(rawOffset) }
        ?: return null
    val text = block.displayText ?: return null
    val center = text.codePointStart(rawOffset - block.rawStart)
    if (text[center] in PHRASE_BREAKS) return null

    var start = center
    var length = 0
    while (length < maxLength / 2 && start > 0 && text[start - 1] !in PHRASE_BREAKS) {
        start = text.offsetByCodePoints(start, -1)
        length++
    }

    var end = center
    while (length < maxLength && end < text.length && text[end] !in PHRASE_BREAKS) {
        end += Character.charCount(text.codePointAt(end))
        length++
    }
    // If the right edge truncated the window, use any remaining room to the left.
    while (length < maxLength && start > 0 && text[start - 1] !in PHRASE_BREAKS) {
        start = text.offsetByCodePoints(start, -1)
        length++
    }
    return (block.rawStart + start) until (block.rawStart + end)
}

class SelectionRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * 选区 [rawStart, rawEnd) 在本页的矩形，每行一个，坐标相对内容区。
 * 纵向覆盖整行 [line.top, line.top + line.height)；绘制方按字体 ascent、descent 收窄。
 */
fun Page.Content.selectionRects(rawStart: Int, rawEnd: Int): List<SelectionRect> {
    if (rawEnd <= rawStart) return emptyList()
    return buildList {
        for (line in lines) {
            val start = maxOf(rawStart, line.rawStart)
            val end = minOf(rawEnd, line.rawStart + line.x.size)
            if (start >= end) continue
            val left = line.x[line.glyphStart(start - line.rawStart)]
            val afterLast = line.nextGlyph(line.glyphStart(end - line.rawStart - 1))
            val right = if (afterLast < line.x.size) line.x[afterLast] else line.rightEdge
            add(SelectionRect(left, line.top, right, line.top + line.height))
        }
    }
}

/** 某原始偏移字符的左右边界与所在行，供手柄定位。不在本页时返回 null。 */
fun Page.Content.caretOf(rawOffset: Int): Caret? {
    var heading: Line? = null
    for (line in lines) {
        if (rawOffset < line.rawStart || rawOffset >= line.rawStart + line.x.size) continue
        if (!line.isTitle) return line.leadingCaret(rawOffset)
        if (heading == null) heading = line
    }
    return heading?.leadingCaret(rawOffset)
}

class Caret(val x: Float, val lineTop: Float, val lineBottom: Float)

private fun Page.Content.lineAt(y: Float): Line? {
    var low = 0
    var high = lines.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (lines[mid].top <= y) low = mid + 1 else high = mid
    }
    return lines.getOrNull(low - 1)?.takeIf { y < it.top + it.height }
}

private fun Line.leadingCaret(rawOffset: Int): Caret =
    Caret(x[glyphStart(rawOffset - rawStart)], top, top + height)

private fun Line.glyphStart(index: Int): Int = text.codePointStart(start + index) - start

private fun Line.nextGlyph(index: Int): Int = index + Character.charCount(text.codePointAt(start + index))

private val Line.rightEdge: Float
    get() {
        val last = glyphStart(x.lastIndex)
        // Existing callers can still construct a Line from origins alone.
        val advance = when {
            !lastGlyphAdvance.isNaN() -> lastGlyphAdvance
            last > 0 -> x[last] - x[glyphStart(last - 1)]
            else -> height
        }
        return x[last] + advance.coerceAtLeast(0f)
    }

private fun ContentBlock.containsOffset(rawOffset: Int): Boolean =
    rawOffset >= rawStart && rawOffset - rawStart < (displayText?.length ?: 0)

private fun String.codePointStart(index: Int): Int =
    if (index > 0 && this[index].isLowSurrogate() && this[index - 1].isHighSurrogate()) index - 1 else index

private const val PHRASE_BREAKS = "，。！？；：、…—“”‘’（）【】《》「」\r\n"
