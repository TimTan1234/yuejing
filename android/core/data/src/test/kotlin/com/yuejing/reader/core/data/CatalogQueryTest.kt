package com.yuejing.reader.core.data

import kotlin.test.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class CatalogQueryTest {
    private val options = CatalogOptions(mapOf("fanqie" to "番茄"), listOf("reads"), "reads",
        listOf(1000000), mapOf("audience" to listOf("female")), mapOf("min_score" to listOf(9.5)),
        mapOf("历史" to listOf("架空")), listOf("种田", "系统"), emptyMap())

    @Test fun switchDropsOnlyUnsupportedValues() {
        val common = CatalogFilters(status = "completed", minWords = 1000000,
            tags = listOf("种田"), excludeTags = listOf("系统"), audience = "female", genre = "历史")
        val old = common.copy(tags = listOf("种田", "其他"), tagMatch = "any", pov = "女主",
            subgenre = "未知", access = "paid", minimum = Minimum("min_favs", 10.0))
        assertEquals(CatalogQuery("fanqie", filters = common), CatalogQuery("fanqie", filters = old, sort = "votes").supported(options))
        val valid = common.copy(minimum = Minimum("min_score", 9.5), subgenre = "架空")
        assertEquals(valid, valid.supported(options))
    }

    @Test fun sendsOnlyChosenFiltersAndKeepsSource() {
        val query = CatalogQuery("fanqie", CatalogFilters(tags = listOf("种田"), excludeTags = listOf("系统"),
            status = "completed", minWords = 1000000), page = 2)
        val body = Json.encodeToString(query)
        assertFalse("null" in body)
        assertEquals(query, Json.decodeFromString<CatalogQuery>(body))
        assertTrue("fanqie" in body && "excludeTags" in body && "1000000" in body)
        assertEquals("newsource", query.copy(source = "newsource").supported(options).source)
    }
}
