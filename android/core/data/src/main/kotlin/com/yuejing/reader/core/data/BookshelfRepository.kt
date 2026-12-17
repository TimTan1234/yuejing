package com.yuejing.reader.core.data

import android.content.Context
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.ReadingProgressDao
import com.yuejing.reader.core.database.ShelfGroupDao
import com.yuejing.reader.core.database.ShelfGroupEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.database.asModel
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

class BookshelfRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val onlineBookDao: OnlineBookDao,
    private val database: YueJingDatabase,
    private val bookDao: BookDao,
    private val bookFileDao: BookFileDao,
    private val chapterDao: ChapterDao,
    private val shelfGroupDao: ShelfGroupDao,
    private val readingProgressDao: ReadingProgressDao,
    private val onlineBookRepository: OnlineBookRepository,
) {
    fun platformKeys(discovery: DiscoveryRepository, ongoingOnly: Boolean = false): Flow<Map<String, String>> {
        val ranked = combine(com.yuejing.reader.core.model.DiscoveryPlatform.entries.map { discovery.observeBoards(it) }) { all ->
            all.flatMap { boards -> boards.flatMap { it.books } }.filter { it.author.isNotBlank() }
                .associateBy { it.title.trim() to it.author.trim() }
        }
        return combine(bookDao.observeBookshelf(), bookDao.observePlatformIds(), onlineBookDao.observeAll(), ranked) {
            books, ids, online, matches ->
            val metadata = ids.associateBy { it.bookId }
            val sources = online.associateBy { it.bookId }
            books.mapNotNull { book ->
                val extra = metadata[book.id]
                val ranked = matches[book.title.trim() to book.author.trim()]
                val key = extra?.let { "${it.platform}:${it.platformBookId}" }
                    ?: sources[book.id]?.bookUrl?.let(::bookReference)?.let { "${it.platform.id}:${it.id}" } ?: ranked?.compositeId ?: return@mapNotNull null
                if (ongoingOnly && (book.readStatus == ReadStatus.FINISHED || completedStatus(extra?.status) ||
                        completedStatus(sources[book.id]?.kind) || (ranked?.compositeId == key && completedStatus(ranked.status)))
                ) return@mapNotNull null
                book.id to key
            }.toMap()
        }
    }

    fun observeBooks(): Flow<List<Book>> =
        bookDao.observeBookshelf().map { list -> list.map { it.asModel() } }

    fun observeChapters(bookId: String): Flow<List<Chapter>> =
        chapterDao.observeByBookId(bookId).map { list -> list.map { it.asModel() } }

    fun observeShelfItems(): Flow<List<ShelfItem>> = combine(
        bookDao.observeBookshelf(),
        shelfGroupDao.observeActive(),
        bookFileDao.observeAll(),
        readingProgressDao.observeAll(),
        onlineBookDao.observeAll().combine(onlineBookRepository.cacheProgress) { online, caching -> online to caching },
    ) { books, groups, files, progresses, (onlineBooks, caching) ->
        val onlineById = onlineBooks.associateBy { it.bookId }
        val coverByBook = files.associate { it.bookId to it.coverPath } +
            onlineBooks.associate { it.bookId to it.coverPath }
        val progressByKey = progresses.associateBy { it.bookKey }
        val items = books.associate { entity ->
            entity.id to ShelfItem.BookItem(
                book = entity.asModel(),
                coverPath = coverByBook[entity.id],
                progressPercent = progressByKey[entity.bookKey]?.progressPercent,
                lastChapterTitle = progressByKey[entity.bookKey]?.chapterTitle,
                progressChapterIndex = progressByKey[entity.bookKey]?.chapterIndex,
                sourceKind = onlineById[entity.id]?.kind,
                newChapterCount = onlineById[entity.id]?.newChapterCount ?: 0,
                cacheProgress = caching[entity.id]?.takeIf { it.running },
            )
        }
        val byGroup = books.filter { it.groupId != null }.groupBy { it.groupId }
        val shownGroups = groups.filter { (byGroup[it.id]?.size ?: 0) >= 2 }
        val shownIds = shownGroups.mapTo(HashSet()) { it.id }
        val topBooks = books.filter { it.groupId == null || it.groupId !in shownIds }
            .map { items.getValue(it.id) }
        val groupItems = shownGroups.map { group ->
            ShelfItem.GroupItem(
                group = group.asModel(),
                books = byGroup.getValue(group.id).map { items.getValue(it.id) },
            )
        }
        topBooks + groupItems
    }

    suspend fun createGroup(name: String, bookIds: Collection<String>): String {
        val groupId = UUID.randomUUID().toString()
        database.withTransaction {
            val now = System.currentTimeMillis()
            shelfGroupDao.insert(
                ShelfGroupEntity(
                    id = groupId,
                    name = name,
                    sortOrder = 0,
                    updatedAt = now,
                    isDeleted = false,
                    isPinned = false,
                    pinnedAt = null,
                ),
            )
            reassign(bookIds, groupId, now)
        }
        return groupId
    }

    suspend fun moveToGroup(bookIds: Collection<String>, groupId: String) {
        database.withTransaction {
            val group = shelfGroupDao.getActiveByIds(listOf(groupId)).firstOrNull() ?: return@withTransaction
            val now = System.currentTimeMillis()
            shelfGroupDao.update(group.copy(updatedAt = now))
            reassign(bookIds, groupId, now)
        }
    }

    suspend fun removeFromGroup(bookIds: Collection<String>) {
        database.withTransaction { reassign(bookIds, null, System.currentTimeMillis()) }
    }

    suspend fun renameGroup(groupId: String, name: String) {
        database.withTransaction {
            val group = shelfGroupDao.getActiveByIds(listOf(groupId)).firstOrNull() ?: return@withTransaction
            shelfGroupDao.update(group.copy(name = name, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun setBooksPinned(bookIds: Collection<String>, pinned: Boolean) {
        database.withTransaction {
            val now = System.currentTimeMillis()
            bookDao.updateAll(
                bookDao.getByIds(bookIds.toList()).map {
                    it.copy(isPinned = pinned, pinnedAt = if (pinned) now else null, updatedAt = now)
                },
            )
        }
    }

    suspend fun setGroupPinned(groupId: String, pinned: Boolean) {
        database.withTransaction {
            val group = shelfGroupDao.getActiveByIds(listOf(groupId)).firstOrNull() ?: return@withTransaction
            val now = System.currentTimeMillis()
            shelfGroupDao.update(
                group.copy(isPinned = pinned, pinnedAt = if (pinned) now else null, updatedAt = now),
            )
        }
    }

    suspend fun setReadStatus(bookIds: Collection<String>, status: ReadStatus) {
        database.withTransaction {
            val now = System.currentTimeMillis()
            bookDao.updateAll(
                bookDao.getByIds(bookIds.toList()).map { it.copy(readStatus = status, updatedAt = now) },
            )
        }
    }

    suspend fun removeFromShelf(bookIds: Collection<String>, deleteFiles: Boolean) {
        val filesToDelete = mutableListOf<File>()
        val onlineDirsToDelete = mutableListOf<File>()
        database.withTransaction {
            val now = System.currentTimeMillis()
            val books = bookDao.getByIds(bookIds.toList())
            val oldGroupIds = books.mapNotNullTo(HashSet()) { it.groupId }
            bookDao.updateAll(books.map { it.copy(isDeleted = true, groupId = null, updatedAt = now) })
            if (deleteFiles) {
                for (book in books) {
                    bookFileDao.getByBookId(book.id)?.let { row ->
                        filesToDelete += File(row.localFilePath)
                        row.coverPath?.let { filesToDelete += File(it) }
                    }
                    bookFileDao.deleteByBookId(book.id)
                    chapterDao.deleteByBookId(book.id)
                    onlineBookDao.getByBookId(book.id)?.coverPath?.let { filesToDelete += File(it) }
                    onlineBookDao.deleteByBookId(book.id)
                    onlineDirsToDelete += File(context.filesDir, "online/${book.id}")
                }
            }
            dissolveSmallGroups(oldGroupIds, now)
        }
        if (filesToDelete.isNotEmpty() || onlineDirsToDelete.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                filesToDelete.forEach { runCatching { it.delete() } }
                onlineDirsToDelete.forEach { runCatching { it.deleteRecursively() } }
            }
        }
    }

    /** Sets [groupId] (null = top level) on the books and dissolves the old groups left with 0 or 1 book. */
    private suspend fun reassign(bookIds: Collection<String>, groupId: String?, now: Long) {
        val books = bookDao.getByIds(bookIds.toList())
        val oldGroupIds = books.mapNotNullTo(HashSet()) { it.groupId }
        bookDao.updateAll(books.map { it.copy(groupId = groupId, updatedAt = now) })
        dissolveSmallGroups(oldGroupIds - setOfNotNull(groupId), now)
    }

    private suspend fun dissolveSmallGroups(groupIds: Set<String>, now: Long) {
        if (groupIds.isEmpty()) return
        // A suspend DAO call reuses the transaction's connection; a Flow query would not see its uncommitted writes.
        val members: Map<String?, List<BookEntity>> =
            bookDao.getActiveByGroupIds(groupIds.toList()).groupBy { it.groupId }
        for (group in shelfGroupDao.getActiveByIds(groupIds.toList())) {
            val remaining = members[group.id].orEmpty()
            if (remaining.size > 1) continue
            bookDao.updateAll(remaining.map { it.copy(groupId = null, updatedAt = now) })
            shelfGroupDao.update(group.copy(isDeleted = true, updatedAt = now))
        }
    }
}


/** Count unopened chapters after the current one. Update badges are tracked separately. */
fun serialUnreadCount(status: String?, total: Int, current: Int?, finished: Boolean): Int? {
    if (status == null || "连载" !in status || "完结" in status || "完本" in status || finished) return null
    if (current != null && current !in 0 until total) return null
    return (total - (current?.plus(1) ?: 0)).takeIf { it > 0 }
}
