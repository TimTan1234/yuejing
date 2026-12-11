package com.yuejing.reader.core.source

import java.security.MessageDigest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class JsEngineTest {
    private val messages = mutableListOf<String>()
    private val calls = mutableListOf<Pair<String, JsPost?>>()
    private val frame = RuleFrame(
        BookSource("https://test.example/", "测试", jsLib = "function prefix(s) { return '库:' + s; }"),
        SourceState().apply {
            keyword = "小说"
            page = 2
            book = BookDetail("书", "作者", "https://test.example/book", "https://test.example/toc", null, null, null, null, null)
            chapter = TocChapter("章", "https://test.example/chapter", false)
        },
        "https://test.example/path/",
        "<p>甲</p><p>乙</p>",
    )
    private val js = JsEngine(
        { url, _, _, post -> calls.add(url to post); "响应" },
        { _, _, key -> if (key == "session") "abc" else "session=abc" },
        messages::add,
    )

    @Test
    fun jsLibAndVariablesAreAvailableAndStateIsSharedWithRules() {
        assertEquals("库:小说2书作者章", js.eval("prefix(key + page + book.name + book.author + chapter.title)", frame))
        assertEquals("https://test.example/", js.eval("source.getKey()", frame))
        assertEquals("https://test.example/toc", js.eval("book.tocUrl", frame))
        js.eval("book.putVariable('书变量'); source.putVariable('源变量'); java.put('id', '共享');", frame)
        assertEquals("书变量源变量共享", js.eval("book.getVariable() + source.getVariable() + java.get('id')", frame))
        assertEquals("共享", AnalyzeRule(js::eval).text("@get:{id}", frame))
    }

    @Test
    fun remoteJsLibrariesAreFetchedOnceAndExecutedForEveryScript() {
        var downloads = 0
        val engine = JsEngine({ url, frame, _, _ ->
            assertEquals("/lib.js", url)
            assertEquals("https://test.example/", frame.baseUrl)
            downloads++
            "function libraryName() { return '远程库'; }"
        }, { _, _, _ -> "" }, {})
        val remote = frame.copy(source = frame.source.copy(jsLib = """{"library":"/lib.js"}"""))
        repeat(2) { assertEquals("远程库", engine.eval("libraryName()", remote)) }
        assertEquals(1, downloads)
    }

    @Test
    fun helpersCoverEncodingDigestsAesAndFormatting() {
        assertEquals("5Lit5paH", js.eval("java.base64Encode('中文')", frame))
        assertEquals("中文", js.eval("java.base64Decode('5Lit5paH')", frame))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", js.eval("java.md5Encode('abc')", frame))
        assertEquals("3cd24fb0d6963f7d", js.eval("java.md5Encode16('abc')", frame))
        assertEquals("%E4%B8%AD%20%E6%96%87", js.eval("java.encodeURI('中 文')", frame))
        assertEquals("%D6%D0%20%CE%C4", js.eval("java.encodeURI('中 文', 'gbk')", frame))
        assertEquals("中文", js.eval("java.hexDecodeToString('e4b8ade69687')", frame))
        val digest = MessageDigest.getInstance("SHA-256").digest("abc".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(digest, js.eval("java.digestHex('abc','SHA-256')", frame))
        assertTrue((js.eval("java.timeFormat(0)", frame) as String).matches(Regex("\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}")))
        assertEquals("1970/01/01 08:00", js.eval("java.timeFormatUTC(0, 'yyyy/MM/dd HH:mm', 8)", frame))
        assertEquals("甲\n乙&丙", js.eval("""java.htmlFormat('<p>甲<br>乙&amp;丙</p>')""", frame))
        assertEquals("中文", js.eval("""
            var key = '0123456789abcdef', iv = 'abcdef0123456789', mode = 'AES/CBC/PKCS5Padding';
            var code = java.aesEncodeToBase64String('中文', key, mode, iv);
            java.aesBase64DecodeToString(code, key, mode, iv);
        """.trimIndent(), frame))
        assertEquals(4, UUID.fromString(js.eval("java.randomUUID()", frame) as String).version())
        assertEquals(SOURCE_USER_AGENT, js.eval("java.getWebViewUA()", frame))
        assertEquals(SOURCE_USER_AGENT, js.eval("java.getUserAgent()", frame))
        assertTrue((js.eval("java.androidId()", frame) as String).matches(Regex("[a-fA-F0-9]{16}")))
    }

    @Test
    fun helpersUseCurrentContentAndExposeCookiesAndNetworkCallbacks() {
        assertEquals("甲\n乙", js.eval("java.getString('tag.p@text')", frame))
        assertEquals(listOf("甲", "乙"), js.eval("java.getStringList('tag.p@text')", frame))
        assertEquals("https://test.example/api/新", js.eval("""
            java.setContent('<p>新</p>', '/api/');
            baseUrl + java.getString('tag.p@text');
        """.trimIndent(), frame))
        assertEquals("X", js.eval("java.setContent({data:'X'}); java.getString('$.data');", frame))
        assertEquals("session=abc", js.eval("cookie.getCookie('/')", frame))
        assertEquals("session=abc", js.eval("java.getCookie('/')", frame))
        assertEquals("abc", js.eval("java.getCookie('/', 'session')", frame))
        assertEquals("响应", js.eval("java.ajax('/api,{\"method\":\"GET\"}')", frame))
        assertEquals("响应", js.eval("""java.post('/post', 'q=1', {'X-Token': 'T'})""", frame))
        assertEquals("响应", js.eval("""java.post('/post2', 'q=2', '{"X-Token":"U"}')""", frame))
        assertEquals(listOf(
            "/api,{\"method\":\"GET\"}" to null,
            "/post" to JsPost("q=1", mapOf("X-Token" to "T")),
            "/post2" to JsPost("q=2", mapOf("X-Token" to "U")),
        ), calls)
        js.eval("java.log('日志'); java.toast('短提示'); java.longToast('长提示');", frame)
        assertEquals(listOf("日志", "短提示", "长提示"), messages)
    }

    @Test
    fun unsupportedHostFunctionsAndJavaReflectionAreBlocked() {
        val failure = assertFailsWith<SourceException> { js.eval("java.t2s('a')", frame) }
        assertEquals("不支持的 JS 函数：t2s", failure.message)
        assertEquals(listOf("不支持的 JS 函数：t2s"), messages)
        assertFailsWith<SourceException> { js.eval("Packages.java.lang.System.getProperty('java.home')", frame) }
    }

    @Test
    fun interruptsInfiniteScriptsAndLibraries() {
        val engine = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {}, timeoutMs = 150)
        val start = System.nanoTime()
        for (sample in listOf(frame to "while (true) {}", frame.copy(source = frame.source.copy(jsLib = "while (true) {}")) to "1")) {
            val failure = assertFailsWith<SourceException> { engine.eval(sample.second, sample.first) }
            assertTrue(failure.message.orEmpty().contains("超时"))
        }
        assertTrue(System.nanoTime() - start < 5_000_000_000L)
        assertEquals("库:好", engine.eval("prefix('好')", frame))
    }
}
