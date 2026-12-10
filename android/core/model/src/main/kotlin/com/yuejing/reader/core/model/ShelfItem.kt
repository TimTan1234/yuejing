package com.yuejing.reader.core.model

enum class ShelfViewMode { GRID, LIST }

enum class ShelfSortOrder { RECENT_READ, ADDED, TITLE }

sealed interface ShelfItem {
    data class BookItem(
        val book: Book,
        val coverPath: String?,
        val progressPercent: Float?,
    ) : ShelfItem

    data class GroupItem(
        val group: ShelfGroup,
        val books: List<BookItem>,
    ) : ShelfItem
}
