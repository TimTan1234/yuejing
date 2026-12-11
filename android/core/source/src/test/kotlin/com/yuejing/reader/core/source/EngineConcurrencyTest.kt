package com.yuejing.reader.core.source

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlin.test.Test
import kotlin.test.assertEquals

class EngineConcurrencyTest {
    private fun source(root: String, name: String) = BookSource(
        bookSourceUrl = root,
        bookSourceName = name,
        searchUrl = "search?q={{key}}",
        ruleSearch = SearchRule(bookList = "@css:.r", name = "tag.a@text", author = "class.au@text", bookUrl = "tag.a@href"),
        ruleBookInfo = BookInfoRule(init = "@css:article", name = "tag.h1@text", author = "class.au@text", tocUrl = "tag.a@href"),
        ruleToc = TocRule(chapterList = "class.c", chapterName = "tag.a@text", chapterUrl = "tag.a@href"),
        ruleContent = ContentRule(content = "@css:div.body@html"),
    )

    private fun site(prefix: String, delayMs: Long) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val body = when {
                path.startsWith("/$prefix/search") -> """<div class="r"><a href="/$prefix/book">$prefix 书</a><span class="au">$prefix 作</span></div>"""
                path == "/$prefix/book" -> """<article><h1>$prefix 书</h1><span class="au">$prefix 作</span><a href="/$prefix/toc">目录</a></article>"""
                path == "/$prefix/toc" -> """<div class="c"><a href="/$prefix/c0">第一章</a></div>"""
                path == "/$prefix/c0" -> """<div class="body"><p>$prefix 正文</p></div>"""
                else -> "<p>?</p>"
            }
            return MockResponse().setBody(body).setBodyDelay(delayMs, TimeUnit.MILLISECONDS)
        }
    }

    @Test
    fun twoSourcesSearchInParallelWithCorrectResults() {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                val a = site("a", 300)
                val b = site("b", 300)
                override fun dispatch(request: RecordedRequest) =
                    if (request.path.orEmpty().startsWith("/a/")) a.dispatch(request) else b.dispatch(request)
            }
            server.start()
            val engine = SourceEngine(OkHttpClient())
            val sources = listOf("a", "b").map { source(server.url("/$it/").toString(), it) }
            val pool = Executors.newFixedThreadPool(2)
            val start = CountDownLatch(1)
            val begin = System.nanoTime()
            val futures = sources.map { s ->
                pool.submit<List<SearchResult>> { start.await(); engine.search(s, "x") }
            }
            start.countDown()
            val results = futures.map { it.get(10, TimeUnit.SECONDS) }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin)
            pool.shutdown()
            assertEquals(listOf("a 书"), results[0].map { it.name })
            assertEquals(listOf("b 书"), results[1].map { it.name })
            assert(elapsedMs < 580) { "sources ran serially: $elapsedMs ms" }
        }
    }

    @Test
    fun freshEngineReadsDetailTocAndContentWithoutSearch() {
        MockWebServer().use { server ->
            server.dispatcher = site("a", 0)
            server.start()
            val s = source(server.url("/a/").toString(), "a")
            val engine = SourceEngine(OkHttpClient())
            val detail = engine.bookDetail(s, server.url("/a/book").toString())
            val toc = engine.toc(s, detail)
            assertEquals(listOf("第一章"), toc.map { it.title })
            assertEquals("a 正文", engine.content(s, detail, toc[0], null))
        }
    }
}
