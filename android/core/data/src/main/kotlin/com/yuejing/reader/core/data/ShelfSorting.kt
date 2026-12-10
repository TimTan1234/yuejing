package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import java.text.Collator
import java.util.Locale

fun sortShelf(items: List<ShelfItem>, order: ShelfSortOrder): List<ShelfItem> {
    val bookOrder: Comparator<Book> = when (order) {
        ShelfSortOrder.RECENT_READ -> compareByDescending { it.lastReadAt ?: it.addedAt }
        ShelfSortOrder.ADDED -> compareByDescending { it.addedAt }
        ShelfSortOrder.TITLE -> titleOrder()
    }

    val itemOrder = compareByDescending<ShelfItem> { it.isPinned }
        .thenComparator { left, right ->
            if (left.isPinned) {
                compareValues(right.pinnedAt, left.pinnedAt)
            } else {
                val leftBook = left.firstBook
                val rightBook = right.firstBook
                when {
                    leftBook == null -> if (rightBook == null) 0 else 1
                    rightBook == null -> -1
                    else -> bookOrder.compare(leftBook, rightBook)
                }
            }
        }
        .thenBy { it.id }

    return items.map { item ->
        when (item) {
            is ShelfItem.BookItem -> item
            is ShelfItem.GroupItem -> item.copy(books = item.books.sortedWith(itemOrder))
        }
    }.sortedWith(itemOrder)
}

fun searchShelf(items: List<ShelfItem>, query: String): List<ShelfItem.BookItem> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return emptyList()

    val bookOrder = titleOrder().thenBy { it.id }
    return items.asSequence()
        .flatMap { item ->
            when (item) {
                is ShelfItem.BookItem -> sequenceOf(item)
                is ShelfItem.GroupItem -> item.books.asSequence()
            }
        }
        .filter { (book) ->
            book.title.contains(keyword, ignoreCase = true) || book.author.contains(keyword, ignoreCase = true)
        }
        .sortedWith { left, right -> bookOrder.compare(left.book, right.book) }
        .toList()
}

private fun titleOrder(): Comparator<Book> =
    compareBy(Collator.getInstance(Locale.CHINA)) { it.title }

private val ShelfItem.id: String
    get() = when (this) {
        is ShelfItem.BookItem -> book.id
        is ShelfItem.GroupItem -> group.id
    }

private val ShelfItem.isPinned: Boolean
    get() = when (this) {
        is ShelfItem.BookItem -> book.isPinned
        is ShelfItem.GroupItem -> group.isPinned
    }

private val ShelfItem.pinnedAt: Long?
    get() = when (this) {
        is ShelfItem.BookItem -> book.pinnedAt
        is ShelfItem.GroupItem -> group.pinnedAt
    }

private val ShelfItem.firstBook: Book?
    get() = when (this) {
        is ShelfItem.BookItem -> book
        is ShelfItem.GroupItem -> books.firstOrNull()?.book
    }
