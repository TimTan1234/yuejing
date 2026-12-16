package com.yuejing.reader.core.source

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import okhttp3.OkHttpClient

/**
 * Blocking entry points. Calls for the same source run one at a time; calls for different sources run in parallel.
 * Each search starts a new chain for its source; cookies survive for the engine lifetime.
 */
class SourceEngine private constructor(client: OkHttpClient, log: (String) -> Unit, allowScripts: Boolean) {
    constructor(client: OkHttpClient, log: (String) -> Unit = {}) : this(client, log, true)

    companion object {
        /** For unattended checks. Even expressions constructed from page data must not invoke Rhino. */
        fun withoutScripts(client: OkHttpClient): SourceEngine = SourceEngine(client, {}, false)
    }

    private val log = log
    private val network = SourceNetwork(client, log)
    private val scripts = if (!allowScripts) null else JsEngine(::fetchFromJs, network::cookie, log, respond = ::respondToJs, editCookie = network::editCookie)
    private fun evaluateScript(code: String, frame: RuleFrame): Any? {
        val engine = scripts ?: throw SourceException("脚本已禁用")
        return engine.eval(code, frame)
    }
    private val urls = AnalyzeUrl(::evaluateScript, log)
    private val rules = AnalyzeRule(::evaluateScript)
    private val states = ConcurrentHashMap<String, SourceState>()
    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    // ReentrantLock, not synchronized: an inlined monitor inside stage()'s try/catch fails ART verification (VerifyError).
    private inline fun <T> locked(source: BookSource, run: () -> T): T =
        locks.getOrPut(source.bookSourceUrl) { ReentrantLock() }.withLock(run)

    fun search(source: BookSource, keyword: String, page: Int = 1): List<SearchResult> =
        stage(source, "搜索") {
            val state = SourceState().also {
                it.keyword = keyword
                it.page = page
                states[source.bookSourceUrl] = it
            }
            val step = Step("搜索", source, state)
            val frame = step.page(
                rule = source.searchUrl,
                field = "searchUrl",
                frame = frame(source, state),
                origin = SourceHttpRequestOrigin.SEARCH_PRIMARY,
            )
            val rule = step.required(source.ruleSearch, "ruleSearch")
            val found = step.rows(rule.bookList, "bookList", frame).mapNotNull { item ->
                val row = frame.copy(result = item)
                val name = step.field(rule.name, "name", row) ?: return@mapNotNull null
                val bookUrl = step.link(rule.bookUrl, "bookUrl", row) ?: return@mapNotNull null
                SearchResult(
                    name = name,
                    author = step.field(rule.author, "author", row).orEmpty(),
                    bookUrl = bookUrl,
                    coverUrl = step.link(rule.coverUrl, "coverUrl", row),
                    intro = step.field(rule.intro, "intro", row),
                    kind = step.field(rule.kind, "kind", row),
                    lastChapter = step.field(rule.lastChapter, "lastChapter", row),
                    wordCount = step.field(rule.wordCount, "wordCount", row),
                ).also { state.foundBooks[it.bookUrl] = it }
            }
            log("搜索：${found.size} 条结果")
            found
        }

    fun bookDetail(source: BookSource, bookUrl: String): BookDetail = stage(source, "详情") {
        val state = state(source)
        val step = Step("详情", source, state)
        val base = frame(source, state)
        val canonicalBook = step.evaluate("bookUrl", bookUrl) { urls.absolute(bookUrl, base.baseUrl) }
        val found = state.foundBooks[canonicalBook]
        state.book = BookDetail(
            found?.name.orEmpty(), found?.author.orEmpty(), canonicalBook, canonicalBook,
            found?.coverUrl, found?.intro, found?.kind, found?.lastChapter, found?.wordCount,
        )
        state.chapter = null
        val page = step.page(canonicalBook, "bookUrl", base)
        val rule = source.ruleBookInfo
        val initialized = if (rule?.init.isNullOrBlank()) null else
            step.values(rule?.init, "init", page, nodes = true).firstOrNull()
        val detailFrame = if (initialized != null) page.copy(result = initialized) else page
        val detail = BookDetail(
            name = step.field(rule?.name, "name", detailFrame) ?: found?.name.orEmpty(),
            author = step.field(rule?.author, "author", detailFrame) ?: found?.author.orEmpty(),
            bookUrl = canonicalBook,
            tocUrl = step.link(rule?.tocUrl, "tocUrl", detailFrame) ?: canonicalBook,
            coverUrl = step.link(rule?.coverUrl, "coverUrl", detailFrame) ?: found?.coverUrl,
            intro = step.field(rule?.intro, "intro", detailFrame) ?: found?.intro,
            kind = step.field(rule?.kind, "kind", detailFrame) ?: found?.kind,
            lastChapter = step.field(rule?.lastChapter, "lastChapter", detailFrame) ?: found?.lastChapter,
            wordCount = step.field(rule?.wordCount, "wordCount", detailFrame) ?: found?.wordCount,
        )
        state.book = detail
        log("详情：1 条结果")
        detail
    }

