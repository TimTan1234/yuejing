package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookDetailRow
import com.yuejing.reader.core.database.BookMetadataEntity
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.ReadingProgressDao
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.sourceKindLabels
import com.yuejing.reader.core.model.sourceStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Singleton
class BookDetailRepository @Inject constructor(
    private val bookDao: BookDao,
    private val onlineBookDao: OnlineBookDao,
    private val chapterDao: ChapterDao,
    private val progressDao: ReadingProgressDao,
    private val sourceDao: BookSourceDao,
) {
    fun observeDetail(bookId: String) = bookDao.observeDetailRow(bookId)
        .distinctUntilChanged()
        .map { row -> row?.let { load(it) } }

    suspend fun editLocalBook(original: Book, title: String, author: String): Boolean =
        bookDao.editLocalBook(original, title.trim(), author.trim(), System.currentTimeMillis())

    suspend fun findOnShelf(title: String, author: String): ShelfBookDetail? {
        if (author.isBlank()) return null
        val hit = bookDao.getAll().singleOrNull {
            !it.isDeleted && it.title.trim() == title.trim() && it.author.trim() == author.trim()
        }
        return hit?.let { load(it.id) }
    }

    /** Returns null when the book does not exist or has been removed from the shelf. */
    suspend fun load(bookId: String): ShelfBookDetail? = observeDetail(bookId).first()

    private suspend fun load(row: BookDetailRow): ShelfBookDetail {
        val book = row.book
        val bookId = book.id
        val metadata = row.metadata
        val chapterCount = chapterDao.countByBookId(bookId)
        val progress = progressDao.getByBookKey(book.bookKey)
        val online = if (book.sourceType == SourceType.BOOK_SOURCE) onlineBookDao.getByBookId(bookId) else null
        val coverPath = if (online == null) row.coverPath else online.coverPath
        val fields = detailFields(online?.intro, online?.kind, metadata)
        val fallbackCover = metadata?.coverUrl?.takeIf { online?.coverUrl.isNullOrBlank() && coverPath.isNullOrBlank() }
        val credit = metadata?.takeIf { it.provider == "daosearch" && (fields.platform != null || fallbackCover != null) }
        return ShelfBookDetail(
            book = book.asModel(),
            coverPath = coverPath,
            coverUrl = fallbackCover ?: online?.coverUrl,
            intro = fields.intro,
            kind = fields.category,
            status = fields.status,
            metadataPlatform = fields.platform ?: credit?.platform,
            metadataName = credit?.platformName,
            metadataUrl = credit?.creditUrl,
            platformKey = metadata?.let { "${it.platform}:${it.platformBookId}" }
                ?: online?.bookUrl?.let(::bookReference)?.let { "${it.platform.id}:${it.id}" },
            sourceName = online?.let { sourceDao.getById(it.sourceId)?.name },
            chapterCount = chapterCount,
            lastChapterTitle = online?.lastChapter?.takeIf { it.isNotBlank() } ?: chapterDao.getLastByBookId(bookId)?.title,
            fileSize = row.fileSize.takeIf { online == null },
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

internal data class DetailFields(
    val intro: String?,
    val category: String?,
    val status: String?,
    val platform: String?,
)

internal fun detailFields(intro: String?, kind: String?, metadata: BookMetadataEntity?): DetailFields {
    val labels = sourceKindLabels(kind)
    val category = labels.filterNot(::sourceStatus).joinToString("、").ifBlank { null }
    val status = labels.firstOrNull(::sourceStatus)
    var used = false
    fun choose(source: String?, extra: String?) = source?.takeIf(String::isNotBlank)
        ?: extra?.takeIf(String::isNotBlank)?.also { used = true }
    return DetailFields(
        choose(intro, metadata?.intro),
        choose(category, metadata?.category),
        choose(status, metadata?.status),
        if (used) metadata?.platform else null,
    )
}
