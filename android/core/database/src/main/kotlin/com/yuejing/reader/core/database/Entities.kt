package com.yuejing.reader.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.RemoteProtocol
import com.yuejing.reader.core.model.SourceType

@Entity(
    tableName = "books",
    indices = [Index(value = ["bookKey"], unique = true)],
)
data class BookEntity(
    @PrimaryKey
    val id: String,
    val bookKey: String,
    val title: String,
    val author: String,
    val sourceType: SourceType,
    val totalChapters: Int,
    val tocRegex: String?,
    val readStatus: ReadStatus,
    val groupId: String?,
    val isPinned: Boolean,
    val pinnedAt: Long?,
    val lastReadAt: Long?,
    val addedAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

@Entity(
    tableName = "book_files",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BookFileEntity(
    @PrimaryKey
    val bookId: String,
    val localFilePath: String,
    val charset: String?,
    val coverPath: String?,
    val fileSize: Long,
)

@Entity(tableName = "shelf_groups")
data class ShelfGroupEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val sortOrder: Int,
    val updatedAt: Long,
    val isDeleted: Boolean,
    @ColumnInfo(defaultValue = "0")
    val isPinned: Boolean,
    val pinnedAt: Long?,
)

@Entity(
    tableName = "chapters",
    indices = [Index(value = ["bookId", "chapterIndex"], unique = true)],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val bookId: String,
    val chapterIndex: Int,
    val title: String,
    val contentOffset: Long?,
    val contentLength: Long?,
    val globalCharStart: Long?,
    val sourceUrl: String?,
    val isCached: Boolean,
    val volumeTitle: String? = null,
    val href: String? = null,
)

@Entity(tableName = "reading_progress")
data class ReadingProgressEntity(
    @PrimaryKey
    val bookKey: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val globalCharOffset: Long?,
    val chapterTitle: String,
    val progressPercent: Float,
    val deviceId: String,
    val updatedAt: Long,
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey
    val id: String,
    val bookKey: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val globalCharOffset: Long?,
    val chapterTitle: String,
    val excerpt: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

@Entity(tableName = "highlight_notes")
data class HighlightNoteEntity(
    @PrimaryKey
    val id: String,
    val bookKey: String,
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val globalStartOffset: Long?,
    val globalEndOffset: Long?,
    val chapterTitle: String,
    val selectedText: String,
    val noteContent: String?,
    val colorHex: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

@Entity(
    tableName = "reading_sessions",
    indices = [Index(value = ["bookKey", "dateEpochDay", "deviceId"], unique = true)],
)
data class ReadingSessionEntity(
    @PrimaryKey
    val id: String,
    val bookKey: String,
    val dateEpochDay: Long,
    val durationSeconds: Long,
    val deviceId: String,
    val updatedAt: Long,
)

@Entity(tableName = "remote_libraries")
data class RemoteLibraryEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val protocol: RemoteProtocol,
    val baseUrl: String,
    val username: String?,
    val encryptedPassword: String?,
    val trustedCertSha256: String?,
    val lastSyncAt: Long?,
    val createdAt: Long,
)

@Entity(tableName = "book_sources", indices = [Index(value = ["url"], unique = true)])
data class BookSourceEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val url: String,
    val group: String?,
    val enabled: Boolean,
    val rawLegadoJson: String,
    val weight: Int,
    val subscriptionId: String?,
    val updatedAt: Long,
    val isDeleted: Boolean,
    val supported: Boolean,
    val hasJs: Boolean,
)

@Entity(tableName = "source_subscriptions")
data class SourceSubscriptionEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val url: String,
    val lastFetchedAt: Long?,
    val updatedAt: Long,
    val isDeleted: Boolean,
)

@Entity(tableName = "source_check_results")
data class SourceCheckResultEntity(
    @PrimaryKey
    val sourceId: String,
    val sourceHash: String,
    val status: String,
    val failedStep: String?,
    val errorCode: String?,
    val errorMessage: String?,
    val searchLatencyMs: Long?,
    val totalLatencyMs: Long?,
    val failureCount: Int,
    val checkedAt: Long,
    val countedAt: Long? = null,
    val recentStatuses: String? = null,
)

@Entity(
    tableName = "online_books",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class OnlineBookEntity(
    @PrimaryKey
    val bookId: String,
    val sourceId: String,
    val sourceUrl: String,
    val bookUrl: String,
    val tocUrl: String,
    val coverUrl: String?,
    val coverPath: String?,
    val intro: String?,
    val kind: String?,
    val lastChapter: String?,
    val tocUpdatedAt: Long,
    @ColumnInfo(defaultValue = "0")
    val newChapterCount: Int = 0,
)

@Entity(
    tableName = "book_metadata",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BookMetadataEntity(
    @PrimaryKey val bookId: String,
    val platform: String,
    val platformBookId: String,
    val intro: String?,
    val category: String?,
    val status: String?,
    val fetchedAt: Long,
    @ColumnInfo(defaultValue = "'web'") val provider: String = "web",
    val platformName: String? = null,
    val creditUrl: String? = null,
    val coverUrl: String? = null,
)
