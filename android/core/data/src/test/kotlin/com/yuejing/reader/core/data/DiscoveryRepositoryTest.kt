package com.yuejing.reader.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoveryRepositoryTest {
    private val beijingToday = LocalDate.of(2026, 12, 13)
    private val fixedNowMillis = beijingToday
        .atTime(18, 0)
        .atZone(ZoneId.of("Asia/Shanghai"))
        .toInstant()
        .toEpochMilli()

    @Test
    fun refreshIntervalIsSixHours() {
        assertEquals(6L * 60L * 60L * 1_000L, DISCOVERY_REFRESH_INTERVAL_MS)
    }

    @Test
    fun decodesValidSnapshotWithAllSixBoardsAndIgnoresUnknownFields() {
        val boards = DiscoveryCatalogDecoder.decodeBoards(
            snapshotJson(
                extraRootField = """"updatedAt":"2026-12-13T18:00:00+08:00","source":"mixed",""",
                extraBoardField = """"source":"shuhuang-radar","sourceUrl":"https://shuhuang.lzys.cc/qidian/rankings/","sourceUpdatedAt":"2026-12-13T09:26:00+08:00","dateMeaning":"source_updated_date",""",
                extraBookField = """"url":"https://www.qidian.com/book/1001/","metricText":"1.9万",""",
            ),
            todayBeijing = beijingToday,
        )
        assertEquals(6, boards.size)
        val firstBoard = boards.first()
        assertEquals("hotsales", firstBoard.slug)
        assertEquals("2026-10-13", firstBoard.date)
        assertEquals("2026-12-13T09:26:00+08:00", firstBoard.sourceUpdatedAt)
        assertEquals(20, firstBoard.books.size)
        assertEquals("1001", firstBoard.books.first().id)
        assertEquals("https://bookcover.yuewen.com/cover1.jpg", firstBoard.books.first().cover)
    }

    @Test
    fun decodesLegacyCatalogWithoutSourceUpdatedAt() {
        val boards = DiscoveryCatalogDecoder.decodeBoards(
            snapshotJson(date = "2026-10-13"),
            todayBeijing = beijingToday,
        )
        assertEquals(6, boards.size)
        assertNull(boards.first().sourceUpdatedAt)
    }

    @Test
    fun rejectsSnapshotWhenAnyBoardIsMissing() {
        val fiveBoardsJson = snapshotJson(
            slugs = listOf("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao"),
        )
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(fiveBoardsJson, todayBeijing = beijingToday)
        }
    }

    @Test
    fun rejectsBoardWithWrongBookCountOrNonContiguousRanks() {
        val nineteenBooks = defaultBooksJson(count = 19)
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(
                snapshotJson(firstBoardBooksJson = nineteenBooks),
                todayBeijing = beijingToday,
            )
        }

        val skippedRankBooks = (1..20).joinToString(",") { i ->
            val rank = if (i >= 5) i + 1 else i
            """{"rank":$rank,"id":"${1000 + i}","title":"书$i","author":"作者$i","cover":"https://bookcover.yuewen.com/$i.jpg"}"""
        }
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(
                snapshotJson(firstBoardBooksJson = skippedRankBooks),
                todayBeijing = beijingToday,
            )
        }
    }

    @Test
    fun rejectsChannelSlugMismatch() {
        val wrongChannelJson = snapshotJson(channelOverride = mapOf("female-hotsales" to "male"))
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(wrongChannelJson, todayBeijing = beijingToday)
        }
    }

    @Test
    fun rejectsSnapshotWhenVersionIsNotOne() {
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(snapshotJson(version = 2), todayBeijing = beijingToday)
        }
    }

    @Test
    fun rejectsInvalidOrFutureBoardDate() {
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(snapshotJson(date = "not-a-date"), todayBeijing = beijingToday)
        }
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(snapshotJson(date = "2026-12-14"), todayBeijing = beijingToday)
        }
    }

    @Test
    fun rejectsDuplicateBookIdOrNonNumericBookId() {
        val duplicateBooks = (1..20).joinToString(",") { i ->
            val id = if (i == 2) "1001" else "${1000 + i}"
            """{"rank":$i,"id":"$id","title":"书$i","author":"作者$i","cover":"https://bookcover.yuewen.com/$i.jpg"}"""
        }
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(
                snapshotJson(firstBoardBooksJson = duplicateBooks),
                todayBeijing = beijingToday,
            )
        }

        val badIdBooks = (1..20).joinToString(",") { i ->
            val id = if (i == 1) "abc123" else "${1000 + i}"
            """{"rank":$i,"id":"$id","title":"书$i","author":"作者$i"}"""
        }
        assertFailsWith<IllegalArgumentException> {
            DiscoveryCatalogDecoder.decodeBoards(
                snapshotJson(firstBoardBooksJson = badIdBooks),
                todayBeijing = beijingToday,
            )
        }
    }

    @Test
    fun stripsCoversOutsideAllowedYuewenHttpsDomain() {
        val mixedCoverBooks = (1..20).joinToString(",") { i ->
            val cover = when (i) {
                1 -> "http://bookcover.yuewen.com/a.jpg"
                2 -> "https://evil.example.com/b.jpg"
                3 -> "https://bookcover.yuewen.com/c.jpg"
                else -> ""
            }
            """{"rank":$i,"id":"${1000 + i}","title":"书$i","author":"作者$i","cover":"$cover"}"""
        }
        val books = DiscoveryCatalogDecoder.decodeBoards(
            snapshotJson(firstBoardBooksJson = mixedCoverBooks),
            todayBeijing = beijingToday,
        ).first().books
        assertEquals("", books[0].cover)
        assertEquals("", books[1].cover)
        assertEquals("https://bookcover.yuewen.com/c.jpg", books[2].cover)
    }

    @Test
    fun rejectsFutureDateRemoteSnapshotAndRecoversFromFutureDatedDiskCache() = runBlocking {
        // 1. Existing disk cache poisoned with future date 2099-01-01 must be discarded on loadInitial
        val poisonedFutureCache = snapshotJson(date = "2099-01-01").toByteArray()
        val validRemote = snapshotJson(date = "2026-12-13")
        val store = FakeSnapshotStore(
            cached = poisonedFutureCache,
            lastModified = fixedNowMillis - 1_000L, // Very recent mtime, must NOT block recovery!
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        var calls = 0
        val client = mockHttpClient {
            calls++
            if (calls == 1) {
                jsonResponse(it.request(), 200, snapshotJson(date = "2026-12-14")) // Future remote -> reject
            } else {
                jsonResponse(it.request(), 200, validRemote) // Valid remote -> accept
            }
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        // Falls back to bundled and deletes poisoned cache
        val initial = repo.observeBoards().first()
        assertEquals("2026-10-13", initial.first().date)
        assertTrue(store.deletedCount >= 1)

        // First auto-refresh fetches immediately (cache was invalid), rejects future remote
        assertEquals(DiscoveryRefreshOutcome.FAILED, repo.refresh(force = false))
        assertEquals("2026-10-13", repo.observeBoards().first().first().date)

        // Second refresh receives valid 2026-12-13 snapshot and recovers cleanly
        assertEquals(DiscoveryRefreshOutcome.UPDATED, repo.refresh(force = false))
        assertEquals("2026-12-13", repo.observeBoards().first().first().date)
        assertEquals(validRemote, store.cached?.decodeToString())
    }

    @Test
    fun rejectsSameDayVersionRegressionAcrossTimezones() = runBlocking {
        val currentSnapshot = snapshotJson(
            date = "2026-12-13",
            extraBoardField = """"sourceUpdatedAt":"2026-12-13T09:30:00+08:00",""",
        ).toByteArray()
        // 01:29Z == 09:29+08:00 (1 minute earlier than 09:30+08:00)
        val earlierSameDayUtc = snapshotJson(
            date = "2026-12-13",
            extraBoardField = """"sourceUpdatedAt":"2026-12-13T01:29:00Z",""",
        )
        // 02:00Z == 10:00+08:00 (30 minutes newer than 09:30+08:00)
        val newerSameDayUtc = snapshotJson(
            date = "2026-12-13",
            extraBoardField = """"sourceUpdatedAt":"2026-12-13T02:00:00Z",""",
        )
        val store = FakeSnapshotStore(
            cached = currentSnapshot,
            lastModified = fixedNowMillis - DISCOVERY_REFRESH_INTERVAL_MS,
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        var step = 0
        val client = mockHttpClient {
            step++
            if (step == 1) {
                jsonResponse(it.request(), 200, earlierSameDayUtc)
            } else {
                jsonResponse(it.request(), 200, newerSameDayUtc)
            }
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        assertEquals(DiscoveryRefreshOutcome.FAILED, repo.refresh(force = true))
        assertEquals("2026-12-13T09:30:00+08:00", repo.observeBoards().first().first().sourceUpdatedAt)

        assertEquals(DiscoveryRefreshOutcome.UPDATED, repo.refresh(force = true))
        assertEquals("2026-12-13T02:00:00Z", repo.observeBoards().first().first().sourceUpdatedAt)
    }

    @Test
    fun skipsAutoRefreshWhenCacheIsWithinSixHours() = runBlocking {
        val cachedSnapshot = snapshotJson(date = "2026-12-13").toByteArray()
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = fixedNowMillis - (DISCOVERY_REFRESH_INTERVAL_MS - 1_000L),
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        var networkCalls = 0
        val client = mockHttpClient {
            networkCalls++
            jsonResponse(it.request(), 200, snapshotJson(date = "2026-12-13"))
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        val initial = repo.observeBoards().first()
        val outcome = repo.refresh(force = false)
        assertEquals(DiscoveryRefreshOutcome.SKIPPED_FRESH, outcome)
        assertEquals(0, networkCalls)
        assertEquals("2026-12-13", initial.first().date)
    }

    @Test
    fun manualRefreshBypassesSixHourIntervalAndUpdatesObserversImmediately() = runBlocking {
        val cachedSnapshot = snapshotJson(date = "2026-12-12").toByteArray()
        val freshSnapshot = snapshotJson(date = "2026-12-13")
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = fixedNowMillis - 60_000L,
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        var networkCalls = 0
        val client = mockHttpClient {
            networkCalls++
            jsonResponse(it.request(), 200, freshSnapshot)
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        val collected = mutableListOf<List<com.yuejing.reader.core.model.BookBoard>>()
        val collectorJob = launch {
            repo.observeBoards().take(2).toList(collected)
        }
        while (collected.isEmpty()) {
            kotlinx.coroutines.delay(5)
        }
        assertEquals("2026-12-12", collected[0].first().date)

        val outcome = repo.refresh(force = true)
        collectorJob.join()

        assertEquals(DiscoveryRefreshOutcome.UPDATED, outcome)
        assertEquals(1, networkCalls)
        assertEquals(2, collected.size)
        assertEquals("2026-12-13", collected[1].first().date)
        assertEquals(freshSnapshot, store.cached?.decodeToString())
    }

    @Test
    fun retainsPreviousValidSnapshotWhenRemoteSnapshotFailsValidationOrNetwork() = runBlocking {
        val cachedSnapshot = snapshotJson(date = "2026-12-12").toByteArray()
        val invalidRemoteSnapshot = snapshotJson(
            slugs = listOf("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao"),
            date = "2026-12-13",
        )
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = fixedNowMillis - DISCOVERY_REFRESH_INTERVAL_MS,
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        var networkCalls = 0
        val client = mockHttpClient {
            networkCalls++
            if (networkCalls == 1) {
                jsonResponse(it.request(), 200, invalidRemoteSnapshot)
            } else {
                throw IOException("offline")
            }
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        assertEquals(DiscoveryRefreshOutcome.FAILED, repo.refresh(force = false))
        assertEquals(DiscoveryRefreshOutcome.FAILED, repo.refresh(force = true))
        assertEquals(2, networkCalls)
        assertEquals("2026-12-12", repo.observeBoards().first().first().date)
        assertEquals(cachedSnapshot.decodeToString(), store.cached?.decodeToString())
    }

    @Test
    fun rejectsRemoteSnapshotWhenAnyBoardDateRegresses() = runBlocking {
        val cachedSnapshot = snapshotJson(
            datesBySlug = mapOf(
                "hotsales" to "2026-12-13",
                "yuepiao" to "2026-12-12",
                "pubnewbook" to "2026-12-13",
                "female-hotsales" to "2026-12-13",
                "female-yuepiao" to "2026-12-13",
                "female-newsign" to "2026-10-13",
            ),
        ).toByteArray()
        val regressedSnapshot = snapshotJson(
            datesBySlug = mapOf(
                "hotsales" to "2026-12-13",
                "yuepiao" to "2026-12-11",
                "pubnewbook" to "2026-12-13",
                "female-hotsales" to "2026-12-13",
                "female-yuepiao" to "2026-12-13",
                "female-newsign" to "2026-10-13",
            ),
        )
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = fixedNowMillis - DISCOVERY_REFRESH_INTERVAL_MS,
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        val client = mockHttpClient { jsonResponse(it.request(), 200, regressedSnapshot) }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        val outcome = repo.refresh(force = true)
        assertEquals(DiscoveryRefreshOutcome.FAILED, outcome)
        assertEquals("2026-12-12", repo.observeBoards().first().first { it.slug == "yuepiao" }.date)
        assertNull(store.writtenSnapshot)
    }

    @Test
    fun coalescesConcurrentRefreshRequestsIntoSingleHttpCall() = runBlocking {
        val cachedSnapshot = snapshotJson(date = "2026-12-12").toByteArray()
        val freshSnapshot = snapshotJson(date = "2026-12-13")
        val store = FakeSnapshotStore(
            cached = cachedSnapshot,
            lastModified = fixedNowMillis - DISCOVERY_REFRESH_INTERVAL_MS,
            bundled = snapshotJson(date = "2026-10-13").toByteArray(),
        )
        val networkCalls = AtomicInteger(0)
        val requestStarted = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val client = mockHttpClient {
            networkCalls.incrementAndGet()
            requestStarted.countDown()
            assertTrue(allowFinish.await(5, TimeUnit.SECONDS))
            jsonResponse(it.request(), 200, freshSnapshot)
        }
        val repo = DiscoveryRepository(
            store = store,
            httpClient = client,
            endpointProvider = { "https://example.com/qidian/catalog.json" },
            clock = { fixedNowMillis },
        )

        val first = async(Dispatchers.Default) { repo.refresh(force = true) }
        assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
        val second = async(Dispatchers.Default) { repo.refresh(force = true) }
        kotlinx.coroutines.delay(50)
        allowFinish.countDown()

        val results = awaitAll(first, second)
        assertEquals(1, networkCalls.get())
        assertEquals(listOf(DiscoveryRefreshOutcome.UPDATED, DiscoveryRefreshOutcome.UPDATED), results)
    }

    @Test
    fun fallsBackToBundledSnapshotWhenDiskCacheIsCorruptedAndNoEndpoint() = runBlocking {
        val bundled = snapshotJson(date = "2026-10-13").toByteArray()
        val store = FakeSnapshotStore(
            cached = "{corrupted".toByteArray(),
            lastModified = fixedNowMillis - 1_000L,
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
            clock = { fixedNowMillis },
        )

        val initial = repo.observeBoards().first()
        val outcome = repo.refresh(force = true)
        assertEquals(DiscoveryRefreshOutcome.SKIPPED_NO_ENDPOINT, outcome)
        assertEquals(0, networkCalls)
        assertEquals("2026-10-13", initial.first().date)
        assertNull(store.writtenSnapshot)
    }

    @Test
    fun decodesGeneratedServerCatalogSnapshotWhenProvided() {
        val path = System.getenv("TEST_CATALOG_PATH") ?: return
        val text = java.io.File(path).readText(Charsets.UTF_8)
        val boards = DiscoveryCatalogDecoder.decodeBoards(text, todayBeijing = beijingToday)
        assertEquals(6, boards.size)
        assertEquals(120, boards.sumOf { it.books.size })
        assertEquals("2026-10-13", boards.first { it.slug == "female-newsign" }.date)
    }

    private class FakeSnapshotStore(
        var cached: ByteArray?,
        var lastModified: Long,
        private val bundled: ByteArray,
    ) : DiscoverySnapshotStore {
        var writtenSnapshot: ByteArray? = null
        var deletedCount: Int = 0

        override fun readCached(): ByteArray? = cached

        override fun lastModifiedMillis(): Long = lastModified

        override fun writeCached(bytes: ByteArray) {
            cached = bytes
            writtenSnapshot = bytes
        }

        override fun deleteCached() {
            cached = null
            deletedCount++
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

    private fun defaultBooksJson(count: Int = 20, extraBookField: String = ""): String =
        (1..count).joinToString(",") { i ->
            """{"rank":$i,"id":"${1000 + i}","title":"测试书名$i","author":"测试作者$i","category":"玄幻","status":"连载","intro":"简介$i",$extraBookField"cover":"https://bookcover.yuewen.com/cover$i.jpg"}"""
        }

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
        datesBySlug: Map<String, String> = emptyMap(),
        channelOverride: Map<String, String> = emptyMap(),
        extraRootField: String = "",
        extraBoardField: String = "",
        extraBookField: String = "",
        firstBoardBooksJson: String? = null,
    ): String {
        val boardsJson = slugs.mapIndexed { index, slug ->
            val channel = channelOverride[slug] ?: if (slug.startsWith("female-")) "female" else "male"
            val boardDate = datesBySlug[slug] ?: date
            val books = if (index == 0 && firstBoardBooksJson != null) {
                firstBoardBooksJson
            } else {
                defaultBooksJson(20, extraBookField)
            }
            """{"slug":"$slug","name":"榜单$index","channel":"$channel","date":"$boardDate",$extraBoardField"books":[$books]}"""
        }.joinToString(",")
        return """{"version":$version,$extraRootField"boards":[$boardsJson]}"""
    }
}
