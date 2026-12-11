package com.yuejing.reader.core.data.backup

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class NotesMarkdownTest {
    @Test
    fun rendersTheContractExampleVerbatim() {
        val actual = NotesMarkdown.render(bookFixture, listOf(highlightFixture), listOf(bookmarkFixture), exportTime, zone)
        assertEquals(
            """
            # 时间停止只是考古学技能的一部分

            作者：迷路的太阳帆 · 导出于 2026-12-11 10:30

            ## 第5章 大地惊雷

            > 但仅仅半分钟过去

            这里是想法正文。

            *2026-12-11 10:49 · 黄*

            ## 书签

            - 第5章 大地惊雷 · 2026-12-11 10:50
              > 摘录前 40 字……
            """.trimIndent() + "\n",
            actual,
        )
    }

    @Test
    fun preservesMultilineQuotesAndOmitsMissingNotes() {
        val highlight = highlightFixture.copy(selectedText = "第一行\r\n第二行\n第三行", noteContent = null, colorHex = "#123AbC")
        val actual = NotesMarkdown.render(bookFixture, listOf(highlight), emptyList(), exportTime, zone)
        assertEquals(
            """
            # 时间停止只是考古学技能的一部分

            作者：迷路的太阳帆 · 导出于 2026-12-11 10:30

            ## 第5章 大地惊雷

            > 第一行
            > 第二行
            > 第三行

            *2026-12-11 10:49 · #123AbC*
            """.trimIndent() + "\n",
            actual,
        )
    }

    @Test
    fun sortsHighlightsAndBookmarksAndSkipsSoftDeletedRows() {
        val laterChapter = highlightFixture.copy(chapterIndex = 8, chapterTitle = "第八章", selectedText = "第三条")
        val second = highlightFixture.copy(startOffset = 10, selectedText = "第二条")
        val first = highlightFixture.copy(startOffset = 1, selectedText = "第一条")
        val lateBookmark = bookmarkFixture.copy(charOffset = 12, excerpt = "后面的书签")
        val earlyBookmark = bookmarkFixture.copy(charOffset = 3, excerpt = "前面的书签")
        val rendered = NotesMarkdown.render(
            bookFixture,
            listOf(second, laterChapter, first, first.copy(isDeleted = true, selectedText = "已删除")),
            listOf(lateBookmark, earlyBookmark, earlyBookmark.copy(isDeleted = true, excerpt = "已删除")),
            exportTime, zone,
        )
        assertEquals(
            listOf("> 第一条", "> 第二条", "> 第三条", "  > 前面的书签", "  > 后面的书签"),
            rendered.lineSequence().filter { it.trimStart().startsWith("> ") }.toList(),
        )
    }

    @Test
    fun joinsBooksInInputOrderWithOneMarkdownRule() {
        val book2 = bookFixture.copy(title = "另一本书")
        val entries = listOf<Triple<BookDto, List<HighlightNoteDto>, List<BookmarkDto>>>(
            Triple(bookFixture, listOf(highlightFixture), emptyList()),
            Triple(book2, emptyList(), listOf(bookmarkFixture)),
        )
        assertEquals(
            NotesMarkdown.render(bookFixture, listOf(highlightFixture), emptyList(), exportTime, zone) +
                "\n---\n\n" + NotesMarkdown.render(book2, emptyList(), listOf(bookmarkFixture), exportTime, zone),
            NotesMarkdown.renderAll(entries, exportTime, zone),
        )
    }
}

private val zone = ZoneId.of("Asia/Shanghai")
private val exportTime = time("2026-12-11T10:30")

private fun time(local: String): Long = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

internal val bookFixture = BookDto(
    id = "local-id", bookKey = "book-key", title = "时间停止只是考古学技能的一部分", author = "迷路的太阳帆",
    sourceType = "LOCAL_TXT", totalChapters = 20, tocRegex = null, readStatus = "UNREAD", groupId = null,
    isPinned = false, pinnedAt = null, lastReadAt = null, addedAt = 0, updatedAt = 0, isDeleted = false,
)
internal val highlightFixture = HighlightNoteDto(
    id = "highlight", bookKey = bookFixture.bookKey, chapterIndex = 4, startOffset = 2, endOffset = 11,
    globalStartOffset = null, globalEndOffset = null, chapterTitle = "第5章 大地惊雷",
    selectedText = "但仅仅半分钟过去", noteContent = "这里是想法正文。", colorHex = "#F2C14E",
    createdAt = time("2026-12-11T10:49"), updatedAt = time("2026-12-11T11:00"), isDeleted = false,
)
internal val bookmarkFixture = BookmarkDto(
    id = "bookmark", bookKey = bookFixture.bookKey, chapterIndex = 4, charOffset = 12, globalCharOffset = null,
    chapterTitle = "第5章 大地惊雷", excerpt = "摘录前 40 字……",
    createdAt = time("2026-12-11T10:50"), updatedAt = time("2026-12-11T11:01"), isDeleted = false,
)
