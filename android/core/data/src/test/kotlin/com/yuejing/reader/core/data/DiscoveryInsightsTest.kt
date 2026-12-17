package com.yuejing.reader.core.data

import kotlinx.serialization.json.Json
import kotlin.test.*

class DiscoveryInsightsTest {
    @Test fun parsePrivateDiscoveryResultsAndRejectForeignLinks() {
        val response = Json.decodeFromString<InsightResponse>(
            """{"book":{"source":"fanqie","platform":"番茄","id":"123","title":"样书",
              "url":"https://daosearch.io/fanqie/book/123/sample","ratings":1860970,"score":9.9,"tags":["测试"]},
              "reviews":{"sample":2,"other":1,"mixed":1,"topics":{"人物":2}}}"""
        )
        val book = assertNotNull(response.book)
        assertTrue(book.validLink())
        val cover = "https://img.daosearch.io/fanqie/1.jpg"
        assertEquals(cover, book.copy(cover = cover).trusted()?.cover)
        for (bad in listOf("http://daosearch.io/1.jpg", "https://daosearch.io.fake/1.jpg", "https://fake/daosearch.io"))
            assertEquals("", book.copy(cover = bad).trusted()?.cover)
        assertTrue(book.copy(editions = listOf(book.copy(url = "https://fake/1"))).trusted()!!.editions.isEmpty())
        assertEquals(9.9, book.score)
        assertEquals(1860970L, book.ratings)
        assertEquals(0, response.reviews?.negative)
        assertEquals(2, response.reviews?.topics?.get("人物"))
        assertFalse(book.copy(source = "qidian").validLink())
        assertFalse(book.copy(id = "12").validLink())
        assertFalse(book.copy(url = book.url.replace(".io/", ".io.fake/")).validLink())
    }
}
