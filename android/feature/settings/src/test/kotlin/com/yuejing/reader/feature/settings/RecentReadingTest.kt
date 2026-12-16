package com.yuejing.reader.feature.settings

import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentReadingTest {
    @Test fun historyUsesReadTimeAndIgnoresPinnedOrderUnreadAndRemovedBooks() {
        val book = Book(
            id = "old", bookKey = "book", title = "渡口", author = "", sourceType = SourceType.LOCAL_TXT,
            totalChapters = 1, tocRegex = null, readStatus = ReadStatus.READING, groupId = null,
            isPinned = true, pinnedAt = 99, lastReadAt = 10, addedAt = 1, updatedAt = 99, isDeleted = false,
        )
        val books = listOf(
            book, book.copy(id = "unread", lastReadAt = null),
            book.copy(id = "removed", lastReadAt = 30, isDeleted = true),
            book.copy(id = "new", lastReadAt = 20, isPinned = false, pinnedAt = null),
        )
        assertEquals(listOf("new", "old"), recentReadBooks(books).map { it.id })
    }
}
