package com.yuejing.reader.core.source

import com.jayway.jsonpath.JsonPath
import com.jayway.jsonpath.PathNotFoundException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import org.seimicrawler.xpath.JXDocument

internal class AnalyzeRule(private val js: (String, RuleFrame) -> Any?) {
    fun values(rule: String?, frame: RuleFrame, nodes: Boolean = false): List<Any> =
        if (rule.isNullOrBlank()) emptyList() else evaluate(rule.trim(), frame, nodes).filterNot { it is String && it.isBlank() }

    fun text(rule: String?, frame: RuleFrame): String? =
        values(rule, frame).joinToString("\n") { value ->
            if (value is Element) value.text() else value.ruleText()
        }.trim().takeIf { it.isNotEmpty() }

    fun replace(text: String, rule: String, frame: RuleFrame? = null): String {
        val expression = rule.removePrefix("##")
        val firstOnly = expression.endsWith("###")
        val parts = expression.removeSuffix(if (firstOnly) "###" else "").split("##", limit = 2)
        val regex = Regex(templates(parts[0], frame, Regex::escape))
        val replacement = templates(parts.getOrElse(1) { "" }, frame, Regex::escapeReplacement)
        return if (firstOnly) regex.replaceFirst(text, replacement) else regex.replace(text, replacement)
    }

    /** Substitutes `{{...}}` in a replacement rule; values are escaped so they match or insert literally. */
    private fun templates(text: String, frame: RuleFrame?, escape: (String) -> String): String {
        if (frame == null || !text.contains("{{")) return text
        return buildString {
            var cursor = 0
            var start = text.indexOf("{{")
            while (start >= 0) {
                val end = closingBrace(text, start)
                val expression = text.substring(start + 2, end - 1)
                val value = if (isInnerRule(expression.trim())) text(expression.trim(), frame).orEmpty() else js(expression, frame).ruleText()
                append(text, cursor, start).append(escape(value))
                cursor = end + 1
                start = text.indexOf("{{", cursor)
            }
            append(text, cursor, text.length)
        }
    }

    private fun evaluate(rule: String, frame: RuleFrame, nodes: Boolean): List<Any> {
        if (rule.isBlank()) return listOfNotNull(frame.result)
        if (rule.startsWith("-") && nodes) return evaluate(rule.substring(1).trim(), frame, nodes).asReversed()
        if (rule.startsWith("@js:", ignoreCase = true)) {
            val body = rule.substring(4)
            val trailingReplace = splitRule(body, "\n##")
            return if (trailingReplace.size > 1) {
                flatten(js(trailingReplace.first(), frame)).map {
                    replace(it.ruleText(), trailingReplace.drop(1).joinToString("##"), frame)
                }
            } else {
                flatten(js(body, frame))
            }
        }

        val blockStart = rule.indexOf("<js>", ignoreCase = true)
        if (blockStart >= 0) {
            val end = rule.indexOf("</js>", startIndex = blockStart + 4, ignoreCase = true)
            if (end < 0) throw SourceException("JS 规则缺少 </js>")
            val prefix = rule.substring(0, blockStart).trim()
            val before = if (prefix.isEmpty()) frame.result else evaluate(prefix, frame, nodes).unwrap(nodes)
            val result = js(rule.substring(blockStart + 4, end), frame.copy(result = before))
            val suffix = rule.substring(end + 5).trim().removePrefix("@@")
            return if (suffix.isEmpty()) flatten(result) else evaluate(suffix, frame.copy(result = result), nodes)
        }

        val inlineJs = splitRule(rule, "@js:")
        if (inlineJs.size > 1) {
            val result = evaluate(inlineJs.first().trim(), frame, nodes).unwrap(nodes)
            return flatten(js(inlineJs.drop(1).joinToString("@js:"), frame.copy(result = result)))
        }

        val puts = removePuts(rule, frame)
        if (puts != rule) return evaluate(puts.trim(), frame, nodes)

        val replacement = splitRule(rule, "##")
        if (replacement.size > 1) {
            return evaluate(replacement.first().trim(), frame, nodes).map {
                replace(it.ruleText(), replacement.drop(1).joinToString("##"), frame)
            }
        }

        for (operator in listOf("||", "&&", "%%")) {
            val parts = splitRule(rule, operator)
            if (parts.size == 1) continue
            if (operator == "||") {
                for (part in parts) {
                    val items = evaluate(part.trim(), frame, nodes).filterNot { it is String && it.isBlank() }
                    if (items.isNotEmpty()) return items
                }
                return emptyList()
            }
            val lists = parts.map { evaluate(it.trim(), frame, nodes) }
            return if (operator == "&&") lists.flatten() else buildList {
                for (i in 0 until lists.maxOf { it.size }) {
                    for (list in lists) list.getOrNull(i)?.let(::add)
                }
            }
        }

        val rendered = expand(rule, frame)
        if (rendered !== rule) return flatten(rendered)
        return when {
            rule.startsWith("@json:", ignoreCase = true) -> jsonPath(rule.substring(6), frame.result)
            rule.startsWith("\$.") || rule.startsWith("\$[") || rule == "\$" -> jsonPath(rule, frame.result)
            rule.startsWith("@xpath:", ignoreCase = true) -> xpath(rule.substring(7), frame.result)
            rule.startsWith("/") -> xpath(rule, frame.result)
            rule.startsWith("@css:", ignoreCase = true) -> css(rule.substring(5), frame.result, nodes)
            else -> defaultRule(rule.removePrefix("@@"), frame.result, nodes)
        }
    }

