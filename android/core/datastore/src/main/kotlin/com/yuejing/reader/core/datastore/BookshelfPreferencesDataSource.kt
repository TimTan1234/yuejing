package com.yuejing.reader.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.yuejing.reader.core.datastore.di.BookshelfPrefsStore
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.ShelfViewMode
import com.yuejing.reader.core.model.ShelfWallpaper
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class BookshelfPreferencesDataSource @Inject constructor(
    @BookshelfPrefsStore private val dataStore: DataStore<Preferences>,
) {
    val viewMode: Flow<ShelfViewMode> = dataStore.data.map { preferences ->
        val name = preferences[VIEW_MODE]
        ShelfViewMode.entries.firstOrNull { it.name == name } ?: ShelfViewMode.GRID
    }.distinctUntilChanged()

    val sortOrder: Flow<ShelfSortOrder> = dataStore.data.map { preferences ->
        val name = preferences[SORT_ORDER]
        ShelfSortOrder.entries.firstOrNull { it.name == name } ?: ShelfSortOrder.RECENT_READ
    }.distinctUntilChanged()

    val wallpaper: Flow<ShelfWallpaper> = dataStore.data.map { preferences ->
        val name = preferences[WALLPAPER]
        ShelfWallpaper.entries.firstOrNull { it.name == name } ?: ShelfWallpaper.STARLIGHT
    }.distinctUntilChanged()

    suspend fun setViewMode(mode: ShelfViewMode) {
        dataStore.edit { it[VIEW_MODE] = mode.name }
    }

    suspend fun setSortOrder(order: ShelfSortOrder) {
        dataStore.edit { it[SORT_ORDER] = order.name }
    }

    suspend fun setWallpaper(wallpaper: ShelfWallpaper) {
        dataStore.edit { it[WALLPAPER] = wallpaper.name }
    }

    private companion object {
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val WALLPAPER = stringPreferencesKey("shelf_wallpaper")
    }
}
