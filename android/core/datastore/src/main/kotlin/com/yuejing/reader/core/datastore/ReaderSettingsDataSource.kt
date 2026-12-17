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
import com.yuejing.reader.core.model.TapAction
import com.yuejing.reader.core.model.TapZoneMode
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ReaderSettingsDataSource @Inject constructor(
    @ReaderSettingsStore private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<ReaderSettings> = dataStore.data.map(::readSettings)

    suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        dataStore.edit { preferences ->
            val current = readSettings(preferences)
            val updated = transform(current)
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
            preferences[Keys.keepScreenOn] = updated.keepScreenOn
            preferences[Keys.pullBookmark] = updated.pullBookmark
            preferences[Keys.volumeKeyTurn] = updated.volumeKeyTurn
            preferences[Keys.volumeKeyReversed] = updated.volumeKeyReversed
            preferences[Keys.tapZoneMode] = updated.tapZoneMode.name
            val grid = updated.customTapGrid.takeIf { it.isValidTapGrid() } ?: current.customTapGrid
            preferences[Keys.customTapGrid] = grid.joinToString(",") { it.name }
            preferences[Keys.lastLightPreset] = updated.lastLightPreset.name
        }
    }

    private fun readSettings(preferences: Preferences): ReaderSettings {
        val colorPresetName = preferences[Keys.colorPreset]
        val pageTurnModeName = preferences[Keys.pageTurnMode]
        val stored = preferences.asMap()
        val tapZoneModeName = stored[Keys.tapZoneMode] as? String
        val lastLightPresetName = stored[Keys.lastLightPreset] as? String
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
            keepScreenOn = stored[Keys.keepScreenOn] as? Boolean ?: defaults.keepScreenOn,
            pullBookmark = stored[Keys.pullBookmark] as? Boolean ?: defaults.pullBookmark,
            volumeKeyTurn = stored[Keys.volumeKeyTurn] as? Boolean ?: defaults.volumeKeyTurn,
            volumeKeyReversed = stored[Keys.volumeKeyReversed] as? Boolean ?: defaults.volumeKeyReversed,
            tapZoneMode = TapZoneMode.entries.firstOrNull { it.name == tapZoneModeName }
                ?: defaults.tapZoneMode,
            customTapGrid = readTapGrid(stored[Keys.customTapGrid] as? String),
            lastLightPreset = ReaderColorPreset.entries.firstOrNull { it.name == lastLightPresetName }
                ?: defaults.lastLightPreset,
        )
    }

    private fun readTapGrid(value: String?): List<TapAction> {
        val names = value?.split(',') ?: return defaults.customTapGrid
        val grid = names.map { name ->
            TapAction.entries.firstOrNull { it.name == name } ?: return defaults.customTapGrid
        }
        return if (grid.isValidTapGrid()) grid else defaults.customTapGrid
    }

    private fun List<TapAction>.isValidTapGrid(): Boolean = size == 9 && TapAction.MENU in this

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
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val pullBookmark = booleanPreferencesKey("pull_bookmark")
        val volumeKeyTurn = booleanPreferencesKey("volume_key_turn")
        val volumeKeyReversed = booleanPreferencesKey("volume_key_reversed")
        val tapZoneMode = stringPreferencesKey("tap_zone_mode")
        val customTapGrid = stringPreferencesKey("custom_tap_grid")
        val lastLightPreset = stringPreferencesKey("last_light_preset")
    }

    private companion object {
        val defaults = ReaderSettings()
    }
}
