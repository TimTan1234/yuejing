package com.yuejing.reader.core.data

import kotlinx.coroutines.*
import org.junit.Assert.assertEquals
import org.junit.Test

class InsightCacheTest {
    @Test fun combinesDuplicatesAndExpiresNegativeResults() = runBlocking {
        var now = 0L
        val cache = InsightCache { now }
        var calls = 0
        suspend fun load(id: String) = cache.get("book", mapOf("id" to id)) {
            calls++
            InsightResponse()
        }
        List(6) { async(Dispatchers.Default) { load("1") } }.awaitAll()
        assertEquals(1, calls)
        load("2")
        now = 600_000
        load("1")
        assertEquals(3, calls)
    }
}
