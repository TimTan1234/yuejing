package com.yuejing.reader.core.data

import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookmarkDao
import com.yuejing.reader.core.database.BookmarkEntity
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.HighlightNoteDao
import com.yuejing.reader.core.database.HighlightNoteEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.model.SourceType
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class AnnotationRepository @Inject constructor(
    private val database: YueJingDatabase,
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val bookmarkDao: BookmarkDao,
    private val highlightNoteDao: HighlightNoteDao,
    private val readerRepository: ReaderRepository,
) {
    fun observeBookmarks(bookId: String): Flow<List<Bookmark>> = observeByBook(bookId, bookmarkDao::observeByBookKey) {
        it.asModel()
    }

    fun observeHighlights(bookId: String): Flow<List<HighlightNote>> =
        observeByBook(bookId, highlightNoteDao::observeByBookKey) { it.asModel() }

    private fun <E, M> observeByBook(bookId: String, query: (String) -> Flow<List<E>>, map: (E) -> M): Flow<List<M>> =
        kotlinx.coroutines.flow.flow { emit(bookDao.getById(bookId)?.bookKey) }
            .flatMapLatest { key -> if (key == null) flowOf(emptyList()) else query(key).map { l -> l.map(map) } }

    /** Returns true if a bookmark exists after the toggle. */
    suspend fun toggleBookmark(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
        pageEndOffset: Int,
        excerpt: String,
    ): Boolean = database.withTransaction {
        val book = bookDao.getById(bookId) ?: error("book not found: $bookId")
        val now = System.currentTimeMillis()
        val existing = bookmarkDao.getActiveInRange(book.bookKey, chapterIndex, charOffset, pageEndOffset)
        if (existing.isNotEmpty()) {
            existing.forEach { bookmarkDao.update(it.copy(isDeleted = true, updatedAt = now)) }
            false
        } else {
            val chapter = chapterDao.getByBookId(bookId).first { it.chapterIndex == chapterIndex }
            bookmarkDao.insert(
                BookmarkEntity(
                    id = UUID.randomUUID().toString(),
                    bookKey = book.bookKey,
                    chapterIndex = chapterIndex,
                    charOffset = charOffset,
                    globalCharOffset = if (book.sourceType == SourceType.LOCAL_TXT) {
                        chapter.globalCharStart?.plus(charOffset)
                    } else {
                        null
                    },
                    chapterTitle = chapter.title,
                    excerpt = excerpt,
                    createdAt = now,
                    updatedAt = now,
                    isDeleted = false,
                ),
            )
            true
        }
    }

    /** Returns new highlight id. Overlapping highlights merge into one (union range). */
    suspend fun addHighlight(
        bookId: String,
        chapterIndex: Int,
        start: Int,
        end: Int,
        selectedText: String,
        colorHex: String,
        note: String?,
    ): String {
        val book = bookDao.getById(bookId) ?: error("book not found: $bookId")
        val chapter = chapterDao.getByBookId(bookId).first { it.chapterIndex == chapterIndex }
        // Read outside the transaction: chapter loading is slow disk work.
        val overlapping = highlightNoteDao.getActiveInRange(book.bookKey, chapterIndex, start, end)
        val (from, to) = mergeRanges(start, end, overlapping.map { it.startOffset to it.endOffset })
        val text = if (overlapping.isEmpty()) {
            selectedText
        } else {
            readerRepository.chapterText(bookId, chapterIndex, from, to)
        }
        val id = UUID.randomUUID().toString()
        database.withTransaction {
            val now = System.currentTimeMillis()
            // Re-read inside the transaction so concurrent edits are not lost.
            val olds = highlightNoteDao.getActiveInRange(book.bookKey, chapterIndex, from, to)
            olds.forEach { highlightNoteDao.update(it.copy(isDeleted = true, updatedAt = now)) }
            val isTxt = book.sourceType == SourceType.LOCAL_TXT
            val base = chapter.globalCharStart
            highlightNoteDao.insert(
                HighlightNoteEntity(
                    id = id,
                    bookKey = book.bookKey,
                    chapterIndex = chapterIndex,
                    startOffset = from,
                    endOffset = to,
                    globalStartOffset = if (isTxt) base?.plus(from) else null,
                    globalEndOffset = if (isTxt) base?.plus(to) else null,
                    chapterTitle = chapter.title,
                    selectedText = text,
                    noteContent = mergedNote(note, olds.map { it.noteContent }),
                    colorHex = colorHex,
                    createdAt = now,
                    updatedAt = now,
                    isDeleted = false,
                ),
            )
        }
        return id
    }

    /** [note] "" clears the note; null leaves it unchanged. */
    suspend fun updateHighlight(id: String, colorHex: String? = null, note: String? = null) {
        val entity = highlightNoteDao.getById(id) ?: return
        highlightNoteDao.update(
            entity.copy(
                colorHex = colorHex ?: entity.colorHex,
                noteContent = if (note == null) entity.noteContent else note.ifEmpty { null },
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deleteHighlight(id: String) {
        val entity = highlightNoteDao.getById(id) ?: return
        highlightNoteDao.update(entity.copy(isDeleted = true, updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteBookmark(id: String) {
        val entity = bookmarkDao.getById(id) ?: return
        bookmarkDao.update(entity.copy(isDeleted = true, updatedAt = System.currentTimeMillis()))
    }
}
