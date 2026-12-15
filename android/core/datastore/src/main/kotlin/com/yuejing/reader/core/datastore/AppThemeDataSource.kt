package com.yuejing.reader.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.yuejing.reader.core.datastore.di.AppThemePrefsStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class RawThemePreferences(
    val savedThemesJson: String? = null,
    val activeLightThemeName: String? = null,
    val activeDarkThemeName: String? = null,
)

@Singleton
class AppThemeDataSource @Inject constructor(
    @AppThemePrefsStore private val dataStore: DataStore<Preferences>,
) {
    val rawPreferences: Flow<RawThemePreferences> = dataStore.data.map { prefs ->
        RawThemePreferences(
            savedThemesJson = prefs[Keys.savedThemesJson],
            activeLightThemeName = prefs[Keys.activeLightThemeName],
            activeDarkThemeName = prefs[Keys.activeDarkThemeName],
        )
    }

    suspend fun update(transform: (RawThemePreferences) -> RawThemePreferences) {
        dataStore.edit { prefs ->
            val current = RawThemePreferences(
                savedThemesJson = prefs[Keys.savedThemesJson],
                activeLightThemeName = prefs[Keys.activeLightThemeName],
                activeDarkThemeName = prefs[Keys.activeDarkThemeName],
            )
            val updated = transform(current)
            if (updated.savedThemesJson.isNullOrBlank()) {
                prefs.remove(Keys.savedThemesJson)
            } else {
                prefs[Keys.savedThemesJson] = updated.savedThemesJson
            }
            if (updated.activeLightThemeName.isNullOrBlank()) {
                prefs.remove(Keys.activeLightThemeName)
            } else {
                prefs[Keys.activeLightThemeName] = updated.activeLightThemeName
            }
            if (updated.activeDarkThemeName.isNullOrBlank()) {
                prefs.remove(Keys.activeDarkThemeName)
            } else {
                prefs[Keys.activeDarkThemeName] = updated.activeDarkThemeName
            }
        }
    }

    private object Keys {
        val savedThemesJson = stringPreferencesKey("saved_themes_json")
        val activeLightThemeName = stringPreferencesKey("active_light_theme_name")
        val activeDarkThemeName = stringPreferencesKey("active_dark_theme_name")
    }
}
