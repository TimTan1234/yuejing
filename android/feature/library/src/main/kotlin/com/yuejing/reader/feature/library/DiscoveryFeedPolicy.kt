package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook

internal data class DiscoveryPreviewSection(
    val key: String,
    val board: BookBoard,
    val books: List<RankedBook>,
    val coverGrid: Boolean = false,
) {
    val headerKey get() = "section:$key"
    fun bookKey(book: RankedBook) = "preview:$key:${book.compositeId}"
}

internal const val FINISHED_COLLECTION = "collection:finished"

internal fun finishedCollection(boards: List<BookBoard>): List<RankedBook> =
    boards.asSequence().flatMap { it.books.asSequence() }
        .filter { it.isFinishedDiscoveryBook() }
        .distinctBy(RankedBook::compositeId).toList()

internal fun discoveryPreviewSections(boards: List<BookBoard>, bannerBookId: String?): List<DiscoveryPreviewSection> {
    val nonEmpty = boards.filter { it.books.isNotEmpty() }
    val first = nonEmpty.firstOrNull() ?: return emptyList()
    val firstBooks = first.books.filterNot { it.compositeId == bannerBookId }.take(3)
    val firstIds = firstBooks.map(RankedBook::compositeId).toSet() + listOfNotNull(bannerBookId)
    val finishedBoard = nonEmpty.firstOrNull { board ->
        board.books.any { it.isFinishedDiscoveryBook() && it.compositeId !in firstIds }
    }
    val finishedBooks = finishedCollection(nonEmpty).filterNot { it.compositeId in firstIds }
    return buildList {
        val renderedBookIds = firstIds.toMutableSet()
        if (firstBooks.isNotEmpty()) add(DiscoveryPreviewSection(first.slug, first, firstBooks))
        if (finishedBoard != null) {
            val gridBooks = finishedBooks.take(3).onEach { renderedBookIds.add(it.compositeId) }
            add(DiscoveryPreviewSection("finished-" + finishedBoard.slug, finishedBoard, gridBooks, true))
        }
        nonEmpty.forEachIndexed { index, board ->
            val books = board.books.asSequence()
                .filter { it.compositeId !in renderedBookIds }
                .take(3)
                .onEach { renderedBookIds.add(it.compositeId) }
                .toList()
            val key = if (index == 0) board.slug + "-more" else board.slug
            if (books.isNotEmpty()) add(DiscoveryPreviewSection(key, board, books))
        }
    }
}

internal fun RankedBook.isFinishedDiscoveryBook() = status.trim() in setOf("完结", "完本", "已完结", "已完本")

internal data class DiscoveryPosition(val itemKey: String, val offset: Int, val index: Int, val groupKey: String)

internal fun restoreDiscoveryPosition(
    saved: DiscoveryPosition?, keys: List<String>, groupFallbacks: Map<String, String>,
): Pair<Int, Int> {
    if (saved == null || keys.isEmpty()) return 0 to 0
    val exact = keys.indexOf(saved.itemKey)
    if (exact >= 0) return exact to saved.offset.coerceAtLeast(0)
    val group = groupFallbacks[saved.groupKey]?.let(keys::indexOf) ?: -1
    return (if (group >= 0) group else saved.index.coerceIn(0, keys.lastIndex)) to 0
}
