package com.yuejing.reader.core.source

import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.io.IOException
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.Jsoup

internal const val SOURCE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

internal data class SourceRequest(val request: Request, val charset: Charset?)

internal class AnalyzeUrl(
    private val js: (String, RuleFrame) -> Any?,
    private val log: (String) -> Unit,
) {
    private val rules = AnalyzeRule(js)

    fun analyze(rule: String, frame: RuleFrame, post: JsPost? = null): SourceRequest {
        val expanded = runScripts(rule, frame)
        val (address, options) = splitOptions(expanded, frame.state.page)
        val charset = options["charset"].stringValue()?.let { name ->
            val resolved = template(name, frame, frame.state.keyword)
            if (resolved.isBlank()) null else Charset.forName(resolved)
        }
        val encoding = charset ?: Charsets.UTF_8
        val key = URLEncoder.encode(frame.state.keyword, encoding.name())
        val url = resolveHttpUrl(frame.baseUrl, template(address, frame, key))
        val method = if (post != null) "POST" else options["method"].stringValue()?.uppercase(Locale.ROOT) ?: "GET"
        if (options.containsKey("webView")) log("URL 选项 webView 已忽略")
        val headers = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        val header = frame.source.header?.trim()
        if (!header.isNullOrEmpty()) {
            val value = if (header.startsWith("@js:", true) || header.startsWith("<js>", true)) js(header, frame)
                else header
            headers.putAll(headerValues(value).mapValues { template(it.value, frame, frame.state.keyword) })
        }
        headers.putAll(headerValues(options["headers"]).mapValues { template(it.value, frame, frame.state.keyword) })
        if (post != null) headers.putAll(post.headers)
        headers.putIfAbsent("User-Agent", SOURCE_USER_AGENT)
        val body = when (method) {
            "GET" -> null
            "POST" -> {
                val optionBody = options["body"]
                val raw = post?.body ?: optionBody.stringValue().orEmpty()
                val structured = optionBody is JsonObject || optionBody is JsonArray
                val looksJson = raw.trimStart().let { it.startsWith('{') || it.startsWith('[') }
                val type = headers["Content-Type"] ?: if (structured || looksJson) "application/json" else "application/x-www-form-urlencoded"
                val isJson = type.substringBefore(';').contains("json", ignoreCase = true)
                val payload = when {
                    post != null -> post.body
                    structured -> expandJson(requireNotNull(optionBody), frame).toString()
                    else -> template(raw, frame, if (isJson) frame.state.keyword else key, escapeJson = isJson)
                }
                payload.toByteArray(encoding).toRequestBody(type.toMediaTypeOrNull())
            }
            else -> throw SourceException("不支持的请求方法：$method")
        }
        val request = Request.Builder().url(url).method(method, body)
        headers.forEach { (name, value) -> request.header(name, value) }
        return SourceRequest(request.build(), charset)
    }

    /** Legado's analyzeJs: text before a script becomes `result`, the script output replaces the URL, trailing text replaces it again. */
    private fun runScripts(rule: String, frame: RuleFrame): String {
        var current = rule.trim()
        var cursor = 0
        var at = 0
        while (at < rule.length) {
            if (rule.startsWith("{{", at)) {
                at = closingBrace(rule, at) + 1
                continue
            }
            val script = rule.startsWith("@js:", at, ignoreCase = true)
            if (!script && !rule.startsWith("<js>", at, ignoreCase = true)) {
                at++
                continue
            }
            val before = rule.substring(cursor, at).trim()
            if (before.isNotEmpty()) current = before.replace("@result", current)
            val bodyStart = at + 4
            val bodyEnd = if (script) rule.length else rule.indexOf("</js>", bodyStart, ignoreCase = true).takeIf { it >= 0 } ?: rule.length
            current = js(rule.substring(bodyStart, bodyEnd), frame.copy(result = current)).ruleText().trim()
            cursor = if (script) rule.length else minOf(rule.length, bodyEnd + 5)
            at = cursor
        }
        if (cursor == 0) return rule
        val tail = rule.substring(cursor).trim()
        return if (tail.isEmpty()) current else tail.replace("@result", current)
    }

    fun absolute(rule: String, base: String): String {
        if (rule.trim().startsWith("data:", ignoreCase = true)) return rule.trim()
        val (address, options) = rawOptions(rule)
        val url = resolveHttpUrl(base, address)
        return if (options == null) url.toString() else "$url,$options"
    }

    private fun expandJson(value: JsonElement, frame: RuleFrame): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.mapValues { expandJson(it.value, frame) })
        is JsonArray -> JsonArray(value.map { expandJson(it, frame) })
        is JsonPrimitive -> if (value.isString) JsonPrimitive(template(value.content, frame, frame.state.keyword)) else value
    }

    private fun template(value: String, frame: RuleFrame, key: String, escapeJson: Boolean = false): String {
        var start = value.indexOf("{{")
        if (start < 0) return value
        return buildString {
            var cursor = 0
            while (start >= 0) {
                val end = closingBrace(value, start)
                val result = when (val expression = value.substring(start + 2, end - 1).trim()) {
                    "key" -> key
                    "page" -> frame.state.page.toString()
                    else -> if (isInnerRule(expression)) rules.text(expression, frame).orEmpty() else js(expression, frame).ruleText()
                }
                append(value, cursor, start)
                append(if (escapeJson) JsonPrimitive(result).toString().let { it.substring(1, it.length - 1) } else result)
                cursor = end + 1
                start = value.indexOf("{{", cursor)
            }
            append(value, cursor, value.length)
        }
    }

    private fun splitOptions(rule: String, page: Int): Pair<String, JsonObject> {
        val (url, raw) = rawOptions(rule)
        val options = if (raw == null) JsonObject(emptyMap()) else {
            lenientJson.parseToJsonElement(quoteBareTemplates(raw, page)) as? JsonObject
                ?: throw SourceException("URL 选项必须为 JSON 对象")
        }
        return url to options
    }

    private fun quoteBareTemplates(raw: String, page: Int): String = buildString {
        var quote = '\u0000'
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (quote == '\u0000' && raw.startsWith("{{", i)) {
                val end = closingBrace(raw, i)
                val expression = raw.substring(i + 2, end - 1).trim()
                // A bare page value is numeric; other expressions are string templates.
                append(if (expression == "page") page.toString() else JsonPrimitive(raw.substring(i, end + 1)).toString())
                i = end + 1
                continue
            }
            append(ch)
            if (quote != '\u0000' && ch == '\\' && i + 1 < raw.length) {
                append(raw[++i])
            } else if (quote == '\u0000' && (ch == '"' || ch == '\'')) {
                quote = ch
            } else if (ch == quote) {
                quote = '\u0000'
            }
            i++
        }
    }

    private fun rawOptions(rule: String): Pair<String, String?> {
        val parts = splitRule(rule, ",")
        val optionIndex = parts.indexOfFirst { part -> part.trimStart().let { it.startsWith('{') && !it.startsWith("{{") } }
        return if (optionIndex <= 0) rule.trim() to null else
            parts.take(optionIndex).joinToString(",").trim() to parts.drop(optionIndex).joinToString(",").trim()
    }
}

