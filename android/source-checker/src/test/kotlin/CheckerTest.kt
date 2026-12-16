package com.yuejing.checker

import com.yuejing.reader.core.source.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.net.InetAddress
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.*

class CheckerTest {
    private val sample = Sample("https://test.example", "女频", "样本", "小明", 0, "test.example")
    private val source = BookSource(sample.id, "样本源", searchUrl = "/search?q={{key}}",
        ruleSearch = SearchRule(bookList = "li", name = "a@text", author = "b@text", bookUrl = "a@href"),
        ruleBookInfo = BookInfoRule(name = "h1@text", author = "b@text", tocUrl = "a@href"),
        ruleToc = TocRule(chapterList = "a", chapterName = "text", chapterUrl = "href"),
        ruleContent = ContentRule(content = "p@text"))
    private val target = Target(sample, ParsedSource(source, "{}"))
    private val normal = listOf("公告", "第1章", "第2章", "第3章", "第4章", "第5章")
    private val day = LocalDate.of(2026, 12, 16)

    private fun check(
        titles: List<String> = normal, previous: Int? = null, author: String = "小明",
        body: (String) -> String = { if (it == "/0") "通知" else it.repeat(180) }
    ): Result {
        val client = OkHttpClient.Builder().addInterceptor {
            val path = it.request().url.encodedPath
            val text = when (path) {
                "/search" -> "<li><a href=/wrong>样本</a><b>老王</b></li><li><a href=/book>样本</a><b>$author</b></li>"
                "/book" -> "<h1>样本</h1><b>小明</b><a href=/list>目录</a>"
                "/list" -> titles.mapIndexed { i, title -> "<a href=/$i>$title</a>" }.joinToString("")
                else -> "<p>${body(path)}</p>"
            }
            Response.Builder().request(it.request()).code(200).message("OK")
                .protocol(Protocol.HTTP_1_1).body(text.toResponseBody()).build()
        }.build()
        return try {
            checkBook(target, SourceEngine.withoutScripts(client), previous)
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test fun baseline() {
        val all = inputs()
        assertEquals(7, all.map { it.sample.id }.distinct().size)
        assertEquals(14, all.size)
        assertTrue(all.all { approved(it.rule!!) })
        assertEquals(17, all.single { it.sample.title == "修罗武神" }.sample.first)
    }

    @Test fun matchAndSkipNotice() {
        val r = check()
        assertTrue(r.passed, r.reason)
        assertEquals("2/3/4", r.positions)
        assertEquals("搜索", check(author = "老王").stage)
    }

    @Test fun badContentsAndCatalog() {
        assertEquals("疑似错误页", check { "404 Not Found" }.reason)
        assertEquals("章节正文重复", check { "正文".repeat(180) }.reason)
        assertEquals("疑似目录倒序", check(normal.reversed()).reason)
        assertEquals("目录减少超过30%", check(previous = 30).reason)
        assertEquals("网络超时", check { throw java.net.SocketTimeoutException("secret") }.reason)
    }

    @Test fun guardScriptsEvenWithoutStaticCheck() {
        assertFalse(approved(ParsedSource(source.copy(searchUrl = "/{{1+1}}"), "{}")))
        val client = OkHttpClient.Builder().addInterceptor { throw Stop("not expected") }.build()
        val error = assertFailsWith<SourceException> {
            SourceEngine.withoutScripts(client).search(source.copy(searchUrl = "/{{1+1}}"), "书")
        }
        assertContains(error.message.orEmpty(), "脚本已禁用")
        client.dispatcher.executorService.shutdown()
    }

    @Test fun privateDestinationsAndRedirects() {
        for (ip in listOf("127.0.0.1", "192.168.1.1", "100.64.0.1", "::1", "fc00::1", "169.254.1.1"))
            assertFalse(publicAddress(InetAddress.getByName(ip)))
        val base = OkHttpClient()
        val budget = Budget(sample.host)
        val client = budget.client(base).newBuilder().addInterceptor {
            val request = it.request()
            val dest = when (request.url.encodedPath) {
                "/same" -> "results/"
                "/other" -> "https://other.example/"
                else -> null
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
                .apply { if (dest != null) header("Location", dest) }
                .code(if (dest != null) 302 else if (request.url.encodedPath == "/limit") 429 else 200)
                .body("ok".toResponseBody()).build()
        }.build()
        fun get(path: String) = client.newCall(okhttp3.Request.Builder().url(sample.id + path).build())
            .execute().use { it.request.url.encodedPath }
        assertEquals("/results/", get("/same"))
        assertFailsWith<Stop> { get("/other") }
        assertFailsWith<Stop> { get("/limit") }
        assertTrue(budget.paused)
        assertFailsWith<Stop> { get("/same") }
        assertEquals(4, budget.requests)
    }

    @Test fun isolationAndDailyTotals() {
        val other = sample.copy(id = "https://other.example", host = "other.example", title = "另一本")
        val bad = target.copy(rule = ParsedSource(source.copy(searchUrl = "/{{bad()}}"), "{}"))
        val rows = runChecks(listOf(bad, Target(other, null)), emptyMap())
        assertEquals(listOf("规则未经批准", "规则缺失或重复"), rows.map { it.reason })
        assertTrue(rows.all { it.requests == 0 })
        val dir = Files.createTempDirectory("week")
        try {
            History(dir).use { db ->
                for (offset in 0L..7L) {
                    val date = day.plusDays(offset)
                    val results = inputs().map { Result(it, "搜索", "网络超时") }
                    db.save(date, results)
                    if (offset == 7L) {
                        val report = db.report(date, results)
                        assertContains(report, "7/7 天，共 98 组")
                        assertFalse(report.contains("安排修复"))
                        assertContains(report, "多站异常")
                    }
                }
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun historyCountsOnlyDistinctDaysAndMatchingVersions() {
        val dir = Files.createTempDirectory("checks")
        try {
            History(dir).use { db ->
                val second = target.copy(sample = sample.copy(title = "样本二"))
                val failed = listOf(target, second).map { Result(it, "正文", "章节正文重复") }
                repeat(2) { db.save(day, failed) }
                assertFalse(db.report(day, failed).contains("安排修复"))
                val tomorrow = day.plusDays(1)
                db.save(tomorrow, failed)
                assertContains(db.report(tomorrow, failed), "安排修复")
                val newRule = target.copy(rule = ParsedSource(source, "new"))
                db.save(tomorrow, listOf(failed.first().copy(target = newRule)))
                assertFalse(db.report(tomorrow, failed).contains("安排修复"))
                db.save(tomorrow, listOf(check()))
                assertEquals(6, db.baseline(target))
                db.publishReport(tomorrow, failed)
                assertTrue(Files.exists(dir.resolve("$tomorrow.md")))
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
