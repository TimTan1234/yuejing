package com.yuejing.reader.core.datastore.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ReaderSettingsStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class BookshelfPrefsStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppThemePrefsStore

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {
    @Provides
    @Singleton
    @ReaderSettingsStore
    fun provideReaderSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            context.preferencesDataStoreFile("reader_settings")
        }

    @Provides
    @Singleton
    @BookshelfPrefsStore
    fun provideBookshelfPreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            context.preferencesDataStoreFile("bookshelf_prefs")
        }

    @Provides
    @Singleton
    @AppThemePrefsStore
    fun provideAppThemePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            context.preferencesDataStoreFile("app_theme_prefs")
        }
}