internal fun headerValues(value: Any?): Map<String, String> = when (value) {
    null, JsonNull -> emptyMap()
    is String -> if (value.isBlank()) emptyMap() else if (!value.trimStart().startsWith("{")) {
        mapOf("User-Agent" to value.trim())
    } else headerValues(lenientJson.parseToJsonElement(value))
    is JsonPrimitive -> if (value.isString) headerValues(value.content) else throw SourceException("请求头必须为 JSON 对象")
    is JsonObject -> value.mapValues { it.value.stringValue() ?: throw SourceException("请求头 ${it.key} 的值无效") }
    is Map<*, *> -> value.entries.associate { it.key.toString() to it.value.ruleText() }
    else -> throw SourceException("请求头必须为 JSON 对象")
}

private fun JsonElement?.stringValue(): String? =
    (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

internal fun resolveHttpUrl(base: String, value: String): HttpUrl =
    value.trim().toHttpUrlOrNull() ?: base.toHttpUrlOrNull()?.resolve(value.trim())
    ?: throw SourceException("无效的 HTTP 地址：$value")

internal class SourceNetwork(baseClient: OkHttpClient, private val log: (String) -> Unit) {
    private val cookies = SourceCookies()
    private val client = baseClient.newBuilder().cookieJar(cookies).build()

    fun fetch(
        request: SourceRequest,
        deadlineNanos: Long = Long.MAX_VALUE,
        lenient: Boolean = false,
        origin: SourceHttpRequestOrigin = SourceHttpRequestOrigin.UNKNOWN,
    ): PageValue {
        if (Thread.currentThread().isInterrupted) throw SourceException("请求已中断")
        val call = client.newCall(request.request)
        if (deadlineNanos != Long.MAX_VALUE) {
            val remaining = deadlineNanos - System.nanoTime()
            if (remaining <= 0) throw SourceException("JS 执行超时")
            val timeout = call.timeout().timeoutNanos()
            call.timeout().timeout(if (timeout == 0L) remaining else minOf(timeout, remaining), TimeUnit.NANOSECONDS)
        }
        log("请求 ${request.request.method} ${request.request.url}")
        // Await the complete body so an interruption can cancel the call even during socket reads.
        val result = CompletableFuture<PageValue>()
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                result.completeExceptionally(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    result.complete(response.use {
                        log("响应 ${it.code} ${it.request.url}")
                        if (!lenient && !it.isSuccessful) {
                            throw SourceHttpException(
                                code = it.code,
                                message = "HTTP 请求失败（状态码 ${it.code}）",
                                origin = origin,
                                redirected = it.priorResponse != null,
                            )
                        }
                        val body = it.body ?: throw SourceException("服务器未返回响应正文")
                        val bytes = body.bytes()
                        val encoding = request.charset ?: body.contentType()?.charset() ?: metaCharset(bytes) ?: Charsets.UTF_8
                        PageValue(bytes.toString(encoding).removePrefix("\uFEFF"), it.request.url.toString(), it.code, it.headers.toMultimap())
                    })
                } catch (e: Exception) {
                    result.completeExceptionally(e)
                }
            }
        })
        return try {
            result.get()
        } catch (e: InterruptedException) {
            call.cancel()
            Thread.currentThread().interrupt()
            throw SourceException("请求已中断", e)
        } catch (e: ExecutionException) {
            if (deadlineNanos != Long.MAX_VALUE && System.nanoTime() >= deadlineNanos) {
                throw SourceException("JS 执行超时", e.cause)
            }
            throw (e.cause ?: e)
        }
    }

    fun cookie(url: String, frame: RuleFrame, key: String?): String {
        val values = cookies.loadForRequest(resolveHttpUrl(frame.baseUrl, url))
        return if (key == null) values.joinToString("; ") { "${it.name}=${it.value}" }
            else values.firstOrNull { it.name == key }?.value.orEmpty()
    }

    fun editCookie(url: String, frame: RuleFrame, cookie: String?) {
        val target = resolveHttpUrl(frame.baseUrl, url)
        if (cookie == null) cookies.remove(target) else cookies.set(target, cookie)
    }

    private fun metaCharset(bytes: ByteArray): Charset? {
        val probe = String(bytes, 0, minOf(bytes.size, 16 * 1024), Charsets.ISO_8859_1)
        if (!probe.contains("<meta", ignoreCase = true)) return null
        return Jsoup.parse(probe).select("meta[charset], meta[http-equiv]").firstNotNullOfOrNull { tag ->
            val name = tag.attr("charset").ifBlank {
                if (tag.attr("http-equiv").equals("Content-Type", true)) {
                    tag.attr("content").toMediaTypeOrNull()?.charset()?.name().orEmpty()
                } else ""
            }
            try {
                name.takeIf { it.isNotBlank() }?.let(Charset::forName)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

private class SourceCookies : CookieJar {
    private data class Key(val name: String, val domain: String, val path: String)
    private val values = LinkedHashMap<Key, Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val key = Key(cookie.name, cookie.domain, cookie.path)
            if (cookie.expiresAt <= now) values.remove(key) else values[key] = cookie
        }
    }

    @Synchronized
    fun remove(url: HttpUrl) {
        values.entries.removeAll { it.value.matches(url) }
    }

    @Synchronized
    fun set(url: HttpUrl, header: String) {
        for (pair in header.split(';')) {
            val text = pair.trim()
            if (!text.contains('=')) continue
            val cookie = Cookie.parse(url, "$text; Path=/") ?: continue
            values[Key(cookie.name, cookie.domain, cookie.path)] = cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        values.entries.removeAll { it.value.expiresAt <= now }
        return values.values.filter { it.matches(url) }.sortedByDescending { it.path.length }
    }
}
