package com.yuejing.reader.core.data

import com.yuejing.reader.core.data.backup.NotesMarkdown
import com.yuejing.reader.core.data.backup.toDto
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.BookmarkDao
import com.yuejing.reader.core.database.HighlightNoteDao
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.HighlightNote
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapNotNull

data class BookNotesSummary(
    val book: Book,
    val coverPath: String?,
    val highlightCount: Int,
    val bookmarkCount: Int,
    val lastUpdatedAt: Long,
)

data class BookNotes(
    val book: Book,
    val chapters: List<Chapter>,
    val highlights: List<HighlightNote>,
    val bookmarks: List<Bookmark>,
)

class NotesRepository @Inject constructor(
    private val bookDao: BookDao,
    private val bookFileDao: BookFileDao,
    private val bookmarkDao: BookmarkDao,
    private val highlightNoteDao: HighlightNoteDao,
    private val bookshelfRepository: BookshelfRepository,
    private val annotationRepository: AnnotationRepository,
) {
    /** Books with at least one active highlight or bookmark, most recently annotated first. */
    fun observeBooksWithNotes(): Flow<List<BookNotesSummary>> = combine(
        bookDao.observeBookshelf(),
        bookFileDao.observeAll(),
        highlightNoteDao.observeAllActive(),
        bookmarkDao.observeAllActive(),
    ) { books, files, highlights, bookmarks ->
        val coverByBook = files.associate { it.bookId to it.coverPath }
        val highlightsByKey = highlights.groupBy { it.bookKey }
        val bookmarksByKey = bookmarks.groupBy { it.bookKey }
        books.mapNotNull { book ->
            val h = highlightsByKey[book.bookKey].orEmpty()
            val b = bookmarksByKey[book.bookKey].orEmpty()
            if (h.isEmpty() && b.isEmpty()) return@mapNotNull null
            BookNotesSummary(
                book = book.asModel(),
                coverPath = coverByBook[book.id],
                highlightCount = h.size,
                bookmarkCount = b.size,
                lastUpdatedAt = maxOf(h.maxOfOrNull { it.updatedAt } ?: 0, b.maxOfOrNull { it.updatedAt } ?: 0),
            )
        }.sortedByDescending { it.lastUpdatedAt }
    }

    fun observeBookNotes(bookId: String): Flow<BookNotes> = combine(
        bookDao.observeBookshelf().mapNotNull { list -> list.firstOrNull { it.id == bookId }?.asModel() },
        bookshelfRepository.observeChapters(bookId),
        annotationRepository.observeHighlights(bookId),
        annotationRepository.observeBookmarks(bookId),
        ::BookNotes,
    )

    suspend fun markdownFor(bookId: String): String {
        val book = bookDao.getById(bookId) ?: return ""
        return NotesMarkdown.render(
            book.toDto(),
            highlightNoteDao.getActiveByBookKey(book.bookKey).map { it.toDto() },
            bookmarkDao.getActiveByBookKey(book.bookKey).map { it.toDto() },
            System.currentTimeMillis(),
            ZoneId.systemDefault(),
        )
    }

    suspend fun markdownForAll(): String {
        val entries = bookDao.getAll().filter { !it.isDeleted }.mapNotNull { book ->
            val h = highlightNoteDao.getActiveByBookKey(book.bookKey)
            val b = bookmarkDao.getActiveByBookKey(book.bookKey)
            if (h.isEmpty() && b.isEmpty()) null else Triple(book.toDto(), h.map { it.toDto() }, b.map { it.toDto() })
        }
        return NotesMarkdown.renderAll(entries, System.currentTimeMillis(), ZoneId.systemDefault())
    }
}
