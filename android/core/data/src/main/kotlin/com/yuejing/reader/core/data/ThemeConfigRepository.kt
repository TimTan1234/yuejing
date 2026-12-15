package com.yuejing.reader.core.data

import com.yuejing.reader.core.datastore.AppThemeDataSource
import com.yuejing.reader.core.model.CustomThemeConfig
import com.yuejing.reader.core.model.ThemePreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class ThemeImportResult(
    val importedThemes: List<CustomThemeConfig>,
    val autoApplied: CustomThemeConfig?,
)

@Singleton
class ThemeConfigRepository @Inject constructor(
    private val dataSource: AppThemeDataSource,
) {
    val preferences: Flow<ThemePreferences> = dataSource.rawPreferences.map { raw ->
        val themes = ThemeConfigCodec.decodeStoredList(raw.savedThemesJson)
        val activeLight = raw.activeLightThemeName?.takeIf { name ->
            themes.any { !it.isNightTheme && it.themeName == name }
        }
        val activeDark = raw.activeDarkThemeName?.takeIf { name ->
            themes.any { it.isNightTheme && it.themeName == name }
        }
        ThemePreferences(
            savedThemes = themes,
            activeLightThemeName = activeLight,
            activeDarkThemeName = activeDark,
        )
    }

    /**
     * 解析并导入单个或多个自定义主题 JSON。
     * 同名且同日/夜类型的主题会被覆盖更新；当仅导入 1 个主题时自动设为对应日/夜槽位的当前主题。
     */
    suspend fun importFromJson(rawJson: String): Result<ThemeImportResult> {
        val parsed = ThemeConfigCodec.parse(rawJson).getOrElse { return Result.failure(it) }
        val autoApplied = parsed.singleOrNull()
        dataSource.update { current ->
            val existing = ThemeConfigCodec.decodeStoredList(current.savedThemesJson)
            val merged = LinkedHashMap<String, CustomThemeConfig>(existing.size + parsed.size)
            existing.forEach { merged[it.storageKey] = it }
            parsed.forEach { merged[it.storageKey] = it }

            var nextLight = current.activeLightThemeName
            var nextDark = current.activeDarkThemeName
            if (autoApplied != null) {
                if (autoApplied.isNightTheme) {
                    nextDark = autoApplied.themeName
                } else {
                    nextLight = autoApplied.themeName
                }
            }
            current.copy(
                savedThemesJson = ThemeConfigCodec.encodeListCompact(merged.values.toList()),
                activeLightThemeName = nextLight,
                activeDarkThemeName = nextDark,
            )
        }
        return Result.success(ThemeImportResult(importedThemes = parsed, autoApplied = autoApplied))
    }

    suspend fun selectLightTheme(themeName: String?) {
        dataSource.update { it.copy(activeLightThemeName = themeName) }
    }

    suspend fun selectDarkTheme(themeName: String?) {
        dataSource.update { it.copy(activeDarkThemeName = themeName) }
    }

    suspend fun deleteTheme(themeName: String, isNightTheme: Boolean) {
        dataSource.update { current ->
            val existing = ThemeConfigCodec.decodeStoredList(current.savedThemesJson)
            val remaining = existing.filterNot {
                it.themeName == themeName && it.isNightTheme == isNightTheme
            }
            val nextLight = if (!isNightTheme && current.activeLightThemeName == themeName) {
                null
            } else {
                current.activeLightThemeName
            }
            val nextDark = if (isNightTheme && current.activeDarkThemeName == themeName) {
                null
            } else {
                current.activeDarkThemeName
            }
            current.copy(
                savedThemesJson = if (remaining.isEmpty()) {
                    null
                } else {
                    ThemeConfigCodec.encodeListCompact(remaining)
                },
                activeLightThemeName = nextLight,
                activeDarkThemeName = nextDark,
            )
        }
    }

    fun exportThemeJson(config: CustomThemeConfig): String =
        ThemeConfigCodec.encodeSingle(config)
}
