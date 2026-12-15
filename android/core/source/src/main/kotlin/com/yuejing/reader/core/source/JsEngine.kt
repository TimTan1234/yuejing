package com.yuejing.reader.core.source

import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.ImporterTopLevel
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.WrapFactory
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import org.mozilla.javascript.WrappedException

internal data class JsPost(val body: String, val headers: Map<String, String>)

internal class JsResponse(val body: String, val code: Int, val headers: Map<String, List<String>>, val url: String)

private val BLOCKED_UTIL = setOf("java.util.Timer", "java.util.TimerTask", "java.util.ServiceLoader")
private val EXACT_CLASSES = setOf(
    "java.lang.Object", "java.lang.String", "java.lang.Math", "java.lang.Integer", "java.lang.Long",
    "java.net.URLEncoder", "java.net.URLDecoder", "java.security.MessageDigest", "java.text.SimpleDateFormat",
    "android.util.Base64",
)

/** Whitelist of Java classes scripts may reach through Packages / JavaImporter / wrapped objects. */
internal fun isScriptClassAllowed(name: String): Boolean = when {
    name.substringBefore('$') in EXACT_CLASSES -> true
    name.startsWith("org.jsoup.") -> true
    // Concrete runtime classes of allowed types (Charset.forName, TimeZone.getTimeZone) are checked too.
    name.startsWith("sun.nio.cs.") || name.startsWith("com.android.icu.charset.") ||
        name == "sun.util.calendar.ZoneInfo" || name == "libcore.util.ZoneInfo" -> true
    name.startsWith("java.nio.charset.") || name.startsWith("javax.crypto.") -> true
    name.startsWith("java.util.") -> !(name.startsWith("java.util.concurrent.") || name.startsWith("java.util.logging.") ||
        name.startsWith("java.util.prefs.") || BLOCKED_UTIL.any { name == it || name.startsWith("$it$") })
    else -> false
}

