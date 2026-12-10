package com.yuejing.reader.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.yuejing.reader.core.datastore.di.BookshelfPrefsStore
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Per-device id, generated once. Lives in the bookshelf prefs file, which is never synced. */
class DeviceIdDataSource @Inject constructor(
    @BookshelfPrefsStore private val dataStore: DataStore<Preferences>,
) {
    suspend fun get(): String =
        dataStore.data.first()[DEVICE_ID]
            ?: dataStore.edit { it[DEVICE_ID] = it[DEVICE_ID] ?: UUID.randomUUID().toString() }[DEVICE_ID]!!

    private companion object {
        val DEVICE_ID = stringPreferencesKey("device_id")
    }
}
