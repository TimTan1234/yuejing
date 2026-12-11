package com.yuejing.reader.core.data

import android.graphics.BitmapFactory
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.ReadingProgressDao
import com.yuejing.reader.core.database.ReadingProgressEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.datastore.DeviceIdDataSource
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ReadingProgress
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.parser.epub.EpubParser
import com.yuejing.reader.core.parser.txt.TxtParser
import com.yuejing.reader.core.readerengine.ContentBlock
import com.yuejing.reader.core.readerengine.ContentBuilder
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ReaderBook(val book: Book, val chapters: List<Chapter>, val progress: ReadingProgress?)

class ReaderRepository @Inject constructor(
    private val database: YueJingDatabase,
    private val bookDao: BookDao,
    private val bookFileDao: BookFileDao,
    private val chapterDao: ChapterDao,
    private val readingProgressDao: ReadingProgressDao,
    private val deviceIdDataSource: DeviceIdDataSource,
) {
    suspend fun openBook(bookId: String): ReaderBook {
        val (book, chapters, progress) = database.withTransaction {
            var entity = bookDao.getById(bookId) ?: error("book not found: $bookId")
            val now = System.currentTimeMillis()
            entity = entity.copy(
                readStatus = if (entity.readStatus == ReadStatus.UNREAD) ReadStatus.READING else entity.readStatus,
                lastReadAt = now,
                updatedAt = now,
            )
            bookDao.update(entity)
            Triple(
                entity.asModel(),
                chapterDao.getByBookId(bookId).map { it.asModel() },
                readingProgressDao.getByBookKey(entity.bookKey)?.asModel(),
            )
        }
        return ReaderBook(book, chapters, progress)
    }

    suspend fun loadChapter(bookId: String, chapterIndex: Int): List<ContentBlock> = withContext(Dispatchers.IO) {
        val book = bookDao.getById(bookId) ?: error("book not found: $bookId")
        val file = bookFileDao.getByBookId(bookId) ?: error("book file not found: $bookId")
        val chapters = chapterDao.getByBookId(bookId)
        val chapter = chapters.first { it.chapterIndex == chapterIndex }
        when (book.sourceType) {
            SourceType.LOCAL_TXT -> {
                val start = chapter.contentOffset ?: error("chapter has no offset")
                val raw = TxtParser.readChapter(
                    File(file.localFilePath),
                    file.charset ?: "UTF-8",
                    start,
                    start + (chapter.contentLength ?: error("chapter has no length")),
                )
                val next = chapters.firstOrNull { it.chapterIndex == chapterIndex + 1 }
                val dropLine = next?.volumeTitle?.takeIf { it != chapter.volumeTitle }
                ContentBuilder.fromTxt(raw, chapter.title, dropLine)
            }
            SourceType.LOCAL_EPUB -> {
                val epub = File(file.localFilePath)
                val blocks = EpubParser.readChapter(epub, chapter.href ?: error("chapter has no href"))
                ContentBuilder.fromEpub(blocks, chapter.title) { zipPath -> imageSize(epub, zipPath) }
            }
            else -> error("unsupported source: ${book.sourceType}")
        }
    }

    /** Display text in raw range [start, end) of a chapter, newlines removed. */
    suspend fun chapterText(bookId: String, chapterIndex: Int, start: Int, end: Int): String =
        chapterTextOf(loadChapter(bookId, chapterIndex), start, end)

    suspend fun loadImage(bookId: String, zipPath: String): ByteArray? = withContext(Dispatchers.IO) {
        val file = bookFileDao.getByBookId(bookId) ?: return@withContext null
        EpubParser.readResource(File(file.localFilePath), zipPath)
    }

    suspend fun saveProgress(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
        progressPercent: Float,
        finished: Boolean,
    ) {
        val deviceId = deviceIdDataSource.get()
        database.withTransaction {
            val book = bookDao.getById(bookId) ?: return@withTransaction
            val chapter = chapterDao.getByBookId(bookId).firstOrNull { it.chapterIndex == chapterIndex }
                ?: return@withTransaction
            val now = System.currentTimeMillis()
            readingProgressDao.upsert(
                ReadingProgressEntity(
                    bookKey = book.bookKey,
                    chapterIndex = chapterIndex,
                    charOffset = charOffset,
                    globalCharOffset = if (book.sourceType == SourceType.LOCAL_TXT) {
                        chapter.globalCharStart?.plus(charOffset)
                    } else {
                        null
                    },
                    chapterTitle = chapter.title,
                    progressPercent = progressPercent,
                    deviceId = deviceId,
                    updatedAt = now,
                ),
            )
            bookDao.update(
                book.copy(
                    readStatus = if (finished) ReadStatus.FINISHED else book.readStatus,
                    lastReadAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    private fun imageSize(epub: File, zipPath: String): Pair<Int, Int>? {
        val bytes = EpubParser.readResource(epub, zipPath) ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    }
}

internal fun chapterTextOf(blocks: List<ContentBlock>, start: Int, end: Int): String = buildString {
    for (block in blocks) {
        val text = when (block) {
            is ContentBlock.Title -> block.text
            is ContentBlock.Paragraph -> block.text
            is ContentBlock.Image -> continue
        }
        val from = (start - block.rawStart).coerceAtLeast(0)
        val to = (end - block.rawStart).coerceAtMost(text.length)
        if (from < to) append(text, from, to)
    }
}.replace("\n", "").replace("\r", "")
