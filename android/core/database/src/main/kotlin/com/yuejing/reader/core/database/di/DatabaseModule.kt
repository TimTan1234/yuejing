package com.yuejing.reader.core.database.di

import android.content.Context
import androidx.room.Room
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookmarkDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.HighlightNoteDao
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.ReadingProgressDao
import com.yuejing.reader.core.database.ReadingSessionDao
import com.yuejing.reader.core.database.RemoteLibraryDao
import com.yuejing.reader.core.database.ShelfGroupDao
import com.yuejing.reader.core.database.SourceCheckResultDao
import com.yuejing.reader.core.database.SourceSubscriptionDao
import com.yuejing.reader.core.database.YueJingDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): YueJingDatabase =
        Room.databaseBuilder(context, YueJingDatabase::class.java, "yuejing.db").build()

    @Provides
    fun provideBookDao(database: YueJingDatabase): BookDao =
        database.bookDao()

    @Provides
    fun provideBookFileDao(database: YueJingDatabase): BookFileDao =
        database.bookFileDao()

    @Provides
    fun provideShelfGroupDao(database: YueJingDatabase): ShelfGroupDao =
        database.shelfGroupDao()

    @Provides
    fun provideChapterDao(database: YueJingDatabase): ChapterDao =
        database.chapterDao()

    @Provides
    fun provideReadingProgressDao(database: YueJingDatabase): ReadingProgressDao =
        database.readingProgressDao()

    @Provides
    fun provideBookmarkDao(database: YueJingDatabase): BookmarkDao =
        database.bookmarkDao()

    @Provides
    fun provideHighlightNoteDao(database: YueJingDatabase): HighlightNoteDao =
        database.highlightNoteDao()

    @Provides
    fun provideReadingSessionDao(database: YueJingDatabase): ReadingSessionDao =
        database.readingSessionDao()

    @Provides
    fun provideRemoteLibraryDao(database: YueJingDatabase): RemoteLibraryDao =
        database.remoteLibraryDao()

    @Provides
    fun provideBookSourceDao(database: YueJingDatabase): BookSourceDao =
        database.bookSourceDao()

    @Provides
    fun provideSourceSubscriptionDao(database: YueJingDatabase): SourceSubscriptionDao =
        database.sourceSubscriptionDao()

    @Provides
    fun provideOnlineBookDao(database: YueJingDatabase): OnlineBookDao =
        database.onlineBookDao()

    @Provides
    fun provideSourceCheckResultDao(database: YueJingDatabase): SourceCheckResultDao =
        database.sourceCheckResultDao()
}
