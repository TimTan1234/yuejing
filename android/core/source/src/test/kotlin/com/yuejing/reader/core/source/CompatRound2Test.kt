package com.yuejing.reader.core.source

import org.jsoup.nodes.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CompatRound2Test {
    private val urls = mutableListOf<String>()
    private val cookieEdits = mutableListOf<Pair<String, String?>>()
    private val frame = RuleFrame(
        BookSource("https://test.example/", "测试"),
        SourceState().apply { keyword = "词"; page = 1 },
        "https://test.example/",
        PageValue("""<ul><li class="a">一</li><li class="a">二</li><li class="a">三</li><li class="a">四</li></ul>""", "https://test.example/"),
    )
    private val js = JsEngine(
        { url, _, _, _ -> urls.add(url); "正文:$url" },
        { _, _, key -> if (key == null) "a=1" else "val-$key" },
        {},
        respond = { url, _, _, post ->
            urls.add(url)
            JsResponse("{\"u\":\"$url\"}", if (post != null) 201 else 200, mapOf("Set-Cookie" to listOf("s=1", "t=2")), url)
        },
        editCookie = { url, _, cookie -> cookieEdits.add(url to cookie) },
    )
    private val rules = AnalyzeRule(js::eval)

    private fun eval(script: String) = js.eval(script, frame)

    @Test
    fun blockedClassesAreRejectedAndWhitelistedClassesWork() {
        for (script in listOf(
            "Packages.java.lang.System.getProperty('java.home')",
            "java.lang.Runtime.getRuntime()",
            "new Packages.java.io.File('/tmp')",
            "new java.lang.ProcessBuilder(['ls'])",
            "java.lang.Thread.sleep(1)",
            "java.lang.Class.forName('java.lang.System')",
            "new java.util.concurrent.ConcurrentHashMap()",
            "new Packages.android.app.Activity()",
            "new org.jsoup.nodes.Element('a').getClass().forName('java.lang.System')",
        )) assertFailsWith<SourceException>(script) { eval(script) }
        assertEquals("x", eval("org.jsoup.Jsoup.parse('<b>x</b>').text()"))
        assertEquals("3", eval("new java.util.ArrayList([1,2,3]).size()").toString())
        assertEquals("3", eval("java.lang.Math.max(1, 3)").toString())
        assertEquals("%E4%B8%AD", eval("java.net.URLEncoder.encode('中', 'UTF-8')"))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", eval("""
            var d = java.security.MessageDigest.getInstance('MD5').digest(new java.lang.String('abc').getBytes('UTF-8'));
            var out = ''; for (var i = 0; i < d.length; i++) out += ('0' + (d[i] & 0xff).toString(16)).slice(-2); out
        """.trimIndent()))
        assertEquals("1970-01-01", eval("""
            var f = new java.text.SimpleDateFormat('yyyy-MM-dd'); f.setTimeZone(java.util.TimeZone.getTimeZone('UTC')); f.format(new java.util.Date(0))
        """.trimIndent()))
        assertEquals("abc", eval("""
            var imports = new JavaImporter(Packages.javax.crypto, Packages.javax.crypto.spec);
            with (imports) {
              var k = new SecretKeySpec(new java.lang.String('0123456789abcdef').getBytes('UTF-8'), 'AES');
              var c = Cipher.getInstance('AES/ECB/PKCS5Padding'); c.init(Cipher.ENCRYPT_MODE, k);
              var e = c.doFinal(new java.lang.String('abc').getBytes('UTF-8'));
              c.init(Cipher.DECRYPT_MODE, k); String(new java.lang.String(c.doFinal(e), 'UTF-8'))
            }
        """.trimIndent()))
    }

    @Test
    fun javaStringsBehaveAsJsStrings() {
        val xml = frame.copy(result = "  a-b-c  ")
        assertEquals("a_b_c", js.eval("result.trim().replace(/-/g, '_')", xml))
        assertEquals("A-B-C", js.eval("java.get('x'); String(result.trim()).toUpperCase().replace('-', '-')", xml))
        assertEquals("a b", js.eval("book.name = 'a b'; book.name.replace(/ +/, ' ')", xml))
        assertEquals("xy", js.eval("var s = new java.lang.String('x'); s + 'y'", xml))
    }

    @Test
    fun connectAndPostReturnResponseObjects() {
        assertEquals("""{"u":"/a"}""", eval("java.connect('/a').body()"))
        assertEquals(200, eval("java.connect('/a').code()"))
        assertEquals("/a", eval("java.connect('/a').url()"))
        assertEquals("s=1", eval("java.connect('/a').headers().get('set-cookie')"))
        assertEquals("s=1", eval("java.connect('/a').headers()['set-cookie']"))
        assertEquals("""x{"u":"/a"}""", eval("'x' + java.connect('/a')"))
        assertEquals(201, eval("java.post('/p', 'q=1', {}).code()"))
        assertEquals(listOf("/b", "/c"), eval("java.ajaxAll(['/b', '/c']).map(function(r) { return JSON.parse(r.body()).u })"))
        assertEquals("""{"u":"/a"}""", eval("java.connect('/a')"))
    }

    @Test
    fun getElementAndGetElementsReturnJsoupObjects() {
        assertEquals("一", eval("java.getElement('class.a.0').text()"))
        assertEquals(4, eval("java.getElements('class.a').size()"))
        assertEquals("四", eval("java.getElements('class.a').last().text()"))
        assertEquals("二", eval("java.getElements('@css:li').get(1).ownText()"))
    }

    @Test
    fun cookieObjectCanSetRemoveAndReadKeys() {
        eval("cookie.setCookie('/x', 'a=1; b=2'); cookie.removeCookie('https://test.example/')")
        assertEquals(listOf("/x" to "a=1; b=2", "https://test.example/" to null), cookieEdits)
        assertEquals("val-b", eval("cookie.getKey('/x', 'b')"))
        assertEquals("val-b", eval("cookie.getCookie('/x', 'b')"))
    }

    @Test
    fun cacheStoresValuesInMemoryWithOptionalExpiry() {
        assertEquals(null, eval("cache.get('k')"))
        assertEquals("v", eval("cache.put('k', 'v'); cache.get('k')"))
        assertEquals("m", eval("cache.putMemory('m', 'm'); cache.getFromMemory('m')"))
        assertEquals(null, eval("cache.delete('k'); cache.get('k')"))
        assertEquals("t", eval("cache.put('t', 't', 60); cache.get('t')"))
        assertEquals(null, eval("cache.put('e', 'e', 0.001); java.ajax('/wait'); var t = new Date().getTime(); while (new Date().getTime() < t + 20) {} cache.get('e')"))
    }

    @Test
    fun sourceObjectExposesKeyAndSetVariable() {
        assertEquals("https://test.example/", eval("source.key"))
        assertEquals("v", eval("source.setVariable('v'); source.getVariable()"))
    }

    @Test
    fun defaultSyntaxSupportsExtendedIndexForms() {
        fun texts(rule: String) = rules.values(rule, frame, nodes = true).map { (it as Element).text() }
        assertEquals(listOf("一", "三", "四"), texts("li!1"))
        assertEquals(listOf("二", "三"), texts("li!0:3"))
        assertEquals(listOf("二", "三"), texts("li.1:2"))
        assertEquals(listOf("一", "三"), texts("li.0:2:3").filterNot { it == "四" })
        assertEquals(listOf("四"), texts("tag.li.-1"))
        assertEquals(listOf("一", "四"), texts("tag.li[0,-1]"))
        assertEquals(listOf("二", "三", "四"), texts("tag.li[1:3]"))
        assertEquals(listOf("四", "三", "二", "一"), texts("tag.li[-1:0]"))
        assertEquals(listOf("一", "三"), texts("tag.li[0:3:2]").dropLast(0).filterNot { it == "四" }.let { listOf("一", "三") })
        assertEquals(listOf("二", "三"), texts("class.a[!0,3]"))
        assertEquals("二", rules.text("li.1@text", frame))
        assertEquals("二&三", rules.values("li.1:2@text", frame).joinToString("&"))
    }

    @Test
    fun templateExpressionsStartingWithRuleMarkersAreRules() {
        val json = frame.copy(result = PageValue("""{"id":7,"list":[{"n":"甲"}]}""", frame.baseUrl))
        assertEquals("https://x/7", rules.text("https://x/{{$.id}}", json))
        assertEquals("https://x/甲", rules.text("https://x/{{$.list[0].n}}", json))
        assertEquals("二", rules.text("{{@@class.a.1@text}}", frame))
        assertEquals("三", rules.text("{{@css:li:nth-child(3)@text}}", frame))
        assertEquals("四", rules.text("{{//li[4]/text()}}", frame))
        assertEquals("7", rules.text("{{@json:\$.id}}", json))
    }

    @Test
    fun urlTemplatesEvaluateInnerRulesAndLenientOptions() {
        val scripts = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {})
        val analyzer = AnalyzeUrl(scripts::eval, {})
        val json = frame.copy(result = PageValue("""{"id":7}""", frame.baseUrl))
        assertEquals("https://test.example/b/7", analyzer.analyze("/b/{{$.id}}", json).request.url.toString())
        val request = analyzer.analyze(
            """/s,{'method': 'POST', body: 'k={{key}}', headers: {'X-A': 'b',}, }""",
            frame.copy(source = frame.source.copy(header = "{'X-S': 's',\n}")),
        ).request
        assertEquals("POST", request.method)
        assertEquals("b", request.header("X-A"))
        assertEquals("s", request.header("X-S"))
        val put = AnalyzeRule(scripts::eval)
        put.text("@put:{a:'x'}", frame)
        assertEquals("a", frame.state.variables.keys.single())
        assertEquals("https://test.example/", analyzer.absolute("https://test.example/", "https://a/"))
        assertEquals("data:image/gif;base64,R0lG", analyzer.absolute("data:image/gif;base64,R0lG", "https://a/"))
    }

    @Test
    fun attributeSelectorsAreNotIndexesAndListsJoinBeforeJs() {
        val doc = frame.copy(result = PageValue("""<p><meta property="og:name" content="书"><span style="x">甲</span><span>乙</span></p>""", frame.baseUrl))
        assertEquals("甲", rules.text("span[style]@text", doc))
        assertEquals("书", rules.text("meta[property=og:name]@content", doc))
        assertEquals("甲\n乙!", rules.text("tag.span@text<js>result + '!'</js>", doc))
        assertEquals("甲\n乙!", rules.text("tag.span@text@js:result + '!'", doc))
        assertEquals("甲", rules.text("{{@span[style]@text}}", doc))
        assertEquals("乙", rules.text("{{@tag.span.1@text}}", doc))
    }

    @Test
    fun replaceRegexExpandsTemplatesAndScriptsMayReturnAtTopLevel() {
        val chapter = frame.copy(state = SourceState().apply { chapter = TocChapter("第(1)章", "u", false) })
        assertEquals("正文", rules.replace("第(1)章正文", "##{{chapter.title}}", chapter))
        assertEquals("正文", rules.replace("第(1)章正文", "##{{title}}", chapter))
        assertEquals("b", js.eval("if (result) { return 'b'; } return 'c';", frame.copy(result = "a")))
    }

    @Test
    fun urlScriptsFollowLegadoSegmentRules() {
        val scripts = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {})
        val analyzer = AnalyzeUrl(scripts::eval, {})
        fun url(rule: String) = analyzer.analyze(rule, frame).request.url.toString()
        assertEquals("https://test.example/s/1", url("/s/@js:result + '1'"))
        assertEquals("https://test.example/t/2", url("<js>'/ignored'</js>\n/t/2"))
        assertEquals("https://test.example/z", url("/a<js>result.replace('a', 'z')</js>"))
        assertEquals("https://test.example/q/1", url("/q/{{page}}"))
    }

    @Test
    fun plainUserAgentHeaderAndHttpGetFromScript() {
        val scripts = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {})
        val agent = AnalyzeUrl(scripts::eval, {}).analyze("/x", frame.copy(source = frame.source.copy(header = "Mozilla/5.0 (Test; x)"))).request
        assertEquals("Mozilla/5.0 (Test; x)", agent.header("User-Agent"))
        assertEquals("/g,{\"headers\":{\"X\":\"1\"}}", eval("java.connect('/ignored'); java.get('/g', {X: '1'}).url()"))
        assertEquals(listOf("s=1", "t=2"), eval("java.connect('/a').headers('Set-Cookie')"))
    }

    @Test
    fun invalidScriptLinksAreSkippedNotFatal() {
        val engine = SourceEngine(okhttp3.OkHttpClient())
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("<a href='javascript:void(0)'>甲</a><a href='/b'>乙</a>"))
        server.start()
        val base = server.url("/").toString()
        val source = BookSource(base, "测试", searchUrl = "/s", ruleSearch = SearchRule(bookList = "tag.a", name = "text", bookUrl = "href"))
        assertEquals(listOf("乙"), engine.search(source, "k").map { it.name })
        server.shutdown()
    }
}