    private fun removePuts(rule: String, frame: RuleFrame): String {
        var from = 0
        var marker = rule.indexOf("@put:{")
        if (marker < 0) return rule
        return buildString {
            while (marker >= 0) {
                append(rule, from, marker)
                val open = marker + 5
                val end = closingBrace(rule, open)
                val objectText = rule.substring(open, end + 1)
                val parsed = try {
                    lenientJson.parseToJsonElement(objectText) as? JsonObject
                } catch (_: IllegalArgumentException) {
                    null
                }
                val entries = parsed?.entries?.map { (key, value) ->
                    key to ((value as? JsonPrimitive)?.content ?: value.toString())
                } ?: splitRule(objectText.substring(1, objectText.length - 1), ",").map { entry ->
                    val pair = splitRule(entry, ":")
                    if (pair.size < 2) throw SourceException("@put 规则缺少变量值")
                    pair.first().trim().trim('"', '\'') to pair.drop(1).joinToString(":").trim()
                }
                for ((key, value) in entries) frame.state.variables[key] = text(value, frame).orEmpty()
                from = end + 1
                marker = rule.indexOf("@put:{", from)
            }
            append(rule, from, rule.length)
        }
    }

    private fun expand(rule: String, frame: RuleFrame): Any? {
        var marker = INSERTION.find(rule) ?: return rule
        val expanded = StringBuilder()
        var cursor = 0
        while (true) {
            val start = marker.range.first
            val open = if (marker.value.startsWith('@')) start + 5 else start
            val end = closingBrace(rule, open)
            val value = when (marker.value) {
                "@get:{" -> frame.state.variables[rule.substring(open + 1, end).trim()].orEmpty()
                "{{" -> rule.substring(open + 2, end - 1).let {
                    if (isInnerRule(it.trim())) evaluate(it.trim(), frame, false).unwrap() else js(it, frame)
                }
                else -> jsonPath(rule.substring(open + 1, end), frame.result).unwrap()
            }
            if (start == 0 && end == rule.lastIndex) return value
            expanded.append(rule, cursor, start).append(value.ruleText())
            cursor = end + 1
            marker = INSERTION.find(rule, cursor) ?: break
        }
        return expanded.append(rule, cursor, rule.length).toString()
    }

    private fun jsonPath(rule: String, result: Any?): List<Any> {
        if (result == null) return emptyList()
        return try {
            val value = when (result) {
                is PageValue -> result.json
                is String -> JsonPath.parse(result).json<Any>()
                else -> result
            }
            flatten(JsonPath.read<Any?>(value, rule.trim()))
        } catch (_: PathNotFoundException) {
            emptyList()
        }
    }

    private fun xpath(rule: String, result: Any?): List<Any> = elements(result).flatMap {
        val doc = if (it is org.jsoup.nodes.Document) JXDocument.create(it) else JXDocument.create(Elements(it))
        doc.sel(rule.trim()).filterNotNull()
    }

    private fun css(rule: String, result: Any?, nodes: Boolean): List<Any> {
        val parts = splitRule(rule, "@")
        val selector = parts.first().trim()
        val selected = if (selector.isEmpty()) elements(result) else elements(result).flatMap { it.select(selector) }
        return if (parts.size > 1) extract(selected, parts.last().trim()) else finish(selected, nodes)
    }

