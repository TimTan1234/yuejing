package com.yuejing.reader.core.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.isLocalFile
import kotlinx.coroutines.flow.Flow

data class BookDetailRow(
    @Embedded val book: BookEntity,
    @Embedded val metadata: BookMetadataEntity?,
    val coverPath: String?,
    val fileSize: Long?,
)

data class BookMetadataKey(val bookId: String, val platform: String, val platformBookId: String, val provider: String)

@Dao
interface BookDao {
    @Upsert
    suspend fun saveMetadata(metadata: BookMetadataEntity)

    // Read the name, its matched metadata and the local cover from one snapshot, even if
    // the book never had metadata or the cover completes after the metadata request.
    @Query("""
        SELECT b.*, m.*, f.coverPath, f.fileSize FROM books b
        LEFT JOIN book_metadata m ON m.bookId = b.id
        LEFT JOIN book_files f ON f.bookId = b.id
        WHERE b.id = :id AND b.isDeleted = 0
    """)
    fun observeDetailRow(id: String): Flow<BookDetailRow?>

    @Query("SELECT bookId, platform, platformBookId, provider FROM book_metadata")
    fun observeMetadataKeys(): Flow<List<BookMetadataKey>>

    @Query("SELECT book_metadata.* FROM book_metadata JOIN books ON books.id = bookId WHERE isDeleted = 0")
    fun observePlatformIds(): Flow<List<BookMetadataEntity>>

    @Query("DELETE FROM book_metadata WHERE bookId = :id")
    suspend fun clearMetadata(id: String)

    suspend fun invalidateIfRenamed(previous: BookEntity, title: String, author: String) {
        if (previous.title != title || previous.author != author) clearMetadata(previous.id)
    }

    @Transaction
    suspend fun editLocalBook(original: Book, title: String, author: String, now: Long): Boolean {
        val current = getById(original.id) ?: return false
        if (current.isDeleted || !current.sourceType.isLocalFile || current.bookKey != original.bookKey ||
            current.title != original.title || current.author != original.author || title.isBlank()
        ) return false
        if (current.title == title && current.author == author) return true
        // Use the latest row so concurrent progress, pinning and group changes survive the edit.
        clearMetadata(current.id)
        update(current.copy(title = title, author = author, updatedAt = now))
        return true
    }

    @Insert
    suspend fun insert(entity: BookEntity)

    @Update
    suspend fun update(entity: BookEntity)

    @Update
    suspend fun updateAll(entities: List<BookEntity>)

    @Query("SELECT * FROM books WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getById(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE bookKey = :bookKey")
    suspend fun getByBookKey(bookKey: String): BookEntity?

    @Query("SELECT * FROM books WHERE isDeleted = 0 ORDER BY addedAt DESC, id")
    fun observeBookshelf(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE isDeleted = 0 AND groupId IN (:groupIds)")
    suspend fun getActiveByGroupIds(groupIds: List<String>): List<BookEntity>

    @Query("SELECT * FROM books")
    suspend fun getAll(): List<BookEntity>

    @Query("SELECT id, bookKey FROM books WHERE isDeleted = 0 AND bookKey LIKE 'online:%'")
    suspend fun getActiveOnlineKeys(): List<BookIdKey>

    @Upsert
    suspend fun upsertAll(entities: List<BookEntity>)
}

data class BookIdKey(val id: String, val bookKey: String)

@Dao
interface BookFileDao {
    @Insert
    suspend fun insert(entity: BookFileEntity)

    @Update
    suspend fun update(entity: BookFileEntity)

    @Upsert
    suspend fun upsert(entity: BookFileEntity)

    @Query("SELECT * FROM book_files WHERE bookId = :bookId")
    suspend fun getByBookId(bookId: String): BookFileEntity?

    @Query("SELECT * FROM book_files")
    fun observeAll(): Flow<List<BookFileEntity>>

