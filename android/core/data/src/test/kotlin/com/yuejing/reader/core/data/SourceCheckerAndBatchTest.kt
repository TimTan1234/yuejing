package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.SourceCheckResultEntity
import com.yuejing.reader.core.model.SourceCheckErrorCode
import com.yuejing.reader.core.model.SourceCheckStatus
import com.yuejing.reader.core.model.SourceCheckStep
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.BookSource
import com.yuejing.reader.core.source.SearchResult
import com.yuejing.reader.core.source.SourceException
import com.yuejing.reader.core.source.SourceHttpException
import com.yuejing.reader.core.source.SourceHttpRequestOrigin
import com.yuejing.reader.core.source.SourceRuleMissingException
import com.yuejing.reader.core.source.TocChapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceCheckerAndBatchTest {

    private class FakeClock(
        initialNano: Long = 1_000_000_000L,
        initialMillis: Long = 1_700_000_000_000L,
    ) : SourceCheckClock {
        private val nanos = AtomicLong(initialNano)
        private val millis = AtomicLong(initialMillis)

        fun advanceMs(ms: Long) {
            nanos.addAndGet(ms * 1_000_000L)
            millis.addAndGet(ms)
        }

        override fun nanoTime(): Long = nanos.get()
        override fun currentTimeMillis(): Long = millis.get()
    }

    private class InMemoryCheckStorage(
        initialSources: List<BookSourceEntity> = emptyList(),
    ) : SourceCheckStorage {
        private val mutex = Mutex()
        val sources = LinkedHashMap<String, BookSourceEntity>().apply {
            initialSources.forEach { put(it.id, it) }
        }
        val results = LinkedHashMap<String, SourceCheckResultEntity>()

        override suspend fun getActiveSource(id: String): BookSourceEntity? = mutex.withLock {
            sources[id]?.takeUnless { it.isDeleted }
        }

        override suspend fun commitCheckResult(
            sourceId: String,
            checkedHash: String,
            outcome: SourceCheckOutcome,
            checkedAt: Long,
        ): SourceCheckResultEntity? = mutex.withLock {
            val current = sources[sourceId]?.takeUnless { it.isDeleted } ?: return@withLock null
            if (sha256Hex(current.rawLegadoJson) != checkedHash) return@withLock null
            val prev = results[sourceId]?.takeIf { it.sourceHash == checkedHash }
            val next = SourceCheckEvaluator.evaluate(
                sourceId = sourceId,
                sourceHash = checkedHash,
                outcome = outcome,
                previous = prev,
                checkedAt = checkedAt,
            )
            results[sourceId] = next
            next
        }

        override suspend fun disableVerifiedInvalidSources(
            candidateIds: List<String>,
            now: Long,
        ): Int = mutex.withLock {
            var count = 0
            for (id in candidateIds.distinct()) {
                val entity = sources[id]?.takeUnless { it.isDeleted } ?: continue
                if (!entity.enabled || !entity.supported) continue
                val record = results[id] ?: continue
                if (record.status != SourceCheckStatus.INVALID.name) continue
                if (record.sourceHash != sha256Hex(entity.rawLegadoJson)) continue
                sources[id] = entity.copy(enabled = false, updatedAt = now)
                count++
            }
            count
        }
    }

    private fun sampleJson(
        url: String = "https://example.com",
        name: String = "示例源",
        type: Int = 0,
        versionSuffix: String = "v1",
    ): String = """
        {
          "bookSourceUrl": "$url",
          "bookSourceName": "$name",
          "bookSourceType": $type,
          "searchUrl": "$url/search?q={{key}}&$versionSuffix",
          "ruleSearch": {"bookList": ".item", "name": "a@text", "bookUrl": "a@href"},
          "ruleToc": {"chapterList": ".ch", "chapterName": "a@text", "chapterUrl": "a@href"},
          "ruleContent": {"content": "#content@text"}
        }
    """.trimIndent()

    private fun sampleEntity(
        id: String,
        url: String = "https://$id.example.com",
        enabled: Boolean = true,
        supported: Boolean = true,
        rawJson: String = sampleJson(url = url, name = "Source $id", type = if (supported) 0 else 1),
    ): BookSourceEntity = BookSourceEntity(
        id = id,
        name = "Source $id",
        url = url,
        group = null,
        enabled = enabled,
        rawLegadoJson = rawJson,
        weight = 0,
        subscriptionId = null,
        updatedAt = 1L,
        isDeleted = false,
        supported = supported,
        hasJs = false,
    )

    private fun sampleResult(url: String = "https://example.com/book/1") = SearchResult(
        name = "斗罗大陆",
        author = "唐家三少",
        bookUrl = url,
        coverUrl = null,
        intro = null,
        kind = null,
        lastChapter = null,
        wordCount = null,
    )

    private fun sampleDetail(url: String = "https://example.com/book/1") = BookDetail(
        name = "斗罗大陆",
        author = "唐家三少",
        bookUrl = url,
        tocUrl = "$url/toc",
        coverUrl = null,
        intro = null,
        kind = null,
        lastChapter = null,
        wordCount = null,
    )

    @Test
    fun `check uses fallback keyword only on empty search, skips volume chapters, and passes next chapter url`() = runBlocking {
        val clock = FakeClock()
        val searchedKeywords = mutableListOf<String>()
        var badFirst = false
        var capturedChapter: TocChapter? = null
        var capturedNextUrl: String? = null

        val factory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                override fun search(source: BookSource, keyword: String): List<SearchResult> {
                    searchedKeywords.add(keyword)
                    clock.advanceMs(120)
                    if (badFirst) return listOf(sampleResult("https://example.com/bad"), sampleResult())
                    return if (keyword == DEFAULT_CHECK_FALLBACK_KEYWORD) listOf(sampleResult()) else emptyList()
                }

                override fun bookDetail(source: BookSource, bookUrl: String): BookDetail {
                    clock.advanceMs(80)
                    return sampleDetail(bookUrl)
                }

                override fun toc(source: BookSource, detail: BookDetail): List<TocChapter> {
                    clock.advanceMs(100)
                    if (detail.bookUrl.endsWith("/bad")) return emptyList()
                    return listOf(
                        TocChapter("第一卷", "https://example.com/vol1", isVolume = true),
                        TocChapter("第一章", "https://example.com/ch1", isVolume = false),
                        TocChapter("第二章", "https://example.com/ch2", isVolume = false),
                    )
                }

                override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?): String {
                    capturedChapter = chapter
                    capturedNextUrl = nextChapterUrl
                    clock.advanceMs(150)
                    return "第一章正文内容"
                }

                override fun cancel() = Unit
            }
        }

        val checker = SourceChecker(factory, clock, Dispatchers.Unconfined)
        val outcome = checker.check(sampleJson())

        assertEquals(listOf(DEFAULT_CHECK_PRIMARY_KEYWORD, DEFAULT_CHECK_FALLBACK_KEYWORD), searchedKeywords)
        assertEquals("第一章", capturedChapter?.title)
        assertEquals("https://example.com/ch2", capturedNextUrl)
        assertTrue(outcome is SourceCheckOutcome.Passed)
        assertEquals(240L, outcome.searchLatencyMs)
        assertEquals(570L, outcome.totalLatencyMs)
        badFirst = true
        val retried = checker.check(sampleJson())
        assertTrue(retried is SourceCheckOutcome.Passed)
        assertEquals(630L, retried.totalLatencyMs)
    }

    @Test
    fun `check does not run fallback keyword when primary search throws`() = runBlocking {
        val searchedKeywords = mutableListOf<String>()
        val factory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                override fun search(source: BookSource, keyword: String): List<SearchResult> {
                    searchedKeywords.add(keyword)
                    throw SourceHttpException(
                        code = 404,
                        message = "HTTP 请求失败（状态码 404）",
                        origin = SourceHttpRequestOrigin.SEARCH_PRIMARY,
                        redirected = false,
                    )
                }

                override fun bookDetail(source: BookSource, bookUrl: String): BookDetail = error("unused")
                override fun toc(source: BookSource, detail: BookDetail): List<TocChapter> = error("unused")
                override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?): String = error("unused")
                override fun cancel() = Unit
            }
        }

        val checker = SourceChecker(factory, FakeClock(), Dispatchers.Unconfined)
        val outcome = checker.check(sampleJson())

        assertEquals(listOf(DEFAULT_CHECK_PRIMARY_KEYWORD), searchedKeywords)
        assertTrue(outcome is SourceCheckOutcome.Failed)
        assertEquals(SourceCheckStep.SEARCH, outcome.step)
        assertEquals(SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND, outcome.errorCode)
        assertNull(outcome.searchLatencyMs)
    }

    @Test
    fun `empty toc and blank content fail at their respective stages as PARTIAL`() = runBlocking {
        fun checkerWith(toc: List<TocChapter>, contentText: String): SourceChecker {
            val factory = object : SourceCheckRunnerFactory {
                override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                    override fun search(source: BookSource, keyword: String) = listOf(sampleResult())
                    override fun bookDetail(source: BookSource, bookUrl: String) = sampleDetail(bookUrl)
                    override fun toc(source: BookSource, detail: BookDetail) = toc
                    override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?) = contentText
                    override fun cancel() = Unit
                }
            }
            return SourceChecker(factory, FakeClock(), Dispatchers.Unconfined)
        }

        val tocOutcome = checkerWith(
            toc = listOf(TocChapter("仅卷名", "https://example.com/v1", isVolume = true)),
            contentText = "正文",
        ).check(sampleJson())
        assertTrue(tocOutcome is SourceCheckOutcome.Failed)
        assertEquals(SourceCheckStep.TOC, tocOutcome.step)
        assertEquals(SourceCheckErrorCode.TOC_EMPTY, tocOutcome.errorCode)
        val tocEval = SourceCheckEvaluator.evaluate("s1", "h1", tocOutcome, null, 100L)
        assertEquals(SourceCheckStatus.PARTIAL.name, tocEval.status)
        assertEquals(0, tocEval.failureCount)

        val contentOutcome = checkerWith(
            toc = listOf(TocChapter("第一章", "https://example.com/c1", isVolume = false)),
            contentText = "   \n\t  ",
        ).check(sampleJson())
        assertTrue(contentOutcome is SourceCheckOutcome.Failed)
        assertEquals(SourceCheckStep.CONTENT, contentOutcome.step)
        assertEquals(SourceCheckErrorCode.CONTENT_EMPTY, contentOutcome.errorCode)
        val contentEval = SourceCheckEvaluator.evaluate("s1", "h1", contentOutcome, null, 200L)
        assertEquals(SourceCheckStatus.PARTIAL.name, contentEval.status)
        assertEquals(0, contentEval.failureCount)
    }

    @Test
    fun `single-source debug preserves custom keyword, logs, previews and skips fallback`() = runBlocking {
        val searched = mutableListOf<String>()
        val events = mutableListOf<SourceDebugEvent>()
        val factory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                override fun search(source: BookSource, keyword: String): List<SearchResult> {
                    log("自定义搜索 $keyword")
                    searched.add(keyword)
                    return emptyList()
                }

                override fun bookDetail(source: BookSource, bookUrl: String): BookDetail = error("unused")
                override fun toc(source: BookSource, detail: BookDetail): List<TocChapter> = error("unused")
                override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?): String = error("unused")
                override fun cancel() = Unit
            }
        }

        val checker = SourceChecker(factory, FakeClock(), Dispatchers.Unconfined)
        checker.debug(
            rawLegadoJson = sampleJson(),
            keyword = "诡秘之主",
            onLog = { events.add(SourceDebugEvent.Log(it)) },
            onEvent = { events.add(it) },
        )

        assertEquals(listOf("诡秘之主"), searched)
        assertTrue(events.any { it is SourceDebugEvent.Log && it.message.contains("诡秘之主") })
        assertTrue(events.any { it is SourceDebugEvent.Failed && it.step == "搜索" })
    }

    @Test
    fun `mis-disable protection requires two consecutive definitive failures and resets on temporary errors`() {
        val hash = "hash-v1"
        val definitive404 = SourceCheckOutcome.Failed(
            step = SourceCheckStep.SEARCH,
            errorCode = SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND,
            errorMessage = "搜索入口不存在 (404)",
            searchLatencyMs = null,
            totalLatencyMs = 200L,
        )
        val temporaryTimeout = SourceCheckOutcome.Failed(
            step = SourceCheckStep.SEARCH,
            errorCode = SourceCheckErrorCode.NETWORK_TIMEOUT,
            errorMessage = "请求超时",
            searchLatencyMs = null,
            totalLatencyMs = 30_000L,
        )
        val temporaryBlocked = SourceCheckOutcome.Failed(
            step = SourceCheckStep.SEARCH,
            errorCode = SourceCheckErrorCode.HTTP_BLOCKED,
            errorMessage = "访问受限 (403)",
            searchLatencyMs = null,
            totalLatencyMs = 150L,
        )

        val hour = 3_600_000L
        val r1 = SourceCheckEvaluator.evaluate("s1", hash, definitive404, null, 0L)
        assertEquals(SourceCheckStatus.TEMPORARY.name, r1.status)
        val rapid = SourceCheckEvaluator.evaluate("s1", hash, definitive404, r1, hour)
        assertEquals(1, rapid.failureCount)
        val r3 = SourceCheckEvaluator.evaluate("s1", hash, definitive404, rapid, 12 * hour)
        assertEquals(SourceCheckStatus.SUSPECT.name, r3.status)
        val r4 = SourceCheckEvaluator.evaluate("s1", hash, definitive404, r3, 24 * hour)
        assertEquals(SourceCheckStatus.INVALID.name, r4.status)
        assertEquals(3, r4.failureCount)
        assertEquals(null, r4.recoverStep(SourceCheckStep.CONTENT, 25 * hour))
        val restored = requireNotNull(r4.recoverStep(SourceCheckStep.SEARCH, 25 * hour))
        assertEquals("OK", restored.status)
        assertEquals(0, restored.failureCount)
        assertEquals(null, restored.countedAt)
        val timeout = SourceCheckEvaluator.evaluate("s1", hash, temporaryTimeout, r4, 25 * hour)
        assertEquals(SourceCheckStatus.TEMPORARY.name, timeout.status)
        assertEquals(1, timeout.failureCount)
        assertEquals(45_000L, checkBudget(30_000L, timeout))
        assertEquals(30_000L, checkBudget(30_000L, restored))
        assertEquals("INVALID,OK", restored.recentStatuses?.split(',')?.takeLast(2)?.joinToString(","))
        val again = SourceCheckEvaluator.evaluate("s1", hash, temporaryTimeout, timeout, 28 * hour)
        val third = SourceCheckEvaluator.evaluate("s1", hash, temporaryTimeout, again, 31 * hour)
        assertEquals(SourceCheckStatus.SUSPECT.name, third.status)

        var tempPrev: SourceCheckResultEntity? = null
        repeat(5) { idx ->
            tempPrev = SourceCheckEvaluator.evaluate("s2", hash, temporaryBlocked, tempPrev, idx.toLong())
            assertEquals(SourceCheckStatus.RESTRICTED.name, tempPrev!!.status)
            assertEquals(0, tempPrev!!.failureCount)
        }

        // Re-check passing immediately recovers to OK
        val recovered = SourceCheckEvaluator.evaluate(
            "s1",
            hash,
            SourceCheckOutcome.Passed(searchLatencyMs = 100L, totalLatencyMs = 350L),
            r4,
            5L,
        )
        assertEquals(SourceCheckStatus.OK.name, recovered.status)
        assertEquals(0, recovered.failureCount)
    }

    @Test
    fun `batch enforces global concurrency 5 and per-host concurrency 1`() = runBlocking {
        val entities = (1..10).map { i ->
            val host = if (i <= 4) "https://same-host.example.com/s$i" else "https://host-$i.example.com"
            sampleEntity(id = "s$i", url = host)
        }
        val storage = InMemoryCheckStorage(entities)
        val activeGlobal = AtomicInteger(0)
        val maxGlobal = AtomicInteger(0)
        val activePerHost = ConcurrentHashMap<String, AtomicInteger>()
        val maxPerHost = ConcurrentHashMap<String, AtomicInteger>()

        val factory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                override fun search(source: BookSource, keyword: String): List<SearchResult> {
                    val host = normalizedEntryHost(source.bookSourceUrl)
                    val g = activeGlobal.incrementAndGet()
                    maxGlobal.accumulateAndGet(g, ::maxOf)
                    val hCounter = activePerHost.computeIfAbsent(host) { AtomicInteger(0) }
                    val h = hCounter.incrementAndGet()
                    maxPerHost.computeIfAbsent(host) { AtomicInteger(0) }.accumulateAndGet(h, ::maxOf)
                    try {
                        Thread.sleep(40)
                        return listOf(sampleResult())
                    } finally {
                        hCounter.decrementAndGet()
                        activeGlobal.decrementAndGet()
                    }
                }

                override fun bookDetail(source: BookSource, bookUrl: String) = sampleDetail(bookUrl)
                override fun toc(source: BookSource, detail: BookDetail) = listOf(TocChapter("c1", "https://x/c1", false))
                override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?) = "正文"
                override fun cancel() = Unit
            }
        }

        val checker = SourceChecker(factory, FakeClock(), Dispatchers.IO)
        val repo = SourceCheckRepository(
            storage = storage,
            sourceChecker = checker,
            clock = FakeClock(),
            workerDispatcher = Dispatchers.IO,
            maxGlobalConcurrency = 5,
            singleSourceTimeoutMs = 5_000L,
        )

        val progress = repo.checkSources(entities.map { it.id })
        assertEquals(10, progress.completed)
        assertEquals(10, progress.total)
        assertEquals(0, progress.abnormalCount)
        assertTrue(maxGlobal.get() <= 5, "Expected max global concurrency <= 5, was ${maxGlobal.get()}")
        assertEquals(1, maxPerHost["same-host.example.com"]?.get())
    }

    @Test
    fun `single source timeout does not cancel other sources, and external cancel does not record failures`() = runBlocking {
        val entities = listOf(
            sampleEntity(id = "fast", url = "https://fast.example.com"),
            sampleEntity(id = "slow", url = "https://slow.example.com"),
        )
        val storage = InMemoryCheckStorage(entities)

        val factory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                override fun search(source: BookSource, keyword: String): List<SearchResult> {
                    if (source.bookSourceUrl.contains("slow")) {
                        Thread.sleep(2_000)
                    }
                    return listOf(sampleResult())
                }

                override fun bookDetail(source: BookSource, bookUrl: String) = sampleDetail(bookUrl)
                override fun toc(source: BookSource, detail: BookDetail) = listOf(TocChapter("c1", "https://x/c1", false))
                override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?) = "正文"
                override fun cancel() = Unit
            }
        }

        val checker = SourceChecker(factory, FakeClock(), Dispatchers.IO)
        val repo = SourceCheckRepository(
            storage = storage,
            sourceChecker = checker,
            clock = FakeClock(),
            workerDispatcher = Dispatchers.IO,
            singleSourceTimeoutMs = 150L,
        )

        val result = repo.checkSources(listOf("fast", "slow"))
        assertEquals(2, result.completed)
        assertEquals(1, result.abnormalCount)
        assertEquals(SourceCheckStatus.OK.name, storage.results["fast"]?.status)
        assertEquals(SourceCheckStatus.TEMPORARY.name, storage.results["slow"]?.status)
        assertEquals(SourceCheckErrorCode.NETWORK_TIMEOUT.name, storage.results["slow"]?.errorCode)

        val outage = InMemoryCheckStorage((1..3).map { sampleEntity("s$it", "https://slow$it.example.com") })
        val ids = (1..3).map { "s$it" }
        val offlineRepo = SourceCheckRepository(outage, checker, offline = { true })
        assertEquals(3, offlineRepo.checkSources(ids).networkSkipped)
        val batch = SourceCheckRepository(outage, checker, singleSourceTimeoutMs = 150L).checkSources(ids)
        assertEquals(3, batch.networkSkipped)
        assertEquals(3, batch.completed)
        assertTrue(outage.results.isEmpty())

        // Now test user cancellation preserves old result and does not record failure
        val cancelStorage = InMemoryCheckStorage(listOf(sampleEntity(id = "c1", url = "https://cancel.example.com")))
        val cancelCalled = AtomicBoolean(false)
        val blockingFactory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = object : SourceCheckRunner {
                override fun search(source: BookSource, keyword: String): List<SearchResult> {
                    Thread.sleep(5_000)
                    return listOf(sampleResult())
                }

                override fun bookDetail(source: BookSource, bookUrl: String) = sampleDetail(bookUrl)
                override fun toc(source: BookSource, detail: BookDetail) = emptyList<TocChapter>()
                override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?) = ""
                override fun cancel() {
                    cancelCalled.set(true)
                }
            }
        }
        val cancelRepo = SourceCheckRepository(
            storage = cancelStorage,
            sourceChecker = SourceChecker(blockingFactory, FakeClock(), Dispatchers.IO),
            clock = FakeClock(),
            workerDispatcher = Dispatchers.IO,
            singleSourceTimeoutMs = 30_000L,
        )
        val job = launch {
            try {
                cancelRepo.checkSources(listOf("c1"))
            } catch (_: CancellationException) {
                // expected
            }
        }
        delay(80)
        job.cancel()
        job.join()
        assertTrue(cancelCalled.get())
        assertNull(cancelStorage.results["c1"])
    }

    @Test
    fun `rule update invalidates old result, stale commit is discarded, and disable re-verifies candidates`() = runBlocking {
        val rawV1 = sampleJson(url = "https://s1.example.com", versionSuffix = "v1")
        val rawV2 = sampleJson(url = "https://s1.example.com", versionSuffix = "v2")
        val e1 = sampleEntity(id = "s1", url = "https://s1.example.com", rawJson = rawV1)
        val e2 = sampleEntity(id = "s2", url = "https://s2.example.com")
        val e3 = sampleEntity(id = "s3", url = "https://s3.example.com", enabled = false)
        val storage = InMemoryCheckStorage(listOf(e1, e2, e3))

        // Seed s1, s2, s3 as INVALID under their current hashes
        for (entity in listOf(e1, e2, e3)) {
            val h = sha256Hex(entity.rawLegadoJson)
            storage.results[entity.id] = SourceCheckResultEntity(
                sourceId = entity.id,
                sourceHash = h,
                status = SourceCheckStatus.INVALID.name,
                failedStep = SourceCheckStep.SEARCH.name,
                errorCode = SourceCheckErrorCode.HTTP_NOT_FOUND.name,
                errorMessage = "入口不存在 (404)",
                searchLatencyMs = null,
                totalLatencyMs = 100L,
                failureCount = 2,
                checkedAt = 1000L,
            )
        }

        // Before rule update, s1 displays as INVALID
        assertEquals(
            SourceCheckStatus.INVALID,
            storage.results["s1"].toCheckInfo(supported = true, currentSourceHash = sha256Hex(rawV1)).status,
        )

        // Update s1's rule JSON to v2 -> displays as UNCHECKED
        storage.sources["s1"] = e1.copy(rawLegadoJson = rawV2)
        assertEquals(
            SourceCheckStatus.UNCHECKED,
            storage.results["s1"].toCheckInfo(supported = true, currentSourceHash = sha256Hex(rawV2)).status,
        )

        // Stale check commit for s1 (using v1 hash) is discarded
        val committed = storage.commitCheckResult(
            sourceId = "s1",
            checkedHash = sha256Hex(rawV1),
            outcome = SourceCheckOutcome.Passed(50L, 200L),
            checkedAt = 2000L,
        )
        assertNull(committed)

        // Disable candidates [s1, s2, s3]:
        // - s1 has changed rule hash -> skipped
        // - s3 is already disabled -> skipped
        // - only s2 is disabled!
        val repo = SourceCheckRepository(
            storage = storage,
            sourceChecker = SourceChecker(
                runnerFactory = object : SourceCheckRunnerFactory {
                    override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner = error("unused")
                },
            ),
            clock = FakeClock(),
        )
        val disabledCount = repo.disableInvalidSources(listOf("s1", "s2", "s3"))
        assertEquals(1, disabledCount)
        assertTrue(storage.sources["s1"]!!.enabled)
        assertFalse(storage.sources["s2"]!!.enabled)
        assertFalse(storage.sources["s3"]!!.enabled)
    }

    @Test
    fun `only direct unredirected search primary 404 or 410 accumulates failure count`() {
        val hash = "h-origin"
        val direct404 = SourceCheckErrorClassifier.classify(
            SourceHttpException(404, "HTTP 404", origin = SourceHttpRequestOrigin.SEARCH_PRIMARY, redirected = false),
            SourceCheckStep.SEARCH,
        )
        assertEquals(SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND, direct404.code)

        val direct410 = SourceCheckErrorClassifier.classify(
            SourceHttpException(410, "HTTP 410", origin = SourceHttpRequestOrigin.SEARCH_PRIMARY, redirected = false),
            SourceCheckStep.SEARCH,
        )
        assertEquals(SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND, direct410.code)

        // Redirected 404, unknown-origin 404 (JS helper), plain-text 404, and detail 404 must NOT accumulate
        val redirected404 = SourceCheckErrorClassifier.classify(
            SourceHttpException(404, "HTTP 404", origin = SourceHttpRequestOrigin.SEARCH_PRIMARY, redirected = true),
            SourceCheckStep.SEARCH,
        )
        assertEquals(SourceCheckErrorCode.HTTP_NOT_FOUND, redirected404.code)

        val unknownOrigin404 = SourceCheckErrorClassifier.classify(
            SourceHttpException(404, "HTTP 404", origin = SourceHttpRequestOrigin.UNKNOWN, redirected = false),
            SourceCheckStep.SEARCH,
        )
        assertEquals(SourceCheckErrorCode.HTTP_NOT_FOUND, unknownOrigin404.code)

        val plainText404 = SourceCheckErrorClassifier.classify(
            SourceException("HTTP 请求失败（状态码 404）"),
            SourceCheckStep.SEARCH,
        )
        assertEquals(SourceCheckErrorCode.UNKNOWN, plainText404.code)

        val detail404 = SourceCheckErrorClassifier.classify(
            SourceHttpException(404, "HTTP 404", origin = SourceHttpRequestOrigin.UNKNOWN, redirected = false),
            SourceCheckStep.DETAIL,
        )
        assertEquals(SourceCheckErrorCode.HTTP_NOT_FOUND, detail404.code)

        for (nonDefinitive in listOf(redirected404, unknownOrigin404, plainText404)) {
            var prev: SourceCheckResultEntity? = null
            repeat(3) { i ->
                prev = SourceCheckEvaluator.evaluate(
                    sourceId = "s-nondef",
                    sourceHash = hash,
                    outcome = SourceCheckOutcome.Failed(
                        step = SourceCheckStep.SEARCH,
                        errorCode = nonDefinitive.code,
                        errorMessage = nonDefinitive.summary,
                        searchLatencyMs = null,
                        totalLatencyMs = 100L,
                    ),
                    previous = prev,
                    checkedAt = i.toLong(),
                )
                assertEquals(SourceCheckStatus.TEMPORARY.name, prev!!.status)
                assertEquals(0, prev!!.failureCount)
            }
        }

        val detailEval = SourceCheckEvaluator.evaluate(
            sourceId = "s-detail",
            sourceHash = hash,
            outcome = SourceCheckOutcome.Failed(
                step = SourceCheckStep.DETAIL,
                errorCode = detail404.code,
                errorMessage = detail404.summary,
                searchLatencyMs = 50L,
                totalLatencyMs = 150L,
            ),
            previous = null,
            checkedAt = 1L,
        )
        assertEquals(SourceCheckStatus.PARTIAL.name, detailEval.status)
        assertEquals(0, detailEval.failureCount)
    }

    @Test
    fun `real SourceEngine with MockWebServer distinguishes direct 404, redirected 404, and JS auxiliary 404`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/").toString().removeSuffix("/")
            val checker = SourceChecker(
                runnerFactory = OkHttpSourceCheckRunnerFactory(OkHttpClient(), SystemSourceCheckClock),
                clock = SystemSourceCheckClock,
                ioDispatcher = Dispatchers.IO,
            )

            // 1. Direct search primary 404 -> SEARCH_ENTRY_NOT_FOUND
            server.enqueue(MockResponse().setResponseCode(404))
            val directOutcome = checker.check(sampleJson(url = baseUrl))
            assertTrue(directOutcome is SourceCheckOutcome.Failed)
            assertEquals(SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND, directOutcome.errorCode)

            // 2. 302 redirect -> 404 -> HTTP_NOT_FOUND (non-definitive)
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "$baseUrl/moved"))
            server.enqueue(MockResponse().setResponseCode(404))
            val redirectedOutcome = checker.check(sampleJson(url = baseUrl))
            assertTrue(redirectedOutcome is SourceCheckOutcome.Failed)
            assertEquals(SourceCheckErrorCode.HTTP_NOT_FOUND, redirectedOutcome.errorCode)

            // 3. JS auxiliary java.ajax 404 during searchUrl analysis -> HTTP_NOT_FOUND (origin UNKNOWN, non-definitive)
            server.enqueue(MockResponse().setResponseCode(404))
            val jsHelperJson = """
                {
                  "bookSourceUrl": "$baseUrl",
                  "bookSourceName": "JS Helper Source",
                  "bookSourceType": 0,
                  "searchUrl": "@js:java.ajax('$baseUrl/token'); '$baseUrl/search?q=' + key",
                  "ruleSearch": {"bookList": ".item", "name": "a@text", "bookUrl": "a@href"},
                  "ruleToc": {"chapterList": ".ch", "chapterName": "a@text", "chapterUrl": "a@href"},
                  "ruleContent": {"content": "#content@text"}
                }
            """.trimIndent()
            val jsAuxOutcome = checker.check(jsHelperJson)
            assertTrue(jsAuxOutcome is SourceCheckOutcome.Failed)
            assertEquals(SourceCheckErrorCode.HTTP_NOT_FOUND, jsAuxOutcome.errorCode)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `per-source read, runner init, and commit exceptions are isolated without overwriting valid results`() = runBlocking {
        val eReadFail = sampleEntity(id = "read_fail", url = "https://read-fail.example.com")
        val eInitFail = sampleEntity(id = "init_fail", url = "https://init-fail.example.com")
        val eCommitFail = sampleEntity(id = "commit_fail", url = "https://commit-fail.example.com")
        val eGood = sampleEntity(id = "good", url = "https://good.example.com")
        val backing = InMemoryCheckStorage(listOf(eReadFail, eInitFail, eCommitFail, eGood))

        // Pre-seed valid OK results for the failing items to ensure they are NOT overwritten
        for (entity in listOf(eReadFail, eInitFail, eCommitFail)) {
            backing.results[entity.id] = SourceCheckResultEntity(
                sourceId = entity.id,
                sourceHash = sha256Hex(entity.rawLegadoJson),
                status = SourceCheckStatus.OK.name,
                failedStep = null,
                errorCode = null,
                errorMessage = null,
                searchLatencyMs = 88L,
                totalLatencyMs = 200L,
                failureCount = 0,
                checkedAt = 500L,
            )
        }

        val flakyStorage = object : SourceCheckStorage {
            override suspend fun getActiveSource(id: String): BookSourceEntity? {
                if (id == "read_fail") throw IllegalStateException("db read failed")
                return backing.getActiveSource(id)
            }

            override suspend fun commitCheckResult(
                sourceId: String,
                checkedHash: String,
                outcome: SourceCheckOutcome,
                checkedAt: Long,
            ): SourceCheckResultEntity? {
                if (sourceId == "commit_fail") throw IllegalStateException("db commit failed")
                return backing.commitCheckResult(sourceId, checkedHash, outcome, checkedAt)
            }

            override suspend fun disableVerifiedInvalidSources(candidateIds: List<String>, now: Long): Int =
                backing.disableVerifiedInvalidSources(candidateIds, now)
        }

        val initCalls = AtomicInteger(0)
        val factory = object : SourceCheckRunnerFactory {
            override fun create(deadlineNanos: Long?, log: (String) -> Unit): SourceCheckRunner {
                val n = initCalls.incrementAndGet()
                // eInitFail is the first item to reach runner creation after eReadFail fails
                if (n == 1) throw IllegalStateException("runner init exploded")
                return object : SourceCheckRunner {
                    override fun search(source: BookSource, keyword: String) = listOf(sampleResult())
                    override fun bookDetail(source: BookSource, bookUrl: String) = sampleDetail(bookUrl)
                    override fun toc(source: BookSource, detail: BookDetail) = listOf(TocChapter("c1", "https://x/c1", false))
                    override fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?) = "正文"
                    override fun cancel() = Unit
                }
            }
        }

        val repo = SourceCheckRepository(
            storage = flakyStorage,
            sourceChecker = SourceChecker(factory, FakeClock(), Dispatchers.Unconfined),
            clock = FakeClock(),
            workerDispatcher = Dispatchers.Unconfined,
            maxGlobalConcurrency = 1,
        )

        val progress = repo.checkSources(listOf("read_fail", "init_fail", "commit_fail", "good"))
        assertEquals(4, progress.completed)
        assertEquals(4, progress.total)
        assertEquals(0, progress.abnormalCount)
        assertEquals(3, progress.internalErrorCount)

        // Good item succeeded; failing items preserved their prior OK records
        assertEquals(SourceCheckStatus.OK.name, backing.results["good"]?.status)
        assertEquals(88L, backing.results["read_fail"]?.searchLatencyMs)
        assertEquals(88L, backing.results["init_fail"]?.searchLatencyMs)
        assertEquals(88L, backing.results["commit_fail"]?.searchLatencyMs)
    }

    @Test
    fun `error summaries never leak relative paths, credentials, cookies, scripts, or HTML fragments`() {
        val networkErr = SourceCheckErrorClassifier.classify(UnknownHostException("bad.host.invalid"))
        assertEquals(SourceCheckErrorCode.NETWORK_ERROR, networkErr.code)

        val timeoutErr = SourceCheckErrorClassifier.classify(SocketTimeoutException("Read timed out"))
        assertEquals(SourceCheckErrorCode.NETWORK_TIMEOUT, timeoutErr.code)

        val sensitiveRaw = "Failed at /api/v2/search?token=secret123 Cookie: sid=xyz Authorization: Bearer topsecret\n<script>alert(1)</script><html>body</html>"
        val unknownErr = SourceCheckErrorClassifier.classify(SourceException(sensitiveRaw), SourceCheckStep.SEARCH)
        assertEquals(SourceCheckErrorCode.UNKNOWN, unknownErr.code)
        assertEquals("检测失败，请在书源调试页查看", unknownErr.summary)

        // Even if a caller bypasses the classifier and passes raw text into SourceCheckEvaluator, it is replaced with safe copy
        val entity = SourceCheckEvaluator.evaluate(
            sourceId = "s-safe",
            sourceHash = "h-safe",
            outcome = SourceCheckOutcome.Failed(
                step = SourceCheckStep.SEARCH,
                errorCode = SourceCheckErrorCode.UNKNOWN,
                errorMessage = sensitiveRaw,
                searchLatencyMs = null,
                totalLatencyMs = 50L,
            ),
            previous = null,
            checkedAt = 123L,
        )
        assertEquals("检测失败，请在书源调试页查看", entity.errorMessage)
        assertFalse(entity.errorMessage!!.contains("secret123"))
        assertFalse(entity.errorMessage!!.contains("Cookie"))
        assertFalse(entity.errorMessage!!.contains("Authorization"))
        assertFalse(entity.errorMessage!!.contains("<script>"))
        assertFalse(entity.errorMessage!!.contains("/api/v2"))
    }

    @Test
    fun `only structured local config errors count and message text never promotes an error`() = runBlocking {
        val checker = SourceChecker(
            runnerFactory = OkHttpSourceCheckRunnerFactory(OkHttpClient(), SystemSourceCheckClock),
            clock = SystemSourceCheckClock,
            ioDispatcher = Dispatchers.IO,
        )
        fun countAfterTwoRounds(outcome: SourceCheckOutcome): SourceCheckResultEntity {
            val first = SourceCheckEvaluator.evaluate("s", "h", outcome, null, 1L)
            return SourceCheckEvaluator.evaluate("s", "h", outcome, first, 3_600_001L)
        }

        // Real engine: missing searchUrl is raised structurally before any network call -> definitive.
        val missingSearchUrl = """
            {"bookSourceUrl": "https://missing.invalid", "bookSourceName": "缺搜索", "bookSourceType": 0,
             "ruleSearch": {"bookList": ".item", "name": "a@text", "bookUrl": "a@href"}}
        """.trimIndent()
        val missing = checker.check(missingSearchUrl)
        assertTrue(missing is SourceCheckOutcome.Failed)
        assertEquals(SourceCheckErrorCode.MISSING_RULE, missing.errorCode)
        assertEquals(SourceCheckStatus.INVALID.name, countAfterTwoRounds(missing).status)

        // Real engine: a script whose error text says "缺少规则" / "无效的 HTTP 地址" / "状态码 404" stays non-definitive.
        val noisyJs = """
            {"bookSourceUrl": "https://js.invalid", "bookSourceName": "JS", "bookSourceType": 0,
             "searchUrl": "@js:throw '缺少规则 无效的 HTTP 地址 导入书源失败 状态码 404'",
             "ruleSearch": {"bookList": ".item", "name": "a@text", "bookUrl": "a@href"}}
        """.trimIndent()
        val js = checker.check(noisyJs)
        assertTrue(js is SourceCheckOutcome.Failed)
        assertFalse(js.errorCode == SourceCheckErrorCode.MISSING_RULE || js.errorCode == SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND)
        countAfterTwoRounds(js).let {
            assertEquals(SourceCheckStatus.TEMPORARY.name, it.status)
            assertEquals(0, it.failureCount)
        }

        // Classifier: only the engine's structured exception maps to MISSING_RULE.
        assertEquals(
            SourceCheckErrorCode.MISSING_RULE,
            SourceCheckErrorClassifier.classify(SourceRuleMissingException("搜索 失败（searchUrl）：缺少规则")).code,
        )
        assertFalse(SourceCheckErrorClassifier.classify(SourceException("搜索 失败（searchUrl）：缺少规则")).code == SourceCheckErrorCode.MISSING_RULE)
        // Wrapped inside another error (e.g. a JS helper) it no longer counts either.
        assertFalse(
            SourceCheckErrorClassifier.classify(SourceException("JS 执行", SourceRuleMissingException("缺少规则"))).code ==
                SourceCheckErrorCode.MISSING_RULE,
        )

        // Text-derived INVALID_URL / INVALID_JSON during search, and access restrictions never become definitive.
        for (code in listOf(
            SourceCheckErrorCode.INVALID_URL,
            SourceCheckErrorCode.INVALID_JSON,
            SourceCheckErrorCode.HTTP_AUTH,
            SourceCheckErrorCode.HTTP_BLOCKED,
            SourceCheckErrorCode.HTTP_SERVER_ERROR,
            SourceCheckErrorCode.CAPTCHA_OR_VERIFY,
            SourceCheckErrorCode.JS_ERROR,
            SourceCheckErrorCode.SEARCH_EMPTY,
        )) {
            val result = countAfterTwoRounds(SourceCheckOutcome.Failed(SourceCheckStep.SEARCH, code, "", null, 1L))
            val restricted = code in setOf(SourceCheckErrorCode.HTTP_AUTH, SourceCheckErrorCode.HTTP_BLOCKED, SourceCheckErrorCode.CAPTCHA_OR_VERIFY)
            assertEquals(if (restricted) "RESTRICTED" else "TEMPORARY", result.status, code.name)
            assertEquals(if (code == SourceCheckErrorCode.HTTP_SERVER_ERROR) 1 else 0, result.failureCount, code.name)
        }

        // Undecodable JSON is a structural PREPARE failure and still counts.
        val broken = checker.check("{not json")
        assertTrue(broken is SourceCheckOutcome.Failed)
        assertEquals(SourceCheckStep.PREPARE, broken.step)
        assertEquals(SourceCheckErrorCode.INVALID_JSON, broken.errorCode)
        assertEquals(SourceCheckStatus.INVALID.name, countAfterTwoRounds(broken).status)
    }

    @Test
    fun `persisted message accepts controlled http copy only for http codes`() {
        assertEquals("搜索入口不存在 (404)", SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND, "搜索入口不存在 (404)"))
        assertEquals("检测失败，请在书源调试页查看", SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.UNKNOWN, "需要登录 (401)"))
        assertEquals("请求超时", SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.NETWORK_TIMEOUT, "timeout at /a?token=1"))
        val relative = SourceCheckErrorClassifier.classify(
            SourceException("搜索 失败（searchUrl：/s?k={{key}}&token=abc）：Set-Cookie: sid=1\nAuthorization: Bearer x <div>resp</div>"),
            SourceCheckStep.SEARCH,
        )
        assertEquals("检测失败，请在书源调试页查看", relative.summary)
    }
}
