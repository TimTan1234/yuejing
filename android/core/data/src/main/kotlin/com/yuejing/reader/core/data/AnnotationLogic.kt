package com.yuejing.reader.core.data

/** Existing bookmarks whose offset lies in the page range [start, end) mean "toggle off". */
internal fun bookmarkOffsetInPage(offset: Int, pageStart: Int, pageEnd: Int): Boolean = offset in pageStart until pageEnd

/** Union of [start, end) with every overlapping old range (each given as start to end). */
internal fun mergeRanges(start: Int, end: Int, overlapping: List<Pair<Int, Int>>): Pair<Int, Int> =
    minOf(start, overlapping.minOfOrNull { it.first } ?: start) to maxOf(end, overlapping.maxOfOrNull { it.second } ?: end)

/** Half-open overlap test. Touching ranges do not overlap. */
internal fun rangesOverlap(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Boolean = aStart < bEnd && bStart < aEnd

/** New non-blank note wins; otherwise first non-blank old note; "" and null both mean none. */
internal fun mergedNote(new: String?, olds: List<String?>): String? =
    new?.takeIf { it.isNotBlank() } ?: olds.firstOrNull { !it.isNullOrBlank() }

/** Chapter scan order: startChapter..end, then 0 until startChapter. */
internal fun searchOrder(total: Int, startChapter: Int): List<Int> {
    val start = startChapter.coerceIn(0, maxOf(total - 1, 0))
    return (start until total) + (0 until start)
}
