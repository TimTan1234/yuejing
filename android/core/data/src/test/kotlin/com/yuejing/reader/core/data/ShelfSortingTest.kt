package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfGroup
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.SourceType
import kotlin.test.Test
import kotlin.test.assertEquals

class ShelfSortingTest {
    @Test
    fun pinnedBooksAndGroupsSortByPinTimeThenId() {
        val unpinned = book("recent", addedAt = 500)
        val older = book("older", pinned = true, pinnedAt = 10)
        val tied = book("a", pinned = true, pinnedAt = 20)
        val missingTime = book("missing", pinned = true)
        val group = group("g", emptyList(), pinned = true, pinnedAt = 20)

        assertEquals(
            listOf(tied, group, older, missingTime, unpinned),
            sortShelf(listOf(unpinned, older, group, missingTime, tied), ShelfSortOrder.ADDED),
        )
    }

    @Test
    fun recentReadFallsBackToAddedTimeAndAddedTiesSortById() {
        val addedFirst = book("z", addedAt = 30)
        val addedTie = book("a", addedAt = 30)
        val readLast = book("b", addedAt = 10, lastReadAt = 50)
        val readBeforeOtherAdds = book("c", addedAt = 15, lastReadAt = 20)
        val items = listOf(addedFirst, readBeforeOtherAdds, addedTie, readLast)

        assertEquals(
            listOf(readLast, addedTie, addedFirst, readBeforeOtherAdds),
            sortShelf(items, ShelfSortOrder.RECENT_READ),
        )
        assertEquals(
            listOf(addedTie, addedFirst, readBeforeOtherAdds, readLast),
            sortShelf(items, ShelfSortOrder.ADDED),
        )
    }

    @Test
    fun titlesSortInPinyinOrder() {
        val zhang = book("1", title = "张")
        val bai = book("2", title = "白")
        val a = book("3", title = "阿")
        assertEquals(listOf(a, bai, zhang), sortShelf(listOf(zhang, a, bai), ShelfSortOrder.TITLE))
    }

    @Test
    fun groupUsesTheFirstBookAfterSortingAndKeepsMemberOrder() {
        val oldest = book("oldest", addedAt = 10)
        val newest = book("newest", addedAt = 90)
        val standalone = book("middle", addedAt = 50)
        val group = group("g", listOf(oldest, newest))

        assertEquals(
            listOf(group.copy(books = listOf(newest, oldest)), standalone),
            sortShelf(listOf(standalone, group), ShelfSortOrder.ADDED),
        )
    }

    @Test
    fun memberPinsSortWithinGroupWithoutPinningTheGroup() {
        val pinnedOld = book("pinned-old", addedAt = 10, pinned = true, pinnedAt = 1)
        val pinnedNew = book("pinned-new", addedAt = 20, pinned = true, pinnedAt = 2)
        val unpinnedNew = book("unpinned-new", addedAt = 90)
        val standalone = book("standalone", addedAt = 50)
        val group = group("g", listOf(unpinnedNew, pinnedOld, pinnedNew))

        assertEquals(
            listOf(standalone, group.copy(books = listOf(pinnedNew, pinnedOld, unpinnedNew))),
            sortShelf(listOf(group, standalone), ShelfSortOrder.ADDED),
        )
    }

    @Test
    fun searchFlattensGroupsMatchesTitleOrAuthorAndIgnoresCase() {
        val zhang = book("z", title = "张", author = "NOVEL")
        val bai = book("b", title = "白", author = "a novelist")
        val novel = book("n", title = "Novel Stories")
        val other = book("x", title = "无关")
        val group = group("g", listOf(zhang, bai, other))

        val results = searchShelf(listOf(group, novel), " nOvEl ")
        assertEquals(setOf(zhang, bai, novel), results.toSet())
        assertEquals(listOf(bai, zhang), searchShelf(listOf(group), "novel"))
        assertEquals(emptyList(), searchShelf(listOf(group, novel), " \t "))
    }

    private fun book(
        id: String,
        title: String = id,
        author: String = "",
        addedAt: Long = 0,
        lastReadAt: Long? = null,
        pinned: Boolean = false,
        pinnedAt: Long? = null,
    ) = ShelfItem.BookItem(
        book = Book(
            id = id,
            bookKey = id,
            title = title,
            author = author,
            sourceType = SourceType.LOCAL_TXT,
            totalChapters = 0,
            tocRegex = null,
            readStatus = ReadStatus.UNREAD,
            groupId = null,
            isPinned = pinned,
            pinnedAt = pinnedAt,
            lastReadAt = lastReadAt,
            addedAt = addedAt,
            updatedAt = addedAt,
            isDeleted = false,
        ),
        coverPath = null,
        progressPercent = null,
    )

    private fun group(
        id: String,
        books: List<ShelfItem.BookItem>,
        pinned: Boolean = false,
        pinnedAt: Long? = null,
    ) = ShelfItem.GroupItem(
        group = ShelfGroup(
            id = id,
            name = id,
            sortOrder = 0,
            updatedAt = 0,
            isDeleted = false,
            isPinned = pinned,
            pinnedAt = pinnedAt,
        ),
        books = books,
    )
}
