package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.readerengine.SearchHit
import com.yuejing.reader.core.readerengine.findMatches
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class BookSearchRepository @Inject constructor(
    private val readerRepository: ReaderRepository,
    private val chapterDao: ChapterDao,
    private val bookDao: BookDao,
    private val onlineBookRepository: OnlineBookRepository,
) {
    /** True when [search] only scans chapters already cached on disk (online books); the UI should say so. */
    suspend fun searchesCachedChaptersOnly(bookId: String): Boolean =
        bookDao.getById(bookId)?.sourceType == SourceType.BOOK_SOURCE

    /** Scans chapters startChapter..end, then 0 until startChapter; emits each chapter's hits; stops at [limit] total. */
    fun search(bookId: String, query: String, startChapter: Int, limit: Int = 500): Flow<List<SearchHit>> = flow {
        if (query.isEmpty()) return@flow
        // Count chapters directly: openBook would also bump lastReadAt/readStatus.
        val total = chapterDao.getByBookId(bookId).size
        val cached = if (searchesCachedChaptersOnly(bookId)) onlineBookRepository.cachedChapterIndices(bookId) else null
        var count = 0
        for (index in searchOrder(total, startChapter)) {
            if (cached != null && index !in cached) continue
            val hits = findMatches(index, readerRepository.loadChapter(bookId, index, prefetch = false), query)
            if (hits.isEmpty()) continue
            val batch = hits.take(limit - count)
            count += batch.size
            emit(batch)
            if (count >= limit) break
        }
    }.flowOn(Dispatchers.IO)
}
