package com.yuejing.reader.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        BookEntity::class,
        BookMetadataEntity::class,
        BookFileEntity::class,
        ShelfGroupEntity::class,
        ChapterEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
        HighlightNoteEntity::class,
        ReadingSessionEntity::class,
        RemoteLibraryEntity::class,
        BookSourceEntity::class,
        SourceSubscriptionEntity::class,
        OnlineBookEntity::class,
        SourceCheckResultEntity::class,
    ],
    version = 10,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = ResetLegacyFailures::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
    ],
)
@TypeConverters(DatabaseConverters::class)
abstract class YueJingDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookFileDao(): BookFileDao
    abstract fun shelfGroupDao(): ShelfGroupDao
    abstract fun chapterDao(): ChapterDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightNoteDao(): HighlightNoteDao
    abstract fun readingSessionDao(): ReadingSessionDao
    abstract fun remoteLibraryDao(): RemoteLibraryDao
    abstract fun bookSourceDao(): BookSourceDao
    abstract fun sourceSubscriptionDao(): SourceSubscriptionDao
    abstract fun onlineBookDao(): OnlineBookDao
    abstract fun sourceCheckResultDao(): SourceCheckResultDao
}

class ResetLegacyFailures : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("UPDATE source_check_results SET status='TEMPORARY', failureCount=0 WHERE status IN ('INVALID','SUSPECT')")
    }
}
