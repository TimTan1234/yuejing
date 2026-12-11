package com.yuejing.reader.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.yuejing.reader.core.datastore.di.BookshelfPrefsStore
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** SHA-256 of the builtin.json asset last imported. Lives in the never-synced bookshelf prefs file. */
class BuiltinSourceDataSource @Inject constructor(
    @BookshelfPrefsStore private val dataStore: DataStore<Preferences>,
) {
    suspend fun getHash(): String? = dataStore.data.first()[BUILTIN_HASH]

    suspend fun setHash(hash: String) {
        dataStore.edit { it[BUILTIN_HASH] = hash }
    }

    private companion object {
        val BUILTIN_HASH = stringPreferencesKey("builtin_sources_sha256")
    }
}
