package com.yuejing.reader.core.source

import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SourceEngineTest {
    @Test
    fun htmlGbkSourceRunsSearchDetailTwoCatalogPagesAndTwoContentPages() = MockWebServer().use { server ->
        server.start()
        val root = server.url("/source/").toString()
        val source = BookSource(
            bookSourceUrl = root,
            bookSourceName = "本地 GBK 示例",
            searchUrl = """search?q={{key}}&page={{page}},{"charset":"gbk"}""",
            ruleSearch = SearchRule(
                bookList = "@css:.result", name = "tag.a@text", author = "class.author@text",
                bookUrl = "tag.a@href",
            ),
            ruleBookInfo = BookInfoRule(
                init = "@css:article", name = "tag.h1@text", author = "class.author@text",
                tocUrl = "tag.a@href",
            ),
            ruleToc = TocRule(
                chapterList = "class.chapter", chapterName = "tag.a@text", chapterUrl = "tag.a@href",
                isVolume = "tag.a@data-volume", nextTocUrl = "@css:a.more@href",
            ),
            ruleContent = ContentRule(
                content = "@css:div.body@html", nextContentUrl = "@css:a.more@href", replaceRegex = "##广告##",
            ),
        )

        server.enqueue(gbk("""<div class="result"><a href="../book/1">中文书</a><span class="author">作者</span></div>"""))
        server.enqueue(gbk("""<article><h1>中文书详情</h1><span class="author">作者甲</span><a href="1/toc">目录</a></article>""", httpCharset = true))
        server.enqueue(gbk("""
            <meta charset="gbk">
            <div class="chapter"><a href="volume" data-volume="true">第一卷</a></div>
            <div class="chapter"><a href="c1">第一章</a></div>
            <a class="more" href="toc?page=2">下一页</a>
        """.trimIndent()))
        server.enqueue(gbk("""
            <meta http-equiv="Content-Type" content="text/html; charset=gbk">
            <div class="chapter"><a href="c1">重复章</a></div>
            <div class="chapter"><a href="c2">第二章</a></div>
            <a class="more" href="toc">返回第一页</a>
        """.trimIndent()))
        server.enqueue(gbk("""<meta charset="gbk"><div class="body"><p>第一段</p><div>广告正文<br>下一行 &amp; 余文</div></div><a class="more" href="c1?p=2">下一页</a>"""))
        server.enqueue(gbk("""<meta charset="gbk"><div class="body"><p>第二页</p></div><a class="more" href="c2">下一章</a>"""))
        val logs = mutableListOf<String>()
        val engine = SourceEngine(OkHttpClient(), logs::add)
        val search = engine.search(source, "中文", page = 2).single()
        assertEquals("中文书", search.name)
        assertEquals("作者", search.author)
        assertEquals(server.url("/book/1").toString(), search.bookUrl)
        val detail = engine.bookDetail(source, search.bookUrl)
        assertEquals("中文书详情", detail.name)
        assertEquals("作者甲", detail.author)
        assertEquals(server.url("/book/1/toc").toString(), detail.tocUrl)
        val toc = engine.toc(source, detail)
        assertEquals(listOf("第一卷", "第一章", "第二章"), toc.map { it.title })
        assertTrue(toc.first().isVolume)
        assertEquals("第一段\n正文\n下一行 & 余文\n第二页", engine.content(source, detail, toc[1], toc[2].url))
        assertEquals(6, server.requestCount)
        assertEquals("/source/search?q=%D6%D0%CE%C4&page=2", requestPath(server))
        assertEquals("/book/1", requestPath(server))
        assertEquals("/book/1/toc", requestPath(server))
        assertEquals("/book/1/toc?page=2", requestPath(server))
        assertEquals("/book/1/c1", requestPath(server))
        assertEquals("/book/1/c1?p=2", requestPath(server))
        assertTrue(logs.any { it.contains("响应 200") })
        assertTrue(logs.any { it.contains("目录：3 章") })
    }

    @Test
    fun jsonSourceRunsAllStepsAndSharesJsVariablesAndCookies() = MockWebServer().use { server ->
        server.start()
        val source = BookSource(
            bookSourceUrl = server.url("/").toString(),
            bookSourceName = "本地 JSON 示例",
            jsLib = "function label(s) { return '[' + s + ']'; }",
            searchUrl = """api/search,{"method":"POST","body":"keyword={{key}}"}""",
            ruleSearch = SearchRule(
                bookList = "$.items[*]",
                name = "@js: java.put('saved', result.name); book.putVariable('B'); label(result.name)",
                author = "$.author", bookUrl = "$.url",
            ),
            ruleBookInfo = BookInfoRule(
                init = "$.data", name = "@js: java.get('saved') + book.getVariable()",
                author = "$.author", tocUrl = "@js: result.index",
            ),
            ruleToc = TocRule(
                chapterList = "$.chapters[*]", chapterName = "@js: label(result.title)", chapterUrl = "$.url",
            ),
            ruleContent = ContentRule(
                content = """@js: var path = java.getString('$.endpoint'); var token = java.getCookie(baseUrl, 'session');
                    var payload = JSON.parse(java.post(path, 'value=1', {'X-Session': token}));
                    java.setContent(payload.html);
                    java.getString('tag.p@html');""".trimIndent(),
            ),
        )
        server.enqueue(json("""{"items":[{"url":"/book","name":"书","author":"作者"}]}""").addHeader("Set-Cookie", "session=demo; Path=/"))
        server.enqueue(json("""{"data":{"author":"新作者","index":"/toc"}}"""))
        server.enqueue(json("""{"chapters":[{"title":"一章","url":"/chapter"}]}"""))
        server.enqueue(json("""{"endpoint":"/ajax"}"""))
        server.enqueue(json("""{"html":"<p>正文甲</p><p>正文乙</p>"}"""))
        val engine = SourceEngine(OkHttpClient())
        val found = engine.search(source, "测试").single()
        assertEquals("[书]", found.name)
        val detail = engine.bookDetail(source, found.bookUrl)
        assertEquals("书B", detail.name)
        assertEquals("新作者", detail.author)
        val chapters = engine.toc(source, detail)
        assertEquals("[一章]", chapters.single().title)
        assertEquals("正文甲\n正文乙", engine.content(source, detail, chapters.single(), null))
        val search = assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("POST", search.method)
        assertEquals("keyword=%E6%B5%8B%E8%AF%95", search.body.readUtf8())
        repeat(3) { assertEquals("session=demo", assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)).getHeader("Cookie")) }
        val ajax = assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("POST", ajax.method)
        assertEquals("/ajax", ajax.path)
        assertEquals("demo", ajax.getHeader("X-Session"))
        assertEquals("value=1", ajax.body.readUtf8())
    }

    @Test
    fun failuresIdentifyStageAndRuleAndUnsupportedSourcesDoNotRequest() = MockWebServer().use { server ->
        server.start()
        val base = BookSource(server.url("/").toString(), "测试", searchUrl = "/search",
            ruleSearch = SearchRule(bookList = "@css:[", name = "text"))
        val engine = SourceEngine(OkHttpClient())
        val unsupported = assertFailsWith<SourceException> { engine.search(base.copy(bookSourceType = 1), "书") }
        assertTrue(unsupported.message.orEmpty().contains("搜索") && unsupported.message.orEmpty().contains("bookSourceType"))
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setBody("<p>响应</p>"))
        val failure = assertFailsWith<SourceException> { engine.search(base, "书") }
        assertTrue(failure.message.orEmpty().contains("搜索") && failure.message.orEmpty().contains("bookList：@css:["))
    }

    @Test
    fun supportsDataTocUrlTrailingJsRegexAndChapterTitleInTocUrl() = MockWebServer().use { server ->
        server.start()
        val baseUrl = server.url("/").toString().removeSuffix("/")
        server.enqueue(json("""{"name":"明月","intro":"简介手机地址："}"""))
        server.enqueue(json("""{"chapterlist":[{"id":"1","title":"🔒第一章"},{"id":"2","title":"第二章"}]}"""))

        val source = BookSource(
            bookSourceUrl = baseUrl,
            bookSourceName = "晋江兼容测试",
            ruleBookInfo = BookInfoRule(
                name = "$.name",
                intro = "@js:\nresult = String(java.getString('$.intro'));\n##手机地址：",
                tocUrl = "@js:\nresult = 'data:token;base64,' + java.base64Encode('novelId=123');",
            ),
            ruleToc = TocRule(
                chapterList = "<js>\nvar decoded = java.base64Decode(baseUrl.split(',')[1]);\nresult = java.ajax('$baseUrl/toc?' + decoded);\n</js>\n$.chapterlist[*]",
                chapterName = "$.title",
                chapterUrl = "$.id\n<js>\nresult = String(chapter.title).indexOf('🔒') >= 0 ? '$baseUrl/vip/' + result : '$baseUrl/free/' + result;\n</js>",
            ),
        )
        val engine = SourceEngine(OkHttpClient())
        val detail = engine.bookDetail(source, "$baseUrl/detail")
        assertEquals("简介", detail.intro)
        assertTrue(detail.tocUrl.startsWith("data:token;base64,"))

        val toc = engine.toc(source, detail)
        assertEquals(2, toc.size)
        assertEquals("🔒第一章", toc[0].title)
        assertEquals("$baseUrl/vip/1", toc[0].url)
        assertEquals("$baseUrl/free/2", toc[1].url)
    }

    private fun requestPath(server: MockWebServer): String? =
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)).path

    private fun gbk(body: String, httpCharset: Boolean = false): MockResponse =
        MockResponse().setHeader("Content-Type", if (httpCharset) "text/html; charset=GBK" else "text/html")
            .setBody(Buffer().write(body.toByteArray(Charset.forName("GBK"))))

    private fun json(body: String): MockResponse = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
}
