package com.yuejing.reader.core.data

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DiscoveryRepositoryTest {
    @Test
    fun decodesValidSnapshotWithAllSixBoardsAndIgnoresUnknownFields() {
        val boards = DiscoveryCatalogDecoder.decodeBoards(
            snapshotJson(
                extraRootField = """"updatedAt":"2026-10-13T10:40:30","source":"https://example.com",""",
                extraBookField = """"url":"https://www.qidian.com/book/1001/","metricText":"100",""",
            ),
        )
        assertEquals(6, boards.size)
        val firstBoard = boards.first()
        assertEquals("hotsales", firstBoard.slug)
        assertEquals("2026-10-13", firstBoard.date)
        assertEquals("1001", firstBoard.books.first().id)
        assertEquals("https://bookcover.yuewen.com/cover.jpg", firstBoard.books.first().cover)
    }

    @Test
    fun rejectsSnapshotWhenAnyBoardIsMissing() {
        val fiveBoardsJson = snapshotJson(
            slugs = listOf("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao"),
        )
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(fiveBoardsJson)
        }
    }

    @Test
    fun rejectsSnapshotWhenVersionIsNotOne() {
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(snapshotJson(version = 2))
        }
    }

    @Test
    fun rejectsDuplicateBookIdWithinBoard() {
        val duplicateBookJson = snapshotJson(
            firstBoardBooksJson = """
                {"rank":1,"id":"1001","title":"书一","author":"作者甲","cover":"https://bookcover.yuewen.com/1.jpg"},
                {"rank":2,"id":"1001","title":"书二","author":"作者乙","cover":"https://bookcover.yuewen.com/2.jpg"}
            """.trimIndent(),
        )
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(duplicateBookJson)
        }
    }

    @Test
    fun rejectsNonNumericBookId() {
        val badIdJson = snapshotJson(
            firstBoardBooksJson = """
                {"rank":1,"id":"abc123","title":"书一","author":"作者甲"}
            """.trimIndent(),
        )
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(badIdJson)
        }
    }

    @Test
    fun stripsNonHttpsCoversWhileKeepingHttpsCovers() {
        val mixedCoverJson = snapshotJson(
            firstBoardBooksJson = """
                {"rank":1,"id":"1001","title":"HTTP封面","author":"甲","cover":"http://example.com/a.jpg"},
                {"rank":2,"id":"1002","title":"File封面","author":"乙","cover":"file:///tmp/b.jpg"},
                {"rank":3,"id":"1003","title":"HTTPS封面","author":"丙","cover":"https://bookcover.yuewen.com/c.jpg"}
            """.trimIndent(),
        )
        val books = DiscoveryCatalogDecoder.decodeBoards(mixedCoverJson).first().books
        assertEquals("", books[0].cover)
        assertEquals("", books[1].cover)
        assertEquals("https://bookcover.yuewen.com/c.jpg", books[2].cover)
    }

    @Test
    fun retainsPreviousValidSnapshotWhenRemoteSnapshotFailsValidation() = runBlocking {
        val cachedSnapshot = snapshotJson(date = "2026-10-12").toByteArray()
        val invalidRemoteSnapshot = snapshotJson(
            slugs = listOf("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao"),
            date = "2026-10-13",
        )
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = 1_000L,
            bundled = snapshotJson(date = "2026-10-01").toByteArray(),
        )
        var networkCalls = 0
        val client = mockHttpClient {
            networkCalls++
            jsonResponse(it.request(), 200, invalidRemoteSnapshot)
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/catalog.json" },
            clock = { 1_000L + DISCOVERY_REFRESH_INTERVAL_MS },
        )

        val emissions = repo.observeBoards().toList()
        assertEquals(1, networkCalls)
        assertEquals(1, emissions.size)
        assertEquals("2026-10-12", emissions.single().first().date)
        assertEquals(cachedSnapshot.decodeToString(), store.cached?.decodeToString())
    }

    @Test
    fun refreshesAndCachesWhenRemoteSnapshotIsValid() = runBlocking {
        val cachedSnapshot = snapshotJson(date = "2026-10-12").toByteArray()
        val freshRemoteSnapshot = snapshotJson(date = "2026-10-13")
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = 1_000L,
            bundled = snapshotJson(date = "2026-10-01").toByteArray(),
        )
        val client = mockHttpClient {
            jsonResponse(it.request(), 200, freshRemoteSnapshot)
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/catalog.json" },
            clock = { 1_000L + DISCOVERY_REFRESH_INTERVAL_MS },
        )

        val emissions = repo.observeBoards().toList()
        assertEquals(2, emissions.size)
        assertEquals("2026-10-12", emissions[0].first().date)
        assertEquals("2026-10-13", emissions[1].first().date)
        assertEquals(freshRemoteSnapshot, store.cached?.decodeToString())
    }

    @Test
    fun fallsBackToBundledSnapshotWhenDiskCacheIsCorrupted() = runBlocking {
        val bundled = snapshotJson(date = "2026-10-01").toByteArray()
        val store = FakeSnapshotStore(
            cached = "{corrupted".toByteArray(),
            lastModified = 1_000L,
            bundled = bundled,
        )
        var networkCalls = 0
        val client = mockHttpClient {
            networkCalls++
            jsonResponse(it.request(), 500, "")
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "" },
            clock = { 2_000L },
        )

        val emissions = repo.observeBoards().toList()
        assertEquals(0, networkCalls)
        assertEquals("2026-10-01", emissions.single().first().date)
        assertNull(store.writtenSnapshot)
    }

    private class FakeSnapshotStore(
        var cached: ByteArray?,
        var lastModified: Long,
        private val bundled: ByteArray,
    ) : DiscoverySnapshotStore {
        var writtenSnapshot: ByteArray? = null

        override fun readCached(): ByteArray? = cached

        override fun lastModifiedMillis(): Long = lastModified

        override fun writeCached(bytes: ByteArray) {
            cached = bytes
            writtenSnapshot = bytes
        }

        override fun readBundled(): ByteArray = bundled
    }

    private fun mockHttpClient(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(handler)
            .build()

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun snapshotJson(
        version: Int = 1,
        slugs: List<String> = listOf(
            "hotsales",
            "yuepiao",
            "pubnewbook",
            "female-hotsales",
            "female-yuepiao",
            "female-newsign",
        ),
        date: String = "2026-10-13",
        extraRootField: String = "",
        extraBookField: String = "",
        firstBoardBooksJson: String? = null,
    ): String {
        val boardsJson = slugs.mapIndexed { index, slug ->
            val channel = if (slug.startsWith("female-")) "female" else "male"
            val defaultBooks = """
                {"rank":1,"id":"1001","title":"测试书名","author":"测试作者","category":"玄幻","status":"连载","intro":"简介",$extraBookField"cover":"https://bookcover.yuewen.com/cover.jpg"}
            """.trimIndent()
            val books = if (index == 0 && firstBoardBooksJson != null) firstBoardBooksJson else defaultBooks
            """
                {"slug":"$slug","name":"榜单$index","channel":"$channel","date":"$date","books":[$books]}
            """.trimIndent()
        }.joinToString(",")
        return """{"version":$version,$extraRootField"boards":[$boardsJson]}"""
    }
}