    fun toc(source: BookSource, detail: BookDetail): List<TocChapter> = stage(source, "目录") {
        val state = state(source)
        state.book = detail
        state.chapter = null
        val step = Step("目录", source, state)
        val rule = step.required(source.ruleToc, "ruleToc")
        val listRule = step.required(rule.chapterList?.trim()?.takeIf { it.isNotEmpty() }, "chapterList")
        val chapters = LinkedHashMap<String, TocChapter>()
        val visited = HashSet<String>()
        var next: String? = detail.tocUrl
        var frame = frame(source, state, detail.bookUrl)
        repeat(50) { index ->
            val link = next ?: return@repeat
            next = null
            val field = if (index == 0) "tocUrl" else "nextTocUrl"
            val page = step.uniquePage(link, field, frame, visited) ?: return@repeat
            for (item in step.rows(listRule.removePrefix("-"), "chapterList", page)) {
                val row = page.copy(result = item)
                val title = step.field(rule.chapterName, "chapterName", row) ?: continue
                state.chapter = TocChapter(title, "", false)
                val url = step.link(rule.chapterUrl, "chapterUrl", row) ?: continue
                val volume = step.field(rule.isVolume, "isVolume", row)
                val chapter = TocChapter(title, url, volume != null && !volume.equals("false", true) && volume != "0")
                state.chapter = chapter
                chapters.putIfAbsent(url, chapter)
            }
            next = step.link(rule.nextTocUrl, "nextTocUrl", page)
            frame = page
        }
        log("目录：${chapters.size} 章")
        val ordered = chapters.values.toList()
        if (listRule.startsWith("-")) ordered.asReversed() else ordered
    }

    fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?): String =
        stage(source, "正文") {
            val state = state(source)
            state.book = detail
            state.chapter = chapter
            val step = Step("正文", source, state)
            val rule = step.required(source.ruleContent, "ruleContent")
            val contentRule = step.required(rule.content?.takeIf { it.isNotBlank() }, "content")
            val visited = HashSet<String>()
            val texts = ArrayList<String>()
            var next: String? = chapter.url
            var frame = frame(source, state, detail.tocUrl)
            val nextChapter = if (nextChapterUrl.isNullOrBlank()) null else
                step.evaluate("nextChapterUrl", nextChapterUrl) { urls.absolute(nextChapterUrl, frame.baseUrl).substringBeforeOptions() }
            repeat(20) { index ->
                val link = next ?: return@repeat
                next = null
                if (index > 0 && link.substringBeforeOptions() == nextChapter) return@repeat
                val page = step.uniquePage(link, if (index == 0) "chapterUrl" else "nextContentUrl", frame, visited) ?: return@repeat
                if (index > 0 && page.baseUrl == nextChapter) return@repeat
                val values = step.values(contentRule, "content", page)
                texts.addAll(values.map { HtmlText.plain(it.ruleText()) }.filter { it.isNotEmpty() })
                next = step.link(rule.nextContentUrl, "nextContentUrl", page)
                frame = page
            }
            val text = texts.joinToString("\n")
            log("正文：${texts.size} 段，${text.length} 字")
            rule.replaceRegex?.takeIf { it.isNotBlank() }?.let { replacement ->
                step.evaluate("replaceRegex", replacement) { rules.replace(text, replacement, frame) }
            } ?: text
        }

    private fun state(source: BookSource): SourceState = states.getOrPut(source.bookSourceUrl) { SourceState() }

    private fun frame(source: BookSource, state: SourceState, base: String = source.bookSourceUrl) =
        RuleFrame(source, state, base)

    private fun fetchFromJs(url: String, frame: RuleFrame, limit: Long, post: JsPost?): String =
        network.fetch(urls.analyze(url, frame, post), limit).text

    private fun respondToJs(url: String, frame: RuleFrame, limit: Long, post: JsPost?): JsResponse {
        val page = network.fetch(urls.analyze(url, frame, post), limit, lenient = true)
        return JsResponse(page.text, page.code, page.headers, page.url)
    }

    private inline fun <T> stage(source: BookSource, step: String, run: () -> T): T {
        if (!source.isSupported()) throw SourceException("$step 失败（bookSourceType）：不支持的书源类型")
        try {
            return locked(source, run)
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            throw SourceException("$step 失败：${e.message.orEmpty()}", e)
        }
    }

    private inner class Step(private val name: String, private val source: BookSource, private val state: SourceState) {
        // Row fields repeat for every result row or chapter; log each field only the first time.
        private val loggedRules = mutableSetOf<String>()
        private val loggedCounts = mutableSetOf<String>()

        fun <T : Any> required(value: T?, field: String): T = value ?: throw SourceRuleMissingException("$name 失败（$field）：缺少规则")

        fun <T> evaluate(field: String, rule: String, run: () -> T): T {
            if (loggedRules.add(field)) log("$name 规则 $field：$rule")
            try {
                return run()
            } catch (e: Exception) {
                throw SourceException("$name 失败（$field：$rule）：${e.message.orEmpty()}", e)
            }
        }

        fun page(
            rule: String?,
            field: String,
            frame: RuleFrame,
            origin: SourceHttpRequestOrigin = SourceHttpRequestOrigin.UNKNOWN,
        ): RuleFrame {
            val address = required(rule?.takeIf { it.isNotBlank() }, field)
            return evaluate(field, address) {
                val analyzed = urls.analyze(address, frame)
                pageFrame(network.fetch(analyzed, origin = origin))
            }
        }

        fun uniquePage(rule: String, field: String, frame: RuleFrame, visited: MutableSet<String>): RuleFrame? =
            evaluate(field, rule) {
                val trimmed = rule.trim()
                if (trimmed.startsWith("data:", ignoreCase = true)) {
                    if (!visited.add(trimmed)) return@evaluate null
                    return@evaluate pageFrame(PageValue(text = "", url = trimmed))
                }
                val request = urls.analyze(rule, frame)
                val requested = request.request.url.toString()
                if (!visited.add(requested)) return@evaluate null
                val page = network.fetch(request)
                if (page.url != requested && !visited.add(page.url)) null else pageFrame(page)
            }

        fun values(rule: String?, field: String, frame: RuleFrame, nodes: Boolean = false): List<Any> =
            if (rule.isNullOrBlank()) emptyList() else evaluate(field, rule) {
                rules.values(rule, frame, nodes).also { if (loggedCounts.add(field)) log("$name $field：${it.size} 条结果") }
            }

        fun rows(rule: String?, field: String, frame: RuleFrame): List<Any> =
            values(required(rule?.takeIf { it.isNotBlank() }, field), field, frame, nodes = true)

        fun field(rule: String?, field: String, frame: RuleFrame): String? =
            if (rule.isNullOrBlank()) null else evaluate(field, rule) { rules.text(rule, frame) }

        fun link(rule: String?, field: String, frame: RuleFrame): String? =
            if (rule.isNullOrBlank()) null else evaluate(field, rule) {
                val item = rules.values(rule, frame).firstOrNull()?.ruleText()?.trim()
                item?.takeIf { it.isNotEmpty() }?.let {
                    try {
                        urls.absolute(it, frame.baseUrl)
                    } catch (e: SourceException) {
                        log("$name $field 忽略无效地址：$it")
                        null
                    }
                }
            }

        private fun pageFrame(page: PageValue) = RuleFrame(source, state, page.url, page)
    }
}

private fun String.substringBeforeOptions(): String = substringBefore(",{")
