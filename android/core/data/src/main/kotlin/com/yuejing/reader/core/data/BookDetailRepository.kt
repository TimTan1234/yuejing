package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.ReadingProgressDao
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BookDetailRepository @Inject constructor(
    private val bookDao: BookDao,
    private val bookFileDao: BookFileDao,
    private val onlineBookDao: OnlineBookDao,
    private val chapterDao: ChapterDao,
    private val progressDao: ReadingProgressDao,
    private val sourceDao: BookSourceDao,
) {
    suspend fun findOnShelf(title: String, author: String): ShelfBookDetail? {
        if (author.isBlank()) return null
        val hit = bookDao.getAll().singleOrNull {
            !it.isDeleted && it.title.trim() == title.trim() && it.author.trim() == author.trim()
        }
        return hit?.let { load(it.id) }
    }

    /** Returns null when the book does not exist or has been removed from the shelf. */
    suspend fun load(bookId: String): ShelfBookDetail? {
        val book = bookDao.getById(bookId)?.takeIf { !it.isDeleted } ?: return null
        val chapterCount = chapterDao.countByBookId(bookId)
        val progress = progressDao.getByBookKey(book.bookKey)
        val online = if (book.sourceType == SourceType.BOOK_SOURCE) onlineBookDao.getByBookId(bookId) else null
        val file = if (online == null) bookFileDao.getByBookId(bookId) else null
        return ShelfBookDetail(
            book = book.asModel(),
            coverPath = online?.coverPath ?: file?.coverPath,
            coverUrl = online?.coverUrl,
            intro = online?.intro?.takeIf { it.isNotBlank() },
            kind = online?.kind?.takeIf { it.isNotBlank() },
            sourceName = online?.let { sourceDao.getById(it.sourceId)?.name },
            chapterCount = chapterCount,
            lastChapterTitle = online?.lastChapter?.takeIf { it.isNotBlank() } ?: chapterDao.getLastByBookId(bookId)?.title,
            fileSize = file?.fileSize,
            hasReadingProgress = progress != null,
            progressPercent = progress?.progressPercent?.coerceIn(0f, 100f),
            progressChapterTitle = progress?.chapterTitle?.takeIf { it.isNotBlank() },
            progressChapterIndex = progress?.chapterIndex?.coerceIn(0, (chapterCount - 1).coerceAtLeast(0)),
            newChapterCount = online?.newChapterCount ?: 0,
        )
    }

    suspend fun loadChapters(bookId: String): List<Chapter> =
        chapterDao.getByBookId(bookId).map { it.asModel() }

    suspend fun loadChapterPreview(bookId: String, currentIndex: Int?): List<Chapter> {
        if (currentIndex == null) return emptyList()
        return chapterDao.getByIndexRange(bookId, (currentIndex - 1).coerceAtLeast(0), currentIndex + 1)
            .map { it.asModel() }
    }
}