    @Query("DELETE FROM book_files WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)

    @Query("SELECT * FROM book_files")
    suspend fun getAll(): List<BookFileEntity>
}

@Dao
interface OnlineBookDao {
    @Upsert
    suspend fun upsert(entity: OnlineBookEntity)

    @Query("SELECT * FROM online_books WHERE bookId = :bookId")
    suspend fun getByBookId(bookId: String): OnlineBookEntity?

    @Query("SELECT * FROM online_books")
    fun observeAll(): Flow<List<OnlineBookEntity>>

    @Query("UPDATE online_books SET coverPath = :coverPath WHERE bookId = :bookId")
    suspend fun setCoverPath(bookId: String, coverPath: String?)

    @Query("DELETE FROM online_books WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)
}

@Dao
interface ShelfGroupDao {
    @Insert
    suspend fun insert(entity: ShelfGroupEntity)

    @Update
    suspend fun update(entity: ShelfGroupEntity)

    @Query("SELECT * FROM shelf_groups WHERE id = :id")
    suspend fun getById(id: String): ShelfGroupEntity?

    @Query("SELECT * FROM shelf_groups WHERE isDeleted = 0")
    fun observeActive(): Flow<List<ShelfGroupEntity>>

    @Query("SELECT * FROM shelf_groups WHERE id IN (:ids) AND isDeleted = 0")
    suspend fun getActiveByIds(ids: List<String>): List<ShelfGroupEntity>

    @Query("SELECT * FROM shelf_groups")
    suspend fun getAll(): List<ShelfGroupEntity>

    @Upsert
    suspend fun upsertAll(entities: List<ShelfGroupEntity>)
}

@Dao
interface ChapterDao {
    @Insert
    suspend fun insert(entity: ChapterEntity): Long

    @Update
    suspend fun update(entity: ChapterEntity)

    @Query("SELECT * FROM chapters WHERE id = :id")
    suspend fun getById(id: Long): ChapterEntity?

    @Insert
    suspend fun insertAll(entities: List<ChapterEntity>)

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun getByIndex(bookId: String, chapterIndex: Int): ChapterEntity?

    @Query("UPDATE chapters SET isCached = 1 WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun markCached(bookId: String, chapterIndex: Int)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun getByBookId(bookId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND chapterIndex BETWEEN :startIndex AND :endIndex ORDER BY chapterIndex ASC")
    suspend fun getByIndexRange(bookId: String, startIndex: Int, endIndex: Int): List<ChapterEntity>

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId")
    suspend fun countByBookId(bookId: String): Int

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex DESC LIMIT 1")
    suspend fun getLastByBookId(bookId: String): ChapterEntity?

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeByBookId(bookId: String): Flow<List<ChapterEntity>>
}

@Dao
interface ReadingProgressDao {
    @Upsert
    suspend fun upsert(entity: ReadingProgressEntity)

    @Insert
    suspend fun insert(entity: ReadingProgressEntity)

    @Update
    suspend fun update(entity: ReadingProgressEntity)

    @Query("SELECT * FROM reading_progress WHERE bookKey = :bookKey")
    suspend fun getByBookKey(bookKey: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress")
    fun observeAll(): Flow<List<ReadingProgressEntity>>

    @Query("SELECT * FROM reading_progress")
    suspend fun getAll(): List<ReadingProgressEntity>

    @Upsert
    suspend fun upsertAll(entities: List<ReadingProgressEntity>)
}

@Dao
interface BookmarkDao {
    @Insert
    suspend fun insert(entity: BookmarkEntity)

    @Update
    suspend fun update(entity: BookmarkEntity)

    @Query("SELECT * FROM bookmarks WHERE id = :id")
    suspend fun getById(id: String): BookmarkEntity?

    @Query("SELECT * FROM bookmarks WHERE bookKey = :bookKey AND isDeleted = 0 ORDER BY chapterIndex, charOffset")
    fun observeByBookKey(bookKey: String): Flow<List<BookmarkEntity>>

