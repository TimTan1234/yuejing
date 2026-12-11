package com.yuejing.reader.core.source

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BookSourceJsonTest {
    @Test
    fun parsesSingleObjectAndArrayAndKeepsUnknownFieldsInRawJson() {
        val valid = """{"bookSourceUrl":"https://test.example","bookSourceName":"测试","future":{"x":1}}"""
        val parsed = BookSourceJson.parse(valid)
        assertEquals(1, parsed.sources.size)
        assertEquals(valid, parsed.sources.single().rawJson)
        assertEquals(BookSourceJson.decode(valid), parsed.sources.single().source)
        val array = BookSourceJson.parse("""[$valid, {"bookSourceName":"未填网址"}, {"bookSourceUrl":"https://other.example"}, 3]""")
        assertEquals(3, array.invalidCount)
        assertEquals(parsed.sources, array.sources)
        assertFailsWith<SourceException> { BookSourceJson.parse("{broken") }
    }

    @Test
    fun acceptsStringifiedRuleGroupsAndObjectValuedRulesAndHeaders() {
        val parsed = BookSourceJson.decode("""
            {"bookSourceUrl":"https://test.example","bookSourceName":"测试","header":{"Accept":"text/html"},
             "ruleSearch":"{\"name\":\"tag.h2@text\",\"bookUrl\":\"tag.a@href\"}",
             "ruleContent":{"content":{"future":true}}}
        """.trimIndent())
        assertEquals("""{"Accept":"text/html"}""", parsed.header)
        assertEquals("tag.h2@text", parsed.ruleSearch?.name)
        assertEquals("""{"future":true}""", parsed.ruleContent?.content)
    }

    @Test
    fun reportsSupportAndDetectsJsAcrossRulesAndHeaders() {
        val source = BookSource("https://test.example", "测试")
        assertTrue(source.isSupported())
        assertFalse(source.copy(bookSourceType = 1).isSupported())
        assertFalse(source.hasJs())
        assertTrue(source.copy(searchUrl = "/search?q={{key}}").hasJs())
        assertTrue(source.copy(ruleToc = TocRule(chapterName = "<js>'测试'</js>")).hasJs())
        assertTrue(source.copy(header = "@js: ({})").hasJs())
        assertTrue(source.copy(jsLib = "function f() {}").hasJs())
    }
}
