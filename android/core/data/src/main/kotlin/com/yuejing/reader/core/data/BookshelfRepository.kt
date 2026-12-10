package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class BookshelfRepository @Inject constructor(
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
) {
    fun observeBooks(): Flow<List<Book>> =
        bookDao.observeBookshelf().map { list -> list.map { it.asModel() } }

    fun observeChapters(bookId: String): Flow<List<Chapter>> =
        chapterDao.observeByBookId(bookId).map { list -> list.map { it.asModel() } }
}
