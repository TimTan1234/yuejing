package com.yuejing.reader.core.readerengine

data class SearchHit(val chapterIndex: Int, val rawStart: Int, val rawEnd: Int, val snippet: String, val matchStartInSnippet: Int)

/** 在本章内容块中查找 query，不区分大小写。命中词跨块时不计入。上下文各取 contextChars 字。 */
fun findMatches(chapterIndex: Int, blocks: List<ContentBlock>, query: String, contextChars: Int = 20): List<SearchHit> {
    if (query.isEmpty()) return emptyList()
    val context = contextChars.coerceAtLeast(0)
    return buildList {
        for (block in blocks) {
            val text = block.displayText ?: continue
            var from = 0
            val lastStart = text.length - query.length
            while (from <= lastStart) {
                val match = text.indexOf(query, startIndex = from, ignoreCase = true)
                if (match < 0) break
                val end = match + query.length
                val snippetStart = text.contextEdge(match, context, forward = false)
                val snippetEnd = text.contextEdge(end, context, forward = true)
                add(SearchHit(
                    chapterIndex = chapterIndex,
                    rawStart = block.rawStart + match,
                    rawEnd = block.rawStart + end,
                    snippet = text.substring(snippetStart, snippetEnd),
                    matchStartInSnippet = match - snippetStart,
                ))
                from = match + Character.charCount(text.codePointAt(match))
            }
        }
    }
}

internal val ContentBlock.displayText: String?
    get() = when (this) {
        is ContentBlock.Title -> text
        is ContentBlock.Paragraph -> text
        is ContentBlock.Image -> null
    }

private fun String.contextEdge(offset: Int, count: Int, forward: Boolean): Int {
    var edge = offset
    var remaining = count
    while (remaining > 0 && if (forward) edge < length else edge > 0) {
        edge += if (forward) Character.charCount(codePointAt(edge)) else -Character.charCount(codePointBefore(edge))
        remaining--
    }
    return edge
}
