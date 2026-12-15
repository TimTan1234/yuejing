package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.CustomThemeConfig
import com.yuejing.reader.core.model.ThemeColorHex
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * 兼容「阅读 / Legado」主题 JSON 的编解码器，支持单个对象 `{...}` 或数组 `[{...}]`。
 */
object ThemeConfigCodec {

    private val parserJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val exportJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    private val compactJson = Json {
        encodeDefaults = true
    }

    @Serializable
    private data class ThemeConfigDto(
        val accentColor: String? = null,
        val backgroundColor: String? = null,
        val bottomBackground: String? = null,
        val isNightTheme: Boolean = false,
        val primaryColor: String? = null,
        val themeName: String? = null,
    )

    fun parse(rawJson: String): Result<List<CustomThemeConfig>> {
        val trimmed = rawJson.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入主题 JSON 配置"))
        }

        val element = runCatching { parserJson.parseToJsonElement(trimmed) }
            .getOrElse {
                return Result.failure(IllegalArgumentException("JSON 格式不正确，请检查引号与括号"))
            }

        val dtos = when (element) {
            is JsonObject -> {
                val dto = runCatching { parserJson.decodeFromJsonElement<ThemeConfigDto>(element) }
                    .getOrElse {
                        return Result.failure(IllegalArgumentException("主题字段类型不正确"))
                    }
                listOf(dto)
            }
            is JsonArray -> {
                if (element.isEmpty()) {
                    return Result.failure(IllegalArgumentException("主题列表为空"))
                }
                element.mapIndexed { index, item ->
                    if (item !is JsonObject) {
                        return Result.failure(IllegalArgumentException("第 ${index + 1} 项不是有效的主题对象"))
                    }
                    runCatching { parserJson.decodeFromJsonElement<ThemeConfigDto>(item) }
                        .getOrElse {
                            return Result.failure(IllegalArgumentException("第 ${index + 1} 项主题字段类型不正确"))
                        }
                }
            }
            else -> {
                return Result.failure(IllegalArgumentException("请提供主题 JSON 对象 {...} 或数组 [...]"))
            }
        }

        val deduplicated = LinkedHashMap<String, CustomThemeConfig>(dtos.size)
        dtos.forEachIndexed { index, dto ->
            val validated = validateDto(dto, index, dtos.size > 1)
                .getOrElse { return Result.failure(it) }
            deduplicated[validated.storageKey] = validated
        }

        return Result.success(deduplicated.values.toList())
    }

    fun encodeSingle(config: CustomThemeConfig): String =
        exportJson.encodeToString(config.toDto())

    fun encodeListCompact(configs: List<CustomThemeConfig>): String =
        compactJson.encodeToString(configs.map { it.toDto() })

    fun decodeStoredList(raw: String?): List<CustomThemeConfig> {
        if (raw.isNullOrBlank()) return emptyList()
        return parse(raw).getOrDefault(emptyList())
    }

    private fun validateDto(
        dto: ThemeConfigDto,
        index: Int,
        isBatch: Boolean,
    ): Result<CustomThemeConfig> {
        val prefix = if (isBatch) "第 ${index + 1} 个主题：" else ""
        val name = dto.themeName?.trim().orEmpty()
        if (name.isEmpty()) {
            return Result.failure(IllegalArgumentException("${prefix}缺少 themeName 名称"))
        }

        val primary = parseRequiredColor(dto.primaryColor, "primaryColor", prefix)
            .getOrElse { return Result.failure(it) }
        val accent = parseRequiredColor(dto.accentColor, "accentColor", prefix)
            .getOrElse { return Result.failure(it) }
        val background = parseRequiredColor(dto.backgroundColor, "backgroundColor", prefix)
            .getOrElse { return Result.failure(it) }
        val bottomRaw = dto.bottomBackground?.takeIf { it.isNotBlank() } ?: dto.backgroundColor
        val bottom = parseRequiredColor(bottomRaw, "bottomBackground", prefix)
            .getOrElse { return Result.failure(it) }

        return Result.success(
            CustomThemeConfig(
                themeName = name,
                isNightTheme = dto.isNightTheme,
                primaryColor = primary,
                accentColor = accent,
                backgroundColor = background,
                bottomBackground = bottom,
            ),
        )
    }

    private fun parseRequiredColor(
        raw: String?,
        fieldName: String,
        prefix: String,
    ): Result<String> {
        if (raw.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("${prefix}缺少 $fieldName 颜色字段"))
        }
        val normalized = ThemeColorHex.normalize(raw)
            ?: return Result.failure(IllegalArgumentException("${prefix}$fieldName 色值无效：$raw"))
        return Result.success(normalized)
    }

    private fun CustomThemeConfig.toDto(): ThemeConfigDto = ThemeConfigDto(
        accentColor = accentColor,
        backgroundColor = backgroundColor,
        bottomBackground = bottomBackground,
        isNightTheme = isNightTheme,
        primaryColor = primaryColor,
        themeName = themeName,
    )
}
