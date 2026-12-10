package com.yuejing.reader.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.yuejing.reader.core.datastore.di.ReaderSettingsStore
import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ReaderSettingsDataSource @Inject constructor(
    @ReaderSettingsStore private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<ReaderSettings> = dataStore.data.map(::readSettings)

    suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        dataStore.edit { preferences ->
            val updated = transform(readSettings(preferences))
            preferences[Keys.fontSizeSp] = updated.fontSizeSp
            preferences[Keys.lineHeightMultiplier] = updated.lineHeightMultiplier
            preferences[Keys.paragraphSpacingEm] = updated.paragraphSpacingEm
            preferences[Keys.letterSpacingEm] = updated.letterSpacingEm
            val margin = updated.horizontalMarginDp
            if (margin == null) {
                preferences.remove(Keys.horizontalMarginDp)
            } else {
                preferences[Keys.horizontalMarginDp] = margin
            }
            preferences[Keys.firstLineIndent] = updated.firstLineIndent
            preferences[Keys.justify] = updated.justify
            preferences[Keys.punctuationCompression] = updated.punctuationCompression
            preferences[Keys.fontWeight] = updated.fontWeight
            preferences[Keys.fontId] = updated.fontId
            preferences[Keys.colorPreset] = updated.colorPreset.name
            preferences[Keys.pageTurnMode] = updated.pageTurnMode.name
            preferences[Keys.localOverride] = updated.localOverride
        }
    }

    private fun readSettings(preferences: Preferences): ReaderSettings {
        val colorPresetName = preferences[Keys.colorPreset]
        val pageTurnModeName = preferences[Keys.pageTurnMode]
        return ReaderSettings(
            fontSizeSp = preferences[Keys.fontSizeSp] ?: defaults.fontSizeSp,
            lineHeightMultiplier = preferences[Keys.lineHeightMultiplier] ?: defaults.lineHeightMultiplier,
            paragraphSpacingEm = preferences[Keys.paragraphSpacingEm] ?: defaults.paragraphSpacingEm,
            letterSpacingEm = preferences[Keys.letterSpacingEm] ?: defaults.letterSpacingEm,
            horizontalMarginDp = preferences[Keys.horizontalMarginDp],
            firstLineIndent = preferences[Keys.firstLineIndent] ?: defaults.firstLineIndent,
            justify = preferences[Keys.justify] ?: defaults.justify,
            punctuationCompression = preferences[Keys.punctuationCompression] ?: defaults.punctuationCompression,
            fontWeight = preferences[Keys.fontWeight] ?: defaults.fontWeight,
            fontId = preferences[Keys.fontId] ?: defaults.fontId,
            colorPreset = ReaderColorPreset.entries.firstOrNull { it.name == colorPresetName }
                ?: defaults.colorPreset,
            pageTurnMode = PageTurnMode.entries.firstOrNull { it.name == pageTurnModeName }
                ?: defaults.pageTurnMode,
            localOverride = preferences[Keys.localOverride] ?: defaults.localOverride,
        )
    }

    private object Keys {
        val fontSizeSp = floatPreferencesKey("font_size_sp")
        val lineHeightMultiplier = floatPreferencesKey("line_height_multiplier")
        val paragraphSpacingEm = floatPreferencesKey("paragraph_spacing_em")
        val letterSpacingEm = floatPreferencesKey("letter_spacing_em")
        val horizontalMarginDp = floatPreferencesKey("horizontal_margin_dp")
        val firstLineIndent = booleanPreferencesKey("first_line_indent")
        val justify = booleanPreferencesKey("justify")
        val punctuationCompression = booleanPreferencesKey("punctuation_compression")
        val fontWeight = intPreferencesKey("font_weight")
        val fontId = stringPreferencesKey("font_id")
        val colorPreset = stringPreferencesKey("color_preset")
        val pageTurnMode = stringPreferencesKey("page_turn_mode")
        val localOverride = booleanPreferencesKey("local_override")
    }

    private companion object {
        val defaults = ReaderSettings()
    }
}
