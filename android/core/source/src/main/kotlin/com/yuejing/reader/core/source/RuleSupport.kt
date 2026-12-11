package com.yuejing.reader.core.source

import com.jayway.jsonpath.JsonPath
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

internal class SourceState {
    val variables = HashMap<String, String>()
    var bookVariable = ""
    var sourceVariable = ""
    var keyword = ""
    var page = 1
    var book: BookDetail? = null
    var chapter: TocChapter? = null
    val foundBooks = HashMap<String, SearchResult>()
}

internal data class RuleFrame(val source: BookSource, val state: SourceState, val baseUrl: String, val result: Any? = null)

internal class PageValue(val text: String, val url: String, val code: Int = 200, val headers: Map<String, List<String>> = emptyMap()) {
    val document by lazy { Jsoup.parse(text, url) }
    val json by lazy { JsonPath.parse(text).json<Any>() }
}

internal fun Any?.ruleText(): String = when (this) {
    null -> ""
    is PageValue -> text
    is Element -> outerHtml()
    is List<*> -> joinToString("\n") { it.ruleText() }
    is Map<*, *> -> {
        fun jsonValue(value: Any?): kotlinx.serialization.json.JsonElement = when (value) {
            null -> kotlinx.serialization.json.JsonNull
            is Boolean -> kotlinx.serialization.json.JsonPrimitive(value)
            is Number -> kotlinx.serialization.json.JsonPrimitive(value)
            is Map<*, *> -> kotlinx.serialization.json.JsonObject(value.entries.associate { it.key.toString() to jsonValue(it.value) })
            is List<*> -> kotlinx.serialization.json.JsonArray(value.map(::jsonValue))
            else -> kotlinx.serialization.json.JsonPrimitive(value.toString())
        }
        jsonValue(this).toString()
    }
    else -> toString()
}

internal object HtmlText {
    fun plain(html: String): String {
        val body = Jsoup.parseBodyFragment(html).body()
        return buildString { appendNodes(body) }.lineSequence()
            .map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun StringBuilder.appendNodes(parent: Node) {
        for (node in parent.childNodes()) {
            when (node) {
                is TextNode -> append(node.wholeText)
                is Element -> when (node.normalName()) {
                    "script", "style" -> Unit
                    "br" -> append('\n')
                    "p", "div" -> {
                        append('\n')
                        appendNodes(node)
                        append('\n')
                    }
                    else -> appendNodes(node)
                }
            }
        }
    }
}

/** Find a delimiter outside selector brackets, object literals, and quoted strings. */
internal fun splitRule(text: String, separator: String): List<String> {
    val parts = ArrayList<String>()
    var start = 0
    var i = 0
    var quote = '\u0000'
    val nesting = ArrayDeque<Char>()
    while (i < text.length) {
        val ch = text[i]
        when {
            ch == '\\' && i + 1 < text.length -> i++
            quote != '\u0000' -> if (ch == quote) quote = '\u0000'
            ch == '\'' || ch == '"' || ch == '`' -> quote = ch
            nesting.isEmpty() && text.startsWith(separator, i) -> {
                parts.add(text.substring(start, i))
                i += separator.length
                start = i
                continue
            }
            ch == '[' -> nesting.addLast(']')
            ch == '(' -> nesting.addLast(')')
            ch == '{' -> nesting.addLast('}')
            ch == nesting.lastOrNull() -> nesting.removeLast()
        }
        i++
    }
    parts.add(text.substring(start))
    return parts
}

internal fun closingBrace(text: String, start: Int): Int {
    var depth = 1
    var quote = '\u0000'
    var i = start + 1
    while (i < text.length) {
        val ch = text[i]
        when {
            ch == '\\' -> i++
            quote != '\u0000' -> if (ch == quote) quote = '\u0000'
            ch == '\'' || ch == '"' || ch == '`' -> quote = ch
            ch == '{' -> depth++
            ch == '}' && --depth == 0 -> return i
        }
        i++
    }
    throw SourceException("规则中缺少右花括号")
}

/** Matches the contents of `{{...}}` that are rules rather than JavaScript. */
internal fun isInnerRule(expression: String): Boolean =
    expression.startsWith("@") && !expression.startsWith("@js:", true) || expression.startsWith("$.") || expression.startsWith("//")
