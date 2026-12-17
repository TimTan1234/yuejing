package com.yuejing.reader.core.model

enum class ShelfViewMode { GRID, LIST }

enum class ShelfSortOrder { RECENT_READ, ADDED, TITLE }

enum class ShelfWallpaper { STARLIGHT, SAKURA, CYBER }

sealed interface ShelfItem {
    data class BookItem(
        val book: Book,
        val coverPath: String?,
        val progressPercent: Float?,
        /** Chapter title saved with the reading progress; null when the book was never opened. */
        val lastChapterTitle: String? = null,
        /** Chapters found by the last update check and not yet opened; online books only. */
        val newChapterCount: Int = 0,
        /** Non-null only while a batch cache job is running. */
        val cacheProgress: CacheProgress? = null,
        val progressChapterIndex: Int? = null,
        val sourceKind: String? = null,
        val unreadChapters: Int? = null,
    ) : ShelfItem

    data class GroupItem(
        val group: ShelfGroup,
        val books: List<BookItem>,
    ) : ShelfItem
}