    @Query(
        "SELECT * FROM bookmarks WHERE bookKey = :bookKey AND chapterIndex = :chapterIndex " +
            "AND isDeleted = 0 AND charOffset >= :start AND charOffset < :end",
    )
    suspend fun getActiveInRange(bookKey: String, chapterIndex: Int, start: Int, end: Int): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAll(): List<BookmarkEntity>

    @Upsert
    suspend fun upsertAll(entities: List<BookmarkEntity>)

    @Query("SELECT * FROM bookmarks WHERE isDeleted = 0")
    fun observeAllActive(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE bookKey = :bookKey AND isDeleted = 0 ORDER BY chapterIndex, charOffset")
    suspend fun getActiveByBookKey(bookKey: String): List<BookmarkEntity>
}

@Dao
interface HighlightNoteDao {
    @Insert
    suspend fun insert(entity: HighlightNoteEntity)

    @Update
    suspend fun update(entity: HighlightNoteEntity)

    @Query("SELECT * FROM highlight_notes WHERE id = :id")
    suspend fun getById(id: String): HighlightNoteEntity?

    @Query("SELECT * FROM highlight_notes WHERE bookKey = :bookKey AND isDeleted = 0 ORDER BY chapterIndex, startOffset")
    fun observeByBookKey(bookKey: String): Flow<List<HighlightNoteEntity>>

    @Query(
        "SELECT * FROM highlight_notes WHERE bookKey = :bookKey AND chapterIndex = :chapterIndex " +
            "AND isDeleted = 0 AND startOffset < :end AND endOffset > :start ORDER BY startOffset",
    )
    suspend fun getActiveInRange(bookKey: String, chapterIndex: Int, start: Int, end: Int): List<HighlightNoteEntity>

    @Query("SELECT * FROM highlight_notes")
    suspend fun getAll(): List<HighlightNoteEntity>

    @Upsert
    suspend fun upsertAll(entities: List<HighlightNoteEntity>)

    @Query("SELECT * FROM highlight_notes WHERE isDeleted = 0")
    fun observeAllActive(): Flow<List<HighlightNoteEntity>>

    @Query("SELECT * FROM highlight_notes WHERE bookKey = :bookKey AND isDeleted = 0 ORDER BY chapterIndex, startOffset")
    suspend fun getActiveByBookKey(bookKey: String): List<HighlightNoteEntity>
}

@Dao
interface ReadingSessionDao {
    @Insert
    suspend fun insert(entity: ReadingSessionEntity)

    @Update
    suspend fun update(entity: ReadingSessionEntity)

    @Query("SELECT * FROM reading_sessions WHERE id = :id")
    suspend fun getById(id: String): ReadingSessionEntity?

    @Query("SELECT * FROM reading_sessions")
    suspend fun getAll(): List<ReadingSessionEntity>

    @Upsert
    suspend fun upsertAll(entities: List<ReadingSessionEntity>)

    @Query("SELECT * FROM reading_sessions WHERE bookKey = :bookKey AND dateEpochDay = :epochDay AND deviceId = :deviceId")
    suspend fun getByKey(bookKey: String, epochDay: Long, deviceId: String): ReadingSessionEntity?

    /** One row per day, all devices and books summed. */
    @Query("SELECT dateEpochDay, SUM(durationSeconds) AS seconds FROM reading_sessions GROUP BY dateEpochDay")
    fun observeDayTotals(): Flow<List<DayTotal>>

    /** One row per book, all devices summed, longest first. */
    @Query(
        "SELECT bookKey, SUM(durationSeconds) AS seconds, MAX(dateEpochDay) AS lastEpochDay " +
            "FROM reading_sessions GROUP BY bookKey ORDER BY seconds DESC LIMIT :limit",
    )
    fun observeBookTotals(limit: Int): Flow<List<BookTotal>>
}

data class DayTotal(val dateEpochDay: Long, val seconds: Long)

data class BookTotal(val bookKey: String, val seconds: Long, val lastEpochDay: Long)

@Dao
interface RemoteLibraryDao {
    @Query("SELECT * FROM remote_libraries ORDER BY createdAt")
    fun observeAll(): Flow<List<RemoteLibraryEntity>>