internal class JsEngine(
    private val fetch: (String, RuleFrame, Long, JsPost?) -> String,
    private val cookie: (String, RuleFrame, String?) -> String,
    private val log: (String) -> Unit,
    timeoutMs: Long = 10_000,
    private val respond: ((String, RuleFrame, Long, JsPost?) -> JsResponse)? = null,
    private val editCookie: ((String, RuleFrame, String?) -> Unit)? = null,
) {
    private val memoryCache = HashMap<String, Pair<String, Long>>()
    private val timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    private val deadline = ThreadLocal<Long>()
    private val libraries = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, String>()
    private val factory = object : ContextFactory() {
        override fun makeContext(): Context = super.makeContext().apply {
            optimizationLevel = -1
            languageVersion = Context.VERSION_ES6
            instructionObserverThreshold = 5_000
            setClassShutter(ClassShutter(::isScriptClassAllowed))
            wrapFactory = WrapFactory().apply { isJavaPrimitiveWrap = false }
        }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) = checkTime()
    }
    private val rules = AnalyzeRule(::eval)

    fun eval(script: String, frame: RuleFrame): Any? {
        val previous = deadline.get()
        val limit = minOf(previous ?: Long.MAX_VALUE, System.nanoTime() + timeoutNanos)
        deadline.set(limit)
        try {
            return factory.call { cx ->
                val scope: Scriptable = ImporterTopLevel(cx)
                for (name in listOf("JavaAdapter", "getClass")) ScriptableObject.deleteProperty(scope, name)
                val state = frame.state
                var currentBase = frame.baseUrl
                put(scope, "baseUrl", currentBase)
                fun updateContent(content: Any?, baseUrl: String?) {
                    if (!baseUrl.isNullOrBlank()) {
                        currentBase = resolveHttpUrl(currentBase, baseUrl).toString()
                        put(scope, "baseUrl", currentBase)
                    }
                    put(scope, "result", toJs(cx, scope, content))
                }
                updateContent(frame.result, null)
                put(scope, "key", state.keyword)
                put(scope, "title", state.chapter?.title.orEmpty())
                put(scope, "page", state.page)

                val book = state.book
                put(scope, "book", objectWith(cx, scope, mapOf(
                    "name" to book?.name.orEmpty(), "author" to book?.author.orEmpty(),
                    "bookUrl" to book?.bookUrl.orEmpty(), "tocUrl" to book?.tocUrl.orEmpty(),
                    "getVariable" to function(scope) { state.bookVariable },
                    "putVariable" to function(scope) { args -> args.string(0).also { state.bookVariable = it } },
                    "setVariable" to function(scope) { args -> args.string(0).also { state.bookVariable = it } },
                )))
                put(scope, "chapter", objectWith(cx, scope, mapOf(
                    "title" to state.chapter?.title.orEmpty(), "url" to state.chapter?.url.orEmpty(),
                )))
                put(scope, "source", objectWith(cx, scope, mapOf(
                    "bookSourceUrl" to frame.source.bookSourceUrl,
                    "key" to frame.source.bookSourceUrl,
                    "bookSourceName" to frame.source.bookSourceName,
                    "bookSourceGroup" to frame.source.bookSourceGroup.orEmpty(),
                    "getKey" to function(scope) { frame.source.bookSourceUrl },
                    "getVariable" to function(scope) { state.sourceVariable },
                    "putVariable" to function(scope) { args -> args.string(0).also { state.sourceVariable = it } },
                    "setVariable" to function(scope) { args -> args.string(0).also { state.sourceVariable = it } },
                )))
                put(scope, "cookie", objectWith(cx, scope, mapOf(
                    "getCookie" to function(scope) { args ->
                        cookie(args.string(0), frame.copy(baseUrl = currentBase), args.getOrNull(1)?.takeUnless { it is Undefined }?.let(Context::toString))
                    },
                    "getKey" to function(scope) { args -> cookie(args.string(0), frame.copy(baseUrl = currentBase), args.string(1)) },
                    "setCookie" to function(scope) { args ->
                        editCookie?.invoke(args.string(0), frame.copy(baseUrl = currentBase), args.string(1)); ""
                    },
                    "removeCookie" to function(scope) { args ->
                        editCookie?.invoke(args.string(0), frame.copy(baseUrl = currentBase), null); ""
                    },
                )))
                put(scope, "cache", objectWith(cx, scope, mapOf(
                    "get" to function(scope) { args -> cacheGet(args.string(0)) },
                    "getFromMemory" to function(scope) { args -> cacheGet(args.string(0)) },
                    "put" to function(scope) { args -> cachePut(args.string(0), args.string(1), args.getOrNull(2)); args.string(1) },
                    "putMemory" to function(scope) { args -> cachePut(args.string(0), args.string(1), null); args.string(1) },
                    "deleteMemory" to function(scope) { args -> synchronized(memoryCache) { memoryCache.remove(args.string(0)) }; "" },
                    "delete" to function(scope) { args -> synchronized(memoryCache) { memoryCache.remove(args.string(0)) }; "" },
                )))
                fun currentFrame() = frame.copy(baseUrl = currentBase, result = fromJs(ScriptableObject.getProperty(scope, "result")))
                val services = object : ScriptableObject() {
                    override fun getClassName(): String = "SourceFunctions"

                    override fun get(name: String, start: Scriptable): Any {
                        val value = super.get(name, start)
                        if (value === NOT_FOUND && name in JAVA_PACKAGES) {
                            val java = ScriptableObject.getProperty(scope, "Packages") as Scriptable
                            return (java.get("java", java) as Scriptable).let { it.get(name, it) }
                        }
                        if (value === NOT_FOUND) {
                            val message = "不支持的 JS 函数：$name"
                            log(message)
                            throw WrappedException(SourceException(message))
                        }
                        return value
                    }
                }.apply {
                    parentScope = scope
                    prototype = null
                }
                fun bind(name: String, run: (Array<out Any>) -> Any?) {
                    services.defineProperty(name, function(scope, run), ScriptableObject.READONLY or ScriptableObject.PERMANENT)
                }
                fun response(url: String, post: JsPost?, headers: Any? = null): JsResponse {
                    val target = if (headers is Map<*, *> && headers.isNotEmpty()) {
                        url + "," + JsonObject(mapOf("headers" to JsonObject(headers.entries.associate { it.key.toString() to JsonPrimitive(it.value.ruleText()) })))
                            .toString()
                    } else url
                    return respond?.invoke(target, currentFrame(), limit, post)
                        ?: JsResponse(fetch(target, currentFrame(), limit, post), 200, emptyMap(), target)
                }
                fun wrapResponse(r: JsResponse): Scriptable = responseObject(cx, scope, r)
                bind("ajax") { fetch(it.string(0), currentFrame(), limit, null) }
                bind("connect") { wrapResponse(response(it.string(0), null)) }
                bind("ajaxAll") { args ->
                    val urls = (fromJs(args.getOrNull(0)) as? List<*>)?.map { u -> u.ruleText() } ?: listOf(args.string(0))
                    cx.newArray(scope, urls.map { u -> wrapResponse(response(u, null)) }.toTypedArray<Any>())
                }
                bind("post") {
                    val headers = headerValues(fromJs(it.getOrNull(2)))
                    wrapResponse(response(it.string(0), JsPost(it.string(1), headers)))
                }
                bind("getElement") { args ->
                    rules.values(args.string(0), currentFrame(), nodes = true).firstOrNull()?.let { javaToJs(scope, it) }
                }
                bind("getElements") { args ->
                    val found = rules.values(args.string(0), currentFrame(), nodes = true)
                    javaToJs(scope, if (found.all { it is Element }) Elements(found.map { it as Element }) else found)
                }
                bind("put") { state.variables[it.string(0)] = it.string(1); it.string(1) }
                bind("get") { args ->
                    if (args.size >= 2) wrapResponse(response(args.string(0), null, fromJs(args[1])))
                    else state.variables[args.string(0)].orEmpty()
                }
                bind("base64Encode") { Base64.getEncoder().encodeToString(it.string(0).toByteArray()) }
                bind("base64Decode") { Base64.getDecoder().decode(it.string(0)).decodeToString() }
                bind("md5Encode") { digest(it.string(0), "MD5") }
                bind("md5Encode16") { digest(it.string(0), "MD5").substring(8, 24) }
                bind("encodeURI") { URLEncoder.encode(it.string(0), it.string(1).ifEmpty { "UTF-8" }).replace("+", "%20") }
                bind("timeFormat") { formatTime(it.string(0), "yyyy/MM/dd HH:mm", ZoneId.systemDefault()) }
                bind("timeFormatUTC") {
                    val offset = (it.string(2).ifEmpty { "0" }.toDouble() * 3600).toInt()
                    formatTime(it.string(0), it.string(1).ifEmpty { "yyyy/MM/dd HH:mm" }, ZoneOffset.ofTotalSeconds(offset))
                }
                bind("htmlFormat") { HtmlText.plain(it.string(0)) }
                bind("getString") { rules.text(it.string(0), currentFrame()).orEmpty() }
                bind("getStringList") { args ->
                    val values = rules.values(args.string(0), currentFrame()).map { it.ruleText() }
                    cx.newArray(scope, values.toTypedArray<Any>())
                }
                bind("setContent") { args ->
                    updateContent(fromJs(args.getOrNull(0)), args.getOrNull(1)?.let(Context::toString))
                    ScriptableObject.getProperty(scope, "result")
                }
                bind("aesBase64DecodeToString") {
                    cipher(it, Cipher.DECRYPT_MODE).doFinal(Base64.getDecoder().decode(it.string(0))).decodeToString()
                }
                bind("aesEncodeToBase64String") {
                    Base64.getEncoder().encodeToString(cipher(it, Cipher.ENCRYPT_MODE).doFinal(it.string(0).toByteArray()))
                }
                bind("randomUUID") { UUID.randomUUID().toString() }
                for (name in listOf("log", "toast", "longToast")) bind(name) { log(it.string(0)); "" }
                bind("getCookie") { cookie(it.string(0), currentFrame(), fromJs(it.getOrNull(1))?.ruleText()) }
                bind("hexDecodeToString") { args ->
                    val hex = args.string(0).trim()
                    require(hex.length % 2 == 0) { "十六进制字节不完整" }
                    ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }.decodeToString()
                }
                bind("digestHex") { digest(it.string(0), it.string(1)) }
                bind("getWebViewUA") { SOURCE_USER_AGENT }
                bind("getUserAgent") { SOURCE_USER_AGENT }
                bind("androidId") { "0000000000000000" }
                services.sealObject()
                put(scope, "java", services)
                frame.source.jsLib?.takeIf { it.isNotBlank() }?.let { library ->
                    for ((name, code) in libraryScripts(library, frame, limit)) {
                        checkTime()
                        cx.evaluateString(scope, unwrapScript(code), name, 1, null)
                    }
                }
                val result = evaluate(cx, scope, unwrapScript(script), "规则")
                checkTime()
                fromJs(if (result is Undefined) ScriptableObject.getProperty(scope, "result") else result)
            }
        } catch (e: WrappedException) {
            val cause = e.wrappedException
            if (cause is SourceException) throw cause
            throw SourceException("JS 执行失败：${cause.message.orEmpty()}", cause)
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            throw SourceException("JS 执行失败：${e.message.orEmpty()}", e)
        } finally {
            if (previous == null) deadline.remove() else deadline.set(previous)
        }
    }

    /** Legado scripts may `return` at top level, which Rhino only accepts inside a function. */
    private fun evaluate(cx: Context, scope: Scriptable, code: String, name: String): Any? = try {
        cx.evaluateString(scope, code, name, 1, null)
    } catch (e: org.mozilla.javascript.EvaluatorException) {
        if (e.details()?.contains("invalid return") != true) throw e
        cx.evaluateString(scope, "(function(){\n$code\n})()", name, 0, null)
    }

    private fun libraryScripts(library: String, frame: RuleFrame, limit: Long): List<Pair<String, String>> {
        val files = if (library.trimStart().startsWith('{')) {
            try {
                sourceJson.parseToJsonElement(library) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            }
        } else null
        if (files == null) return listOf("jsLib" to library)
        val source = frame.source
        val header = source.header?.trimStart()?.takeUnless { it.startsWith("@js:", true) || it.startsWith("<js>", true) }
        val base = frame.copy(source = source.copy(jsLib = null, header = header), baseUrl = source.bookSourceUrl)
        return files.map { (name, reference) ->
            val url = (reference as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw SourceException("jsLib（$name）缺少脚本地址")
            val code = libraries.getOrPut(source.bookSourceUrl to url) { fetch(url, base, limit, null) }
            "jsLib:$name" to code
        }
    }

    private fun cacheGet(key: String): String? = synchronized(memoryCache) {
        val entry = memoryCache[key] ?: return null
        if (entry.second in 1..System.currentTimeMillis()) { memoryCache.remove(key); null } else entry.first
    }

    private fun cachePut(key: String, value: String, seconds: Any?) = synchronized(memoryCache) {
        val ttl = seconds?.takeUnless { it is Undefined }?.let { Context.toNumber(it) }?.takeIf { it > 0 }
        memoryCache[key] = value to (if (ttl == null) 0L else System.currentTimeMillis() + (ttl * 1000).toLong())
    }

    private fun javaToJs(scope: Scriptable, value: Any?): Any? = Context.javaToJS(value, scope)

    private fun responseObject(cx: Context, scope: Scriptable, r: JsResponse): Scriptable {
        val headers = objectWith(cx, scope, buildMap {
            r.headers.forEach { (name, values) -> put(name.lowercase(Locale.ROOT), values.firstOrNull().orEmpty()) }
            put("get", function(scope) { args -> r.headers.entries.firstOrNull { it.key.equals(args.string(0), true) }?.value?.firstOrNull() })
            put("values", function(scope) { args ->
                cx.newArray(scope, (r.headers.entries.firstOrNull { it.key.equals(args.string(0), true) }?.value.orEmpty()).toTypedArray<Any>())
            })
            put("toString", function(scope) { r.headers.entries.joinToString("\n") { (k, v) -> v.joinToString("\n") { "$k: $it" } } })
        })
        return fields(ResponseObject(r).also {
            it.parentScope = scope
            it.prototype = ScriptableObject.getObjectPrototype(scope)
        }, mapOf(
            "body" to function(scope) { r.body },
            "code" to function(scope) { r.code },
            "url" to function(scope) { r.url },
            "headers" to function(scope) { args ->
                if (args.isEmpty()) headers else
                    cx.newArray(scope, (r.headers.entries.firstOrNull { it.key.equals(args.string(0), true) }?.value.orEmpty()).toTypedArray<Any>())
            },
            "toString" to function(scope) { r.body },
        ))
    }

    private fun checkTime() {
        if (Thread.currentThread().isInterrupted) throw SourceException("JS 执行已中断")
        if (System.nanoTime() >= (deadline.get() ?: Long.MAX_VALUE)) throw SourceException("JS 执行超时")
    }

    private fun function(scope: Scriptable, run: (Array<out Any>) -> Any?): BaseFunction =
        object : BaseFunction(scope, ScriptableObject.getFunctionPrototype(scope)) {
            override fun call(cx: Context, scope: Scriptable, thisObj: Scriptable, args: Array<out Any>): Any? {
                try {
                    checkTime()
                    val value = run(args)
                    checkTime()
                    return value
                } catch (e: Exception) {
                    throw WrappedException(e)
                }
            }
        }

    private fun objectWith(cx: Context, scope: Scriptable, fields: Map<String, Any>): Scriptable =
        fields(cx.newObject(scope), fields)

    private fun fields(target: Scriptable, fields: Map<String, Any>): Scriptable =
        target.apply { fields.forEach { (key, value) -> put(this, key, value) } }

    /** Response of java.connect / java.post; collapses to its body when a script returns it. */
    private class ResponseObject(val response: JsResponse) : NativeObject()

    private fun toJs(cx: Context, scope: Scriptable, value: Any?): Any? = when (value) {
        null, is String, is Number, is Boolean -> value
        is Map<*, *> -> cx.newObject(scope).apply {
            value.forEach { (key, item) -> put(this, key.toString(), toJs(cx, scope, item)) }
        }
        is List<*> -> cx.newArray(scope, value.map { toJs(cx, scope, it) }.toTypedArray())
        else -> value.ruleText()
    }

    private fun fromJs(value: Any?, depth: Int = 0): Any? {
        checkTime()
        if (depth > 64) throw SourceException("JS 结果嵌套过深或存在循环引用")
        return when (value) {
            null, Scriptable.NOT_FOUND, is Undefined -> null
            is CharSequence -> value.toString()
            is ResponseObject -> value.response.body
            is NativeArray -> ArrayList<Any?>(minOf(value.length, 256).toInt()).apply {
                for (item in value) add(fromJs(item, depth + 1))
            }
            is NativeObject -> value.ids.associate { key ->
                val item = if (key is Number) value.get(key.toInt(), value) else value.get(key.toString(), value)
                key.toString() to fromJs(item, depth + 1)
            }
            is Double -> {
                val integer = value.toLong()
                if (value in -9_007_199_254_740_991.0..9_007_199_254_740_991.0 && integer.toDouble() == value) integer else value
            }
            is Boolean, is Number -> value
            is org.mozilla.javascript.Wrapper -> value.unwrap().let { if (it is CharSequence) it.toString() else it }
            else -> Context.toString(value)
        }
    }

    private fun put(scope: Scriptable, key: String, value: Any?) = ScriptableObject.putProperty(scope, key, value)

    private fun Array<out Any>.string(index: Int): String =
        getOrNull(index)?.takeUnless { it is Undefined }?.let(Context::toString).orEmpty()

    private fun digest(text: String, algorithm: String): String =
        MessageDigest.getInstance(algorithm).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun formatTime(ms: String, pattern: String, zone: ZoneId): String =
        DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withZone(zone).format(Instant.ofEpochMilli(ms.toDouble().toLong()))

    private fun cipher(args: Array<out Any>, mode: Int): Cipher {
        val transformation = args.string(2).ifBlank { "AES/CBC/PKCS5Padding" }.replace("PKCS7Padding", "PKCS5Padding", ignoreCase = true)
        require(transformation.substringBefore('/').equals("AES", true)) { "只支持 AES 变换" }
        val key = SecretKeySpec(args.string(1).toByteArray(Charset.forName("UTF-8")), "AES")
        val iv = args.string(3)
        return Cipher.getInstance(transformation).apply {
            if (iv.isEmpty()) init(mode, key) else init(mode, key, IvParameterSpec(iv.toByteArray()))
        }
    }
}

private val JAVA_PACKAGES = setOf("lang", "util", "net", "nio", "security", "text", "io", "time", "math")

internal fun unwrapScript(text: String): String {
    val code = text.trim()
    return when {
        code.startsWith("@js:", ignoreCase = true) -> code.substring(4)
        code.startsWith("<js>", ignoreCase = true) && code.endsWith("</js>", ignoreCase = true) ->
            code.substring(4, code.length - 5)
        else -> code
    }
}