    private fun defaultRule(rule: String, result: Any?, nodes: Boolean): List<Any> {
        val parts = splitRule(rule, "@").filter { it.isNotBlank() }
        var selected = elements(result)
        for ((index, part) in parts.withIndex()) {
            val segment = part.trim()
            val (base, picks) = splitIndex(segment)
            val typed = TYPED.matchEntire(base)
            val isSelector = typed != null || picks != null
            if (!isSelector && index == parts.lastIndex && (!nodes || segment in OUTPUTS)) {
                return extract(selected, segment)
            }
            selected = selected.flatMap { element ->
                val candidates: List<Element> = if (typed == null) element.select(base) else {
                    val name = typed.groupValues[2]
                    when (typed.groupValues[1].ifEmpty { "children" }) {
                        "class" -> element.getElementsByClass(name)
                        "id" -> listOfNotNull(element.getElementById(name))
                        "tag" -> element.getElementsByTag(name)
                        "text" -> element.getElementsContainingOwnText(name)
                        else -> element.children()
                    }
                }
                picks?.let { indexElements(candidates, it) } ?: candidates
            }
        }
        return finish(selected, nodes)
    }

    /** Index suffix of a default-syntax segment: `.N`, `.N:M`, `!N`, `!N:M`, `[N,M]`, `[N:M:S]`, `[!N]`. */
    private class Picks(val exclude: Boolean, val items: List<List<Int?>>, val range: Boolean)

    private fun splitIndex(segment: String): Pair<String, Picks?> {
        if (segment.endsWith("]")) {
            val open = segment.lastIndexOf('[')
            if (open >= 0 && BRACKET_INDEX.matches(segment.substring(open + 1, segment.length - 1))) {
                var body = segment.substring(open + 1, segment.length - 1).trim()
                val exclude = body.startsWith("!")
                if (exclude) body = body.substring(1)
                val items = body.split(',').filter { it.isNotBlank() }.map { item ->
                    item.split(':').map { it.trim().takeIf { value -> value.isNotEmpty() }?.toIntOrNull()
                        ?: if (it.isBlank()) null else throw SourceException("无效的元素索引：$it") }
                }
                return segment.substring(0, open) to Picks(exclude, items, range = true)
            }
        }
        val match = TRAILING_INDEX.find(segment) ?: return segment to null
        val items = match.groupValues[2].split(':').map { listOf(it.toInt()) }
        return segment.substring(0, match.range.first) to Picks(match.groupValues[1] == "!", items, range = false)
    }

    private fun indexElements(elements: List<Element>, picks: Picks): List<Element> {
        val size = elements.size
        fun at(value: Int) = if (value < 0) size + value else value
        val chosen = LinkedHashSet<Int>()
        for (item in picks.items) {
            if (!picks.range || item.size == 1 && item[0] != null) {
                chosen.add(at(item[0] ?: continue))
            } else {
                val start = at(item.getOrNull(0) ?: 0)
                val end = at(item.getOrNull(1) ?: (size - 1))
                val step = maxOf(1, Math.abs(item.getOrNull(2) ?: 1))
                if (start <= end) for (i in start..end step step) chosen.add(i)
                else for (i in start downTo end step step) chosen.add(i)
            }
        }
        return if (picks.exclude) elements.filterIndexed { index, _ -> index !in chosen }
            else chosen.mapNotNull(elements::getOrNull)
    }

    private fun extract(elements: List<Element>, output: String): List<Any> = when (output) {
        "text" -> elements.map { it.text() }
        "textNodes" -> elements.flatMap { it.textNodes().map { node -> node.text().trim() } }
        "ownText" -> elements.map { it.ownText() }
        "html" -> elements.map { it.html() }
        "all" -> elements.map { it.outerHtml() }
        else -> elements.mapNotNull { if (it.hasAttr(output)) it.attr(output) else null }
    }

    private fun elements(value: Any?): List<Element> = when (value) {
        is PageValue -> listOf(value.document)
        is Element -> listOf(value)
        is String -> listOf(Jsoup.parse(value))
        is List<*> -> value.flatMap(::elements)
        else -> emptyList()
    }

    private fun finish(elements: List<Element>, nodes: Boolean): List<Any> =
        if (nodes) elements else elements.map { it.text() }

    private fun flatten(value: Any?): List<Any> = when (value) {
        is Iterable<*> -> value.filterNotNull()
        null -> emptyList()
        else -> listOf(value)
    }

    private fun List<Any>.unwrap(nodes: Boolean = true): Any? = when {
        size <= 1 -> firstOrNull()
        nodes -> this
        else -> joinToString("\n") { it.ruleText() }
    }

    private companion object {
        val TYPED = Regex("(class|id|tag|text)\\.(.+)|(children)")
        val BRACKET_INDEX = Regex("\\s*!?[-\\d:,\\s]*")
        val TRAILING_INDEX = Regex("([.!])(-?\\d+(?::-?\\d+)*)$")
        val INSERTION = Regex("""@get:\{|\{\$[.\[]|\{\{""")
        val OUTPUTS = setOf("text", "textNodes", "ownText", "html", "all")
    }
}
