package com.yuejing.reader.core.model

/**
 * 兼容「阅读 / Legado」JSON 格式的应用自定义主题配置。
 *
 * 色值均规范化为 `#aarrggbb`（8 位小写十六进制）。
 */
data class CustomThemeConfig(
    val themeName: String,
    val isNightTheme: Boolean,
    val primaryColor: String,
    val accentColor: String,
    val backgroundColor: String,
    val bottomBackground: String,
) {
    val storageKey: String
        get() = "${if (isNightTheme) "night" else "day"}:$themeName"
}

data class ThemePreferences(
    val savedThemes: List<CustomThemeConfig> = emptyList(),
    val activeLightThemeName: String? = null,
    val activeDarkThemeName: String? = null,
) {
    fun lightThemes(): List<CustomThemeConfig> = savedThemes.filter { !it.isNightTheme }

    fun darkThemes(): List<CustomThemeConfig> = savedThemes.filter { it.isNightTheme }

    fun activeLightTheme(): CustomThemeConfig? {
        val target = activeLightThemeName ?: return null
        return savedThemes.firstOrNull { !it.isNightTheme && it.themeName == target }
    }

    fun activeDarkTheme(): CustomThemeConfig? {
        val target = activeDarkThemeName ?: return null
        return savedThemes.firstOrNull { it.isNightTheme && it.themeName == target }
    }

    fun activeTheme(isDark: Boolean): CustomThemeConfig? =
        if (isDark) activeDarkTheme() else activeLightTheme()
}

object ThemeColorHex {
    /**
     * 解析 `#RRGGBB`、`#AARRGGBB`（或省略 `#`）为 32 位无符号 ARGB 值。
     */
    fun parseArgb(raw: String): Long? {
        val cleaned = raw.trim().removePrefix("#")
        val normalized = when (cleaned.length) {
            6 -> "ff$cleaned"
            8 -> cleaned
            else -> return null
        }
        val parsed = normalized.toLongOrNull(16) ?: return null
        return parsed and 0xFFFFFFFFL
    }

    /**
     * 将色值规范化为 `#aarrggbb` 格式；非法输入返回 null。
     */
    fun normalize(raw: String): String? {
        val argb = parseArgb(raw) ?: return null
        return "#" + argb.toString(16).padStart(8, '0')
    }
}
