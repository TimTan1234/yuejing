package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.ChapterDao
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
) {
    /** Scans chapters startChapter..end, then 0 until startChapter; emits each chapter's hits; stops at [limit] total. */
    fun search(bookId: String, query: String, startChapter: Int, limit: Int = 500): Flow<List<SearchHit>> = flow {
        if (query.isEmpty()) return@flow
        // Count chapters directly: openBook would also bump lastReadAt/readStatus.
        val total = chapterDao.getByBookId(bookId).size
        var count = 0
        for (index in searchOrder(total, startChapter)) {
            val hits = findMatches(index, readerRepository.loadChapter(bookId, index), query)
            if (hits.isEmpty()) continue
            val batch = hits.take(limit - count)
            count += batch.size
            emit(batch)
            if (count >= limit) break
        }
    }.flowOn(Dispatchers.IO)
}
