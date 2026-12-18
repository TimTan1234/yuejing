package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.data.InsightBook
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookDetailProgressStateTest {
    @Test
    fun localEditorRequiresAnActualChangeAndAllowsClearingTheAuthor() {
        val online = detail().book
        assertFalse(LocalBookEdit(online).canSave("改名", ""))
        for (type in listOf(SourceType.LOCAL_TXT, SourceType.LOCAL_EPUB)) {
            val editor = LocalBookEdit(online.copy(sourceType = type))
            assertFalse(editor.canSave("   ", "作者"))
            assertFalse(editor.canSave(" 测试作品 ", "作者 "))
            assertTrue(editor.canSave("测试作品", ""))
            assertTrue(editor.canSave("新书名", "作者"))
            assertFalse(editor.copy(saving = true).canSave("新书名", "作者"))
        }
    }

    @Test
    fun renamingOrCorrectingAnAuthorDropsStaleRankedAndDiscoveryData() {
        val book = detail().book.copy(sourceType = SourceType.LOCAL_TXT)
        val shelf = detail().copy(book = book)
        val ranked = RankedBook("1", book.title, book.author, "", "旧简介", "旧封面", "", 1)
        val state = BookDetailUiState(
            shelfDetail = shelf,
            rankedDetail = RankedBookDetail(ranked, "榜单"),
            work = InsightBook("other", "", "1", "", book.title, book.author),
            comments = ReaderCommentsState.Loading,
        )
        assertEquals(state.rankedDetail, state.withShelfDetail(shelf.copy(coverPath = "封面")).rankedDetail)
        assertEquals(state.rankedDetail, state.withShelfDetail(shelf.copy(platformKey = ranked.compositeId)).rankedDetail)
        assertNull(state.withShelfDetail(shelf.copy(platformKey = "jjwxc:2")).rankedDetail)
        for (edit in listOf(book.copy(title = "新书名"), book.copy(author = "新作者"))) {
            val changed = state.withShelfDetail(shelf.copy(book = edit))
            assertNull(changed.rankedDetail)
            assertNull(changed.work)
            assertEquals(ReaderCommentsState.Collapsed, changed.comments)
            assertEquals(edit, changed.shelfDetail?.book)
        }
    }


    @Test
    fun chapterProgressRemovesCompletedChaptersAndRequiresPosition() {
        assertEquals(43, com.yuejing.reader.core.model.chapterPercent(34.3f, 3, 10))
        assertEquals(null, com.yuejing.reader.core.model.chapterPercent(34.3f, null, 10))
    }

    private fun detail(
        readStatus: ReadStatus = ReadStatus.UNREAD,
        lastReadAt: Long? = null,
        hasReadingProgress: Boolean = false,
        progressPercent: Float? = null,
        progressChapterTitle: String? = null,
        progressChapterIndex: Int? = null,
    ) = ShelfBookDetail(
        book = Book(
            id = "b1",
            bookKey = "k1",
            title = "测试作品",
            author = "作者",
            sourceType = SourceType.BOOK_SOURCE,
            readStatus = readStatus,
            isPinned = false,
            pinnedAt = null,
            groupId = null,
            addedAt = 1L,
            lastReadAt = lastReadAt,
            totalChapters = 100,
            tocRegex = null,
            updatedAt = 1L,
            isDeleted = false,
        ),
        coverPath = null,
        coverUrl = null,
        intro = null,
        kind = "仙侠",
        sourceName = "测试书源",
        chapterCount = 100,
        lastChapterTitle = "第100章",
        fileSize = null,
        hasReadingProgress = hasReadingProgress,
        progressPercent = progressPercent,
        progressChapterTitle = progressChapterTitle,
        progressChapterIndex = progressChapterIndex,
        newChapterCount = 0,
    )

    @Test
    fun unreadWhenNoProgressAndNeverOpened() {
        val d = detail(readStatus = ReadStatus.UNREAD, lastReadAt = null, hasReadingProgress = false, progressPercent = null)
        assertEquals(BookReadingProgressState.UNREAD, d.readingProgressState())
    }

    @Test
    fun openedNoProgressWhenLastReadAtExistsWithoutReadingProgressRow() {
        val d = detail(readStatus = ReadStatus.READING, lastReadAt = 1_700_000_000L, hasReadingProgress = false, progressPercent = null)
        assertEquals(BookReadingProgressState.OPENED_NO_PROGRESS, d.readingProgressState())
    }

    @Test
    fun zeroPercentWhenRealReadingProgressRowIsZero() {
        val d = detail(
            readStatus = ReadStatus.READING,
            lastReadAt = 1_700_000_000L,
            hasReadingProgress = true,
            progressPercent = 0f,
            progressChapterTitle = "第一章",
            progressChapterIndex = 0,
        )
        assertEquals(BookReadingProgressState.ZERO_PERCENT, d.readingProgressState())
    }

    @Test
    fun inProgressWhenRealReadingProgressBetweenZeroAndHundred() {
        val d = detail(
            readStatus = ReadStatus.READING,
            lastReadAt = 1_700_000_000L,
            hasReadingProgress = true,
            progressPercent = 42.5f,
            progressChapterTitle = "第四十三章",
            progressChapterIndex = 42,
        )
        assertEquals(BookReadingProgressState.IN_PROGRESS, d.readingProgressState())
    }

    @Test
    fun finishedWhenReadStatusIsFinishedOrPercentIsHundred() {
        val byStatus = detail(readStatus = ReadStatus.FINISHED, hasReadingProgress = false, progressPercent = null)
        assertEquals(BookReadingProgressState.FINISHED, byStatus.readingProgressState())

        val byPercent = detail(readStatus = ReadStatus.READING, hasReadingProgress = true, progressPercent = 100f)
        assertEquals(BookReadingProgressState.FINISHED, byPercent.readingProgressState())
    }
}
