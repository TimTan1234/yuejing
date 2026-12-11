package com.yuejing.reader.core.data.backup

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object NotesMarkdown {
    fun render(
        book: BookDto,
        highlights: List<HighlightNoteDto>,
        bookmarks: List<BookmarkDto>,
        exportedAt: Long,
        zone: ZoneId,
    ): String = buildString {
        val dates = timestampFormat.withZone(zone)
        append("# ").appendLine(book.title)
        appendLine()
        append("作者：").append(book.author).append(" · 导出于 ").appendLine(dates.formatMillis(exportedAt))

        val sortedHighlights = highlights.filterNot { it.isDeleted }
            .sortedWith(compareBy(HighlightNoteDto::chapterIndex, HighlightNoteDto::startOffset))
        var currentChapter: Int? = null
        for (highlight in sortedHighlights) {
            if (highlight.chapterIndex != currentChapter) {
                appendLine()
                append("## ").appendLine(highlight.chapterTitle)
                currentChapter = highlight.chapterIndex
            }
            appendLine()
            appendQuote(highlight.selectedText, "> ")
            if (!highlight.noteContent.isNullOrBlank()) {
                appendLine()
                appendLine(highlight.noteContent)
            }
            appendLine()
            append('*')
            append(dates.formatMillis(highlight.createdAt)).append(" · ").append(colorName(highlight.colorHex))
            appendLine("*")
        }

        val sortedBookmarks = bookmarks.filterNot { it.isDeleted }
            .sortedWith(compareBy(BookmarkDto::chapterIndex, BookmarkDto::charOffset))
        if (sortedBookmarks.isNotEmpty()) {
            appendLine()
            appendLine("## 书签")
            appendLine()
            for (bookmark in sortedBookmarks) {
                append("- ").append(bookmark.chapterTitle).append(" · ").appendLine(dates.formatMillis(bookmark.createdAt))
                appendQuote(bookmark.excerpt, "  > ")
            }
        }
    }

    fun renderAll(
        entries: List<Triple<BookDto, List<HighlightNoteDto>, List<BookmarkDto>>>,
        exportedAt: Long,
        zone: ZoneId,
    ): String = buildString {
        entries.forEachIndexed { index, (book, highlights, bookmarks) ->
            if (index > 0) append("\n---\n\n")
            append(render(book, highlights, bookmarks, exportedAt, zone))
        }
    }

    private fun StringBuilder.appendQuote(text: String, prefix: String) {
        for (line in text.lineSequence()) append(prefix).appendLine(line)
    }

    private fun DateTimeFormatter.formatMillis(epochMillis: Long): String = format(Instant.ofEpochMilli(epochMillis))

    private fun colorName(colorHex: String): String = when (colorHex.uppercase(Locale.ROOT)) {
        "#F2C14E" -> "黄"
        "#E5534B" -> "红"
        "#57B47E" -> "绿"
        "#4A90E2" -> "蓝"
        else -> colorHex
    }

    private val timestampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
}
