package com.yuejing.reader.core.source

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable data class BookSource(
    val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String? = null,
    val bookSourceType: Int = 0,
    val enabled: Boolean = true,
    val header: String? = null,
    val loginUrl: String? = null,
    val searchUrl: String? = null,
    val exploreUrl: String? = null,
    val jsLib: String? = null,
    val customOrder: Int = 0,
    val weight: Int = 0,
    val ruleSearch: SearchRule? = null,
    val ruleBookInfo: BookInfoRule? = null,
    val ruleToc: TocRule? = null,
    val ruleContent: ContentRule? = null,
)
@Serializable data class SearchRule(val bookList: String? = null, val name: String? = null, val author: String? = null,
    val intro: String? = null, val kind: String? = null, val lastChapter: String? = null, val wordCount: String? = null,
    val bookUrl: String? = null, val coverUrl: String? = null)
@Serializable data class BookInfoRule(val init: String? = null, val name: String? = null, val author: String? = null,
    val intro: String? = null, val kind: String? = null, val lastChapter: String? = null, val wordCount: String? = null,
    val coverUrl: String? = null, val tocUrl: String? = null)
@Serializable data class TocRule(val chapterList: String? = null, val chapterName: String? = null,
    val chapterUrl: String? = null, val isVolume: String? = null, val nextTocUrl: String? = null)
@Serializable data class ContentRule(val content: String? = null, val nextContentUrl: String? = null,
    val replaceRegex: String? = null)

fun BookSource.hasJs(): Boolean {
    fun contains(element: JsonElement): Boolean = when (element) {
        is JsonObject -> element.values.any(::contains)
        is JsonArray -> element.any(::contains)
        is JsonPrimitive -> element.isString && JS_MARKER.containsMatchIn(element.content)
    }
    val fields = sourceJson.encodeToJsonElement(BookSource.serializer(), this).jsonObject
    return !jsLib.isNullOrBlank() || fields.any { (name, value) ->
        (name.startsWith("rule") || name.endsWith("Url") && name != "bookSourceUrl" || name == "header") && contains(value)
    }
}

fun BookSource.isSupported(): Boolean = bookSourceType == 0

data class ParsedSource(val source: BookSource, val rawJson: String)
data class SourceParseResult(val sources: List<ParsedSource>, val invalidCount: Int)

object BookSourceJson {
    fun parse(text: String): SourceParseResult {
        val root = parseRoot(text)
        val entries = when (root) {
            is JsonArray -> root
            is JsonObject -> listOf(root)
            else -> throw SourceException("导入书源失败：不是有效的书源 JSON")
        }
        val sources = entries.mapNotNull { entry ->
            try {
                ParsedSource(decodeEntry(entry), entry.toString())
            } catch (_: SourceException) {
                null
            }
        }
        return SourceParseResult(sources, entries.size - sources.size)
    }

    fun decode(rawJson: String): BookSource = decodeEntry(parseRoot(rawJson))

    private fun parseRoot(text: String): JsonElement = try {
        sourceJson.parseToJsonElement(text.trim().removePrefix("\uFEFF"))
    } catch (e: IllegalArgumentException) {
        throw SourceException("导入书源失败：不是有效的书源 JSON", e)
    }

    private fun decodeEntry(value: JsonElement): BookSource {
        val obj = value as? JsonObject ?: throw SourceException("导入书源失败：条目不是对象")
        for (key in listOf("bookSourceUrl", "bookSourceName")) {
            val field = obj[key] as? JsonPrimitive
            if (field == null || !field.isString || field.content.isBlank()) {
                throw SourceException("导入书源失败：缺少有效的 $key")
            }
        }
        try {
            val normalized = JsonObject(obj.mapValues { (key, value) ->
                when {
                    key in RULE_GROUPS && value is JsonPrimitive && value.isString && value.content.isNotBlank() ->
                        normalizeRuleGroup(sourceJson.parseToJsonElement(value.content))
                    key in RULE_GROUPS && value is JsonPrimitive && value.isString -> JsonNull
                    key in RULE_GROUPS -> normalizeRuleGroup(value)
                    key in STRING_FIELDS && (value is JsonObject || value is JsonArray) -> JsonPrimitive(value.toString())
                    else -> value
                }
            })
            return sourceJson.decodeFromJsonElement(BookSource.serializer(), normalized)
        } catch (e: IllegalArgumentException) {
            throw SourceException("导入书源失败：书源字段或规则格式无效", e)
        }
    }

    private fun normalizeRuleGroup(value: JsonElement): JsonElement =
        if (value is JsonObject) JsonObject(value.mapValues { (_, rule) ->
            if (rule is JsonNull || rule is JsonPrimitive && rule.isString) rule else JsonPrimitive(rule.toString())
        }) else value

    private val RULE_GROUPS = setOf("ruleSearch", "ruleBookInfo", "ruleToc", "ruleContent")
    private val STRING_FIELDS = setOf("header", "searchUrl", "loginUrl", "exploreUrl", "jsLib")
}

data class SearchResult(val name: String, val author: String, val bookUrl: String, val coverUrl: String?,
    val intro: String?, val kind: String?, val lastChapter: String?, val wordCount: String?)
data class BookDetail(val name: String, val author: String, val bookUrl: String, val tocUrl: String,
    val coverUrl: String?, val intro: String?, val kind: String?, val lastChapter: String?, val wordCount: String?)
data class TocChapter(val title: String, val url: String, val isVolume: Boolean)

enum class SourceHttpRequestOrigin {
    UNKNOWN,
    SEARCH_PRIMARY,
}

open class SourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A rule the engine needs is absent from the source JSON. Thrown only by the engine itself, never from scripts. */
class SourceRuleMissingException(message: String) : SourceException(message)

class SourceHttpException(
    val code: Int,
    message: String,
    val origin: SourceHttpRequestOrigin = SourceHttpRequestOrigin.UNKNOWN,
    val redirected: Boolean = false,
    cause: Throwable? = null,
) : SourceException(message, cause)

internal val sourceJson = Json { ignoreUnknownKeys = true }

/** Accepts single quotes, unquoted keys, trailing commas and comments, like hand-written source JSON. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private val lenientFormat = Json { isLenient = true; allowTrailingComma = true; allowComments = true }

internal object lenientJson {
    fun parseToJsonElement(text: String): JsonElement = lenientFormat.parseToJsonElement(doubleQuoted(text))

    /** kotlinx does not read single-quoted strings: rewrite them as double-quoted ones. */
    private fun doubleQuoted(text: String): String {
        if ('\'' !in text) return text
        val out = StringBuilder()
        var quote = '\u0000'
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                quote == '\'' && ch == '\\' && i + 1 < text.length && text[i + 1] == '\'' -> { out.append('\''); i++ }
                quote != '\u0000' && ch == '\\' && i + 1 < text.length -> { out.append(ch).append(text[++i]) }
                quote == '\'' && ch == '"' -> out.append("\\\"")
                quote == '\u0000' && (ch == '"' || ch == '\'') -> { quote = ch; out.append('"') }
                ch == quote -> { quote = '\u0000'; out.append('"') }
                else -> out.append(ch)
            }
            i++
        }
        return out.toString()
    }
}
private val JS_MARKER = Regex("@js:|<js>|\\{\\{", RegexOption.IGNORE_CASE)