    @Query("SELECT * FROM remote_libraries WHERE id = :id")
    suspend fun getById(id: String): RemoteLibraryEntity?

    @Upsert
    suspend fun upsert(entity: RemoteLibraryEntity)

    @Query("DELETE FROM remote_libraries WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BookSourceDao {
    @Query("SELECT * FROM book_sources WHERE isDeleted = 0 ORDER BY weight DESC, name")
    fun observeActive(): Flow<List<BookSourceEntity>>

    /** Includes soft-deleted rows so import can match and undelete them. */
    @Query("SELECT * FROM book_sources")
    suspend fun getAllIncludingDeleted(): List<BookSourceEntity>

    @Query("SELECT * FROM book_sources WHERE id = :id AND isDeleted = 0")
    suspend fun getById(id: String): BookSourceEntity?

    @Query("SELECT id FROM book_sources WHERE subscriptionId = :subscriptionId AND isDeleted = 0")
    suspend fun activeIdsBySubscription(subscriptionId: String): List<String>

    @Query("SELECT subscriptionId, COUNT(*) AS count FROM book_sources WHERE isDeleted = 0 AND subscriptionId IS NOT NULL GROUP BY subscriptionId")
    fun observeCountsBySubscription(): Flow<List<SubscriptionSourceCount>>

    @Upsert
    suspend fun upsertAll(entities: List<BookSourceEntity>)

    @Query("UPDATE book_sources SET enabled = :enabled, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setEnabled(ids: List<String>, enabled: Boolean, now: Long)

    @Query("UPDATE book_sources SET isDeleted = 1, updatedAt = :now WHERE id IN (:ids)")
    suspend fun softDelete(ids: List<String>, now: Long)

    @Query("UPDATE book_sources SET subscriptionId = NULL WHERE subscriptionId = :subscriptionId")
    suspend fun detachSubscription(subscriptionId: String)

    @Query("UPDATE book_sources SET isDeleted = 1, updatedAt = :now WHERE subscriptionId = :subscriptionId AND isDeleted = 0")
    suspend fun softDeleteBySubscription(subscriptionId: String, now: Long)
}

data class SubscriptionSourceCount(val subscriptionId: String, val count: Int)

@Dao
interface SourceSubscriptionDao {
    @Query("SELECT * FROM source_subscriptions WHERE isDeleted = 0 ORDER BY name")
    fun observeActive(): Flow<List<SourceSubscriptionEntity>>

    @Query("SELECT * FROM source_subscriptions WHERE isDeleted = 0")
    suspend fun getAllActive(): List<SourceSubscriptionEntity>

    @Query("SELECT * FROM source_subscriptions WHERE id = :id AND isDeleted = 0")
    suspend fun getById(id: String): SourceSubscriptionEntity?

    @Upsert
    suspend fun upsert(entity: SourceSubscriptionEntity)

    @Query("UPDATE source_subscriptions SET isDeleted = 1, updatedAt = :now WHERE id = :id")
    suspend fun softDelete(id: String, now: Long)
}

@Dao
interface SourceCheckResultDao {
    @Query("SELECT * FROM source_check_results")
    fun observeAll(): Flow<List<SourceCheckResultEntity>>

    @Query("SELECT * FROM source_check_results WHERE sourceId = :sourceId")
    suspend fun getBySourceId(sourceId: String): SourceCheckResultEntity?

    @Query("SELECT * FROM source_check_results WHERE sourceId IN (:sourceIds)")
    suspend fun getBySourceIds(sourceIds: List<String>): List<SourceCheckResultEntity>

    @Upsert
    suspend fun upsert(entity: SourceCheckResultEntity)

    @Query("DELETE FROM source_check_results WHERE sourceId IN (:sourceIds)")
    suspend fun deleteBySourceIds(sourceIds: List<String>)
}
