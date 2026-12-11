package com.yuejing.reader.core.source

import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnalyzeUrlTest {
    @Test
    fun expandsKeyPageAndJsWithGbkAndResolvesRelativeUrls() {
        val frame = RuleFrame(
            BookSource("https://test.example/", "测试", header = """{"X-Test":"source","Accept":"text/html"}"""),
            SourceState().apply { keyword = "中文"; page = 2 },
            "https://test.example/folder/current",
        )
        val scripts = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {})
        val messages = mutableListOf<String>()
        val analyzed = AnalyzeUrl(scripts::eval, messages::add).analyze(
            """../query?q={{key}}&page={{page}}&index={{page+1}},{"charset":"gbk","webView":true,"headers":{"X-Test":"option"}}""",
            frame,
        )
        assertEquals("https://test.example/query?q=%D6%D0%CE%C4&page=2&index=3", analyzed.request.url.toString())
        assertEquals("GBK", analyzed.charset?.name())
        assertEquals("option", analyzed.request.header("X-Test"))
        assertEquals("text/html", analyzed.request.header("Accept"))
        assertEquals(SOURCE_USER_AGENT, analyzed.request.header("User-Agent"))
        assertTrue(messages.single().contains("webView"))
    }

    @Test
    fun postSupportsFormAndStructuredJsonAndScriptHeaders() {
        val frame = RuleFrame(
            BookSource("https://test.example/", "测试", header = "@js: ({'X-Token': 'one'})"),
            SourceState().apply { keyword = "中文"; page = 3 },
            "https://test.example/",
        )
        val scripts = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {})
        val analyzer = AnalyzeUrl(scripts::eval, {})
        val form = analyzer.analyze("""/search,{"method":"POST","body":"q={{key}}&p={{page}}","charset":"gbk"}""", frame).request
        assertEquals("POST", form.method)
        assertEquals("q=%D6%D0%CE%C4&p=3", Buffer().also { form.body!!.writeTo(it) }.readUtf8())
        assertEquals("one", form.header("X-Token"))
        val json = analyzer.analyze("""/search,{"method":"POST","body":{"q":"{{key}}","page":{{page}}}}""", frame).request
        assertEquals("""{"q":"中文","page":3}""", Buffer().also { json.body!!.writeTo(it) }.readUtf8())
    }
}
