package com.yuejing.reader.core.source

import org.jsoup.nodes.Element
import kotlin.test.Test
import kotlin.test.assertEquals

class AnalyzeRuleTest {
    private val state = SourceState()
    private val source = BookSource("https://test.example/", "测试")
    private val scripts = JsEngine({ _, _, _, _ -> "" }, { _, _, _ -> "" }, {})
    private val rules = AnalyzeRule(scripts::eval)
    private val page = RuleFrame(source, state, source.bookSourceUrl, PageValue("""
        <main id="catalog"><div class="item">甲<a href="/a">子</a></div>
        <div class="item">乙<a href="/b">子</a></div><div class="item">丙<a href="/c">子</a></div></main>
    """.trimIndent(), source.bookSourceUrl))

    @Test
    fun defaultSelectorsSupportIndicesExclusionAndElementTypes() {
        assertEquals("/a", rules.text("class.item.0@tag.a@href", page))
        assertEquals("/c", rules.text("class.item.-1@tag.a@href", page))
        assertEquals("/b", rules.text("class.item!0:-1@tag.a@href", page))
        assertEquals("乙", rules.text("id.catalog@children.1@ownText", page))
        assertEquals("丙", rules.text("text.丙@textNodes", page))
        assertEquals("甲<a href=\"/a\">子</a>", rules.text("class.item.0@html", page))
        assertEquals("<a href=\"/a\">子</a>", rules.text("class.item.0@tag.a@all", page))
    }

    @Test
    fun cssXpathJsonPathAndInlinePathsReturnExpectedValues() {
        assertEquals("/b", rules.text("@css:main a[href='/b']@href", page))
        assertEquals("/a", rules.values("@XPath://main/div[1]/a/@href", page).first().ruleText())
        val json = page.copy(result = PageValue("""{"book":{"name":"标题"},"items":[1,2]}""", page.baseUrl))
        assertEquals("标题", rules.text("@json:$.book.name", json))
        assertEquals(listOf(1, 2), rules.values("$.items[*]", json))
        assertEquals("书名：标题", rules.text("书名：{$.book.name}", json))
        assertEquals("标题", rules.text("\$['book']['name']", json))
    }

    @Test
    fun operatorsConcatenateFallbackAndInterleaveUnevenLists() {
        val a = "@css:.item:lt(2)@ownText"
        val b = "@css:.item:gt(0)@ownText"
        assertEquals(listOf("甲", "乙", "乙", "丙"), rules.values("$a&&$b", page))
        assertEquals(listOf("甲", "乙"), rules.values("@css:.missing@text||$a", page))
        assertEquals(listOf("甲", "丙", "乙"), rules.values("$a%%@css:.item:last-child@ownText", page))
    }

    @Test
    fun replacementsVariablesJsAndReversedListsCompose() {
        val raw = page.copy(result = "广告广告")
        assertEquals("正文正文", rules.text("##广告##正文", raw))
        assertEquals("正文广告", rules.text("##广告##正文###", raw))
        assertEquals("甲", rules.text("""@put:{"a":"class.item.0@ownText"}@get:{a}""", page))
        assertEquals("乙", rules.text("@put:{b:class.item.1@ownText}@get:{b}", page))
        assertEquals("甲", rules.text("@js: java.get('a')", page))
        assertEquals("甲!", rules.text("class.item.0@ownText<js>result + '!'</js>", page))
        assertEquals("甲!", rules.text("class.item.0@ownText@js:result + '!'", page))
        assertEquals("甲!", rules.text("{{java.get('a') + '!'}}", page))
        assertEquals("甲", rules.text("{{({a:{b:'甲'}}).a.b}}", page))
        assertEquals(listOf("丙", "乙", "甲"), rules.values("-class.item", page, nodes = true).map { (it as Element).ownText() })
    }
}
