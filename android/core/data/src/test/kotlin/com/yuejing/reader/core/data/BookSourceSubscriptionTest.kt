package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.SourceCheckResultDao
import com.yuejing.reader.core.database.SourceCheckResultEntity
import com.yuejing.reader.core.database.SourceSubscriptionDao
import com.yuejing.reader.core.database.SourceSubscriptionEntity
import com.yuejing.reader.core.database.SubscriptionSourceCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookSourceSubscriptionTest {

    private fun validSourceJson(name: String, url: String, group: String = "测试"): String =
        """{"bookSourceName":"$name","bookSourceUrl":"$url","bookSourceGroup":"$group","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":".item","name":".title","bookUrl":"a@href"}}"""

    private fun checkEntity(sourceId: String): SourceCheckResultEntity =
        SourceCheckResultEntity(
            sourceId = sourceId,
            status = "OK",
            checkedAt = 1000L,
            searchLatencyMs = 120L,
            totalLatencyMs = 240L,
            failedStep = null,
            errorCode = null,
            errorMessage = null,
            sourceHash = "hash-$sourceId",
            failureCount = 0,
        )

    private inner class InMemoryDb {
        val sources = LinkedHashMap<String, BookSourceEntity>()
        val subscriptions = LinkedHashMap<String, SourceSubscriptionEntity>()
        val checks = LinkedHashMap<String, SourceCheckResultEntity>()
        var failOnSourceUpsert = false

        val sourceDao = object : BookSourceDao {
            override fun observeActive(): Flow<List<BookSourceEntity>> = emptyFlow()
            override suspend fun getAllIncludingDeleted(): List<BookSourceEntity> = sources.values.toList()
            override suspend fun getById(id: String): BookSourceEntity? = sources[id]?.takeIf { !it.isDeleted }
            override suspend fun activeIdsBySubscription(subscriptionId: String): List<String> =
                sources.values.filter { !it.isDeleted && it.subscriptionId == subscriptionId }.map { it.id }

            override fun observeCountsBySubscription(): Flow<List<SubscriptionSourceCount>> = emptyFlow()
            override suspend fun upsertAll(entities: List<BookSourceEntity>) {
                if (failOnSourceUpsert) throw IOException("模拟数据库写入失败")
                entities.forEach { sources[it.id] = it }
            }

            override suspend fun setEnabled(ids: List<String>, enabled: Boolean, now: Long) {
                ids.forEach { id -> sources[id]?.let { sources[id] = it.copy(enabled = enabled, updatedAt = now) } }
            }

            override suspend fun softDelete(ids: List<String>, now: Long) {
                ids.forEach { id -> sources[id]?.let { sources[id] = it.copy(isDeleted = true, updatedAt = now) } }
            }

            override suspend fun detachSubscription(subscriptionId: String) {
                sources.replaceAll { _, e -> if (e.subscriptionId == subscriptionId) e.copy(subscriptionId = null) else e }
            }

            override suspend fun softDeleteBySubscription(subscriptionId: String, now: Long) {
                sources.replaceAll { _, e ->
                    if (e.subscriptionId == subscriptionId && !e.isDeleted) e.copy(isDeleted = true, updatedAt = now) else e
                }
            }
        }

        val subscriptionDao = object : SourceSubscriptionDao {
            override fun observeActive(): Flow<List<SourceSubscriptionEntity>> = emptyFlow()
            override suspend fun getAllActive(): List<SourceSubscriptionEntity> =
                subscriptions.values.filter { !it.isDeleted }

            override suspend fun getById(id: String): SourceSubscriptionEntity? =
                subscriptions[id]?.takeIf { !it.isDeleted }

            override suspend fun upsert(entity: SourceSubscriptionEntity) {
                subscriptions[entity.id] = entity
            }

            override suspend fun softDelete(id: String, now: Long) {
                subscriptions[id]?.let { subscriptions[id] = it.copy(isDeleted = true, updatedAt = now) }
            }
        }

        val checkDao = object : SourceCheckResultDao {
            override fun observeAll(): Flow<List<SourceCheckResultEntity>> = emptyFlow()
            override suspend fun getBySourceId(sourceId: String): SourceCheckResultEntity? = checks[sourceId]
            override suspend fun getBySourceIds(sourceIds: List<String>): List<SourceCheckResultEntity> =
                sourceIds.mapNotNull { checks[it] }

            override suspend fun upsert(entity: SourceCheckResultEntity) {
                checks[entity.sourceId] = entity
            }

            override suspend fun deleteBySourceIds(sourceIds: List<String>) {
                sourceIds.forEach { checks.remove(it) }
            }
        }

        suspend fun runTransaction(block: suspend () -> Any?): Any? {
            val sourcesSnap = LinkedHashMap(sources)
            val subsSnap = LinkedHashMap(subscriptions)
            val checksSnap = LinkedHashMap(checks)
            return try {
                block()
            } catch (t: Throwable) {
                sources.clear(); sources.putAll(sourcesSnap)
                subscriptions.clear(); subscriptions.putAll(subsSnap)
                checks.clear(); checks.putAll(checksSnap)
                throw t
            }
        }

        fun seedTwoSubscriptions(sub1Url: String, sub2Url: String = "https://other.example/sub2.json") {
            subscriptions["sub-1"] = SourceSubscriptionEntity(
                id = "sub-1",
                name = "主订阅",
                url = sub1Url,
                lastFetchedAt = 5000L,
                updatedAt = 5000L,
                isDeleted = false,
            )
            subscriptions["sub-2"] = SourceSubscriptionEntity(
                id = "sub-2",
                name = "次订阅",
                url = sub2Url,
                lastFetchedAt = 5000L,
                updatedAt = 5000L,
                isDeleted = false,
            )
            sources["src-a"] = BookSourceEntity(
                id = "src-a", name = "书源A", url = "https://a.example", group = "测试",
                enabled = true, rawLegadoJson = validSourceJson("书源A", "https://a.example"),
                weight = 0, subscriptionId = "sub-1", updatedAt = 5000L, isDeleted = false,
                supported = true, hasJs = false,
            )
            sources["src-b"] = BookSourceEntity(
                id = "src-b", name = "书源B", url = "https://b.example", group = "测试",
                enabled = true, rawLegadoJson = validSourceJson("书源B", "https://b.example"),
                weight = 0, subscriptionId = "sub-1", updatedAt = 5000L, isDeleted = false,
                supported = true, hasJs = false,
            )
            sources["src-c"] = BookSourceEntity(
                id = "src-c", name = "书源C", url = "https://c.example", group = "测试",
                enabled = true, rawLegadoJson = validSourceJson("书源C", "https://c.example"),
                weight = 0, subscriptionId = "sub-2", updatedAt = 5000L, isDeleted = false,
                supported = true, hasJs = false,
            )
            checks["src-a"] = checkEntity("src-a")
            checks["src-b"] = checkEntity("src-b")
            checks["src-c"] = checkEntity("src-c")
        }
    }

    private fun newRepo(db: InMemoryDb): BookSourceRepository = BookSourceRepository(
        sourceDao = db.sourceDao,
        subscriptionDao = db.subscriptionDao,
        checkResultDao = db.checkDao,
        client = OkHttpClient(),
        runInTransaction = db::runTransaction,
    )

    @Test
    fun decideSubscriptionImportRules() {
        assertEquals(SubscriptionImportAction.REJECT_NO_VALID, decideSubscriptionImport(0, 0))
        assertEquals(SubscriptionImportAction.REJECT_NO_VALID, decideSubscriptionImport(0, 1))
        assertEquals(SubscriptionImportAction.IMPORT_WITHOUT_PRUNE, decideSubscriptionImport(1, 1))
        assertEquals(SubscriptionImportAction.IMPORT_AND_PRUNE, decideSubscriptionImport(1, 0))
    }

    @Test
    fun refreshAbnormalResponsesPreserveAllSourcesChecksAndTimestamp() = runBlocking {
        val cases = listOf(
            "http500" to MockResponse().setResponseCode(500),
            "invalidJson" to MockResponse().setBody("{not json"),
            "emptyArray" to MockResponse().setBody("[]"),
            "errorObject" to MockResponse().setBody("""{"error":"暂时不可用"}"""),
        )
        for ((label, response) in cases) {
            MockWebServer().use { server ->
                server.enqueue(response)
                val db = InMemoryDb()
                db.seedTwoSubscriptions(server.url("/sub1.json").toString())
                val repo = newRepo(db)

                assertFailsWith<Exception>("case=$label should fail") {
                    repo.refreshSubscription("sub-1")
                }

                // A, B, C, their check results, and lastFetchedAt must remain untouched
                assertFalse(db.sources["src-a"]!!.isDeleted, "case=$label")
                assertFalse(db.sources["src-b"]!!.isDeleted, "case=$label")
                assertFalse(db.sources["src-c"]!!.isDeleted, "case=$label")
                assertNotNull(db.checks["src-a"], "case=$label")
                assertNotNull(db.checks["src-b"], "case=$label")
                assertNotNull(db.checks["src-c"], "case=$label")
                assertEquals(5000L, db.subscriptions["sub-1"]!!.lastFetchedAt, "case=$label")
            }
        }
    }

    @Test
    fun refreshPartialValidUpdatesValidKeepsMissingAndItsCheckResult() = runBlocking {
        MockWebServer().use { server ->
            val updatedA = validSourceJson("书源A新版", "https://a.example", group = "新分组")
            server.enqueue(MockResponse().setBody("""[$updatedA, {"broken": true}]"""))

            val db = InMemoryDb()
            db.seedTwoSubscriptions(server.url("/sub1.json").toString())
            val repo = newRepo(db)

            val result = repo.refreshSubscription("sub-1")

            assertEquals(0, result.added)
            assertEquals(1, result.updated)
            assertEquals(1, result.invalid)
            assertEquals(0, result.removed)

            // A updated and its check result invalidated; B & C untouched with check results kept
            assertEquals("书源A新版", db.sources["src-a"]!!.name)
            assertNull(db.checks["src-a"])
            assertFalse(db.sources["src-b"]!!.isDeleted)
            assertNotNull(db.checks["src-b"])
            assertFalse(db.sources["src-c"]!!.isDeleted)
            assertNotNull(db.checks["src-c"])
            assertTrue(db.subscriptions["sub-1"]!!.lastFetchedAt!! > 5000L)
        }
    }

    @Test
    fun refreshAllValidPrunesMissingAndAutoRefreshIsolatesFailures() = runBlocking {
        MockWebServer().use { server ->
            // Manual refresh: only valid A returned -> B removed, C kept
            server.enqueue(MockResponse().setBody("[${validSourceJson("书源A", "https://a.example")}]"))
            val db = InMemoryDb()
            db.seedTwoSubscriptions(server.url("/sub1.json").toString(), server.url("/sub2.json").toString())
            val repo = newRepo(db)

            val result = repo.refreshSubscription("sub-1")
            assertEquals(1, result.removed)
            assertEquals(0, result.invalid)
            assertFalse(db.sources["src-a"]!!.isDeleted)
            assertTrue(db.sources["src-b"]!!.isDeleted)
            assertNull(db.checks["src-b"])
            assertFalse(db.sources["src-c"]!!.isDeleted)
            assertTrue(db.subscriptions["sub-1"]!!.lastFetchedAt!! > 5000L)

            // Auto refresh: sub-1 fails with error object, sub-2 succeeds independently
            db.subscriptions["sub-1"] = db.subscriptions["sub-1"]!!.copy(lastFetchedAt = 1000L)
            db.subscriptions["sub-2"] = db.subscriptions["sub-2"]!!.copy(lastFetchedAt = 1000L)
            server.enqueue(MockResponse().setBody("""{"error":"服务维护中"}"""))
            server.enqueue(MockResponse().setBody("[${validSourceJson("书源C新版", "https://c.example")}]"))

            repo.refreshDueSubscriptions()

            assertFalse(db.sources["src-a"]!!.isDeleted)
            assertEquals(1000L, db.subscriptions["sub-1"]!!.lastFetchedAt)
            assertEquals("书源C新版", db.sources["src-c"]!!.name)
            assertTrue(db.subscriptions["sub-2"]!!.lastFetchedAt!! > 1000L)
        }
    }

    @Test
    fun addSubscriptionRetriesNeverCreateDuplicateOrOrphanSubscriptions() = runBlocking {
        MockWebServer().use { server ->
            val db = InMemoryDb()
            val repo = newRepo(db)
            val url = server.url("/new-sub.json").toString()

            // Two consecutive failures (error object, then HTTP 500) -> 0 subscriptions in DB
            server.enqueue(MockResponse().setBody("""{"error":"unavailable"}"""))
            assertFailsWith<IllegalArgumentException> { repo.addSubscription("新订阅", url) }
            server.enqueue(MockResponse().setResponseCode(500))
            assertFailsWith<IOException> { repo.addSubscription("新订阅", url) }
            assertEquals(0, db.subscriptions.size)
            assertEquals(0, db.sources.size)

            // Simulate DB write failure inside transaction -> rollback leaves 0 orphan subscriptions
            server.enqueue(MockResponse().setBody("[${validSourceJson("书源X", "https://x.example")}]"))
            db.failOnSourceUpsert = true
            assertFailsWith<IOException> { repo.addSubscription("新订阅", url) }
            assertEquals(0, db.subscriptions.size)
            assertEquals(0, db.sources.size)

            // Third attempt succeeds -> exactly 1 subscription with associated source
            db.failOnSourceUpsert = false
            server.enqueue(MockResponse().setBody("[${validSourceJson("书源X", "https://x.example")}]"))
            val result = repo.addSubscription("新订阅", url)
            assertEquals(1, result.added)
            assertEquals(1, db.subscriptions.size)
            val savedSub = db.subscriptions.values.single()
            assertEquals("新订阅", savedSub.name)
            assertNotNull(savedSub.lastFetchedAt)
            val savedSource = db.sources.values.single()
            assertEquals(savedSub.id, savedSource.subscriptionId)
        }
    }

    @Test
    fun deleteSubscriptionWithSourcesDuringRefreshDoesNotResurrectOrImportNewSources() = runBlocking {
        val requestReceived = CountDownLatch(1)
        val allowResponse = CountDownLatch(1)
        val lateBody = "[${validSourceJson("书源A", "https://a.example")}, ${validSourceJson("新书源D", "https://d.example")}]"

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requestReceived.countDown()
                    assertTrue(allowResponse.await(5, TimeUnit.SECONDS))
                    return MockResponse().setBody(lateBody)
                }
            }
            val db = InMemoryDb()
            db.seedTwoSubscriptions(server.url("/sub1.json").toString())
            val repo = newRepo(db)

            val refreshDeferred = async(Dispatchers.IO) {
                runCatching { repo.refreshSubscription("sub-1") }
            }
            assertTrue(requestReceived.await(5, TimeUnit.SECONDS))

            // Delete subscription AND its sources while refresh HTTP call is in flight
            repo.deleteSubscription("sub-1", deleteSources = true)
            assertTrue(db.subscriptions["sub-1"]!!.isDeleted)
            assertTrue(db.sources["src-a"]!!.isDeleted)
            assertTrue(db.sources["src-b"]!!.isDeleted)

            // Now release the late response
            allowResponse.countDown()
            val outcome = refreshDeferred.await()

            assertTrue(outcome.isFailure)
            assertEquals("订阅不存在", outcome.exceptionOrNull()?.message)
            assertTrue(db.subscriptions["sub-1"]!!.isDeleted)
            assertTrue(db.sources["src-a"]!!.isDeleted)
            assertTrue(db.sources["src-b"]!!.isDeleted)
            assertTrue(db.sources.values.none { it.url == "https://d.example" })
            assertFalse(db.sources["src-c"]!!.isDeleted)
        }
    }

    @Test
    fun deleteSubscriptionKeepingSourcesDuringRefreshDoesNotRebindOrImportNewSources() = runBlocking {
        val requestReceived = CountDownLatch(1)
        val allowResponse = CountDownLatch(1)
        val lateBody = "[${validSourceJson("书源A新版", "https://a.example")}, ${validSourceJson("新书源D", "https://d.example")}]"

        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requestReceived.countDown()
                    assertTrue(allowResponse.await(5, TimeUnit.SECONDS))
                    return MockResponse().setBody(lateBody)
                }
            }
            val db = InMemoryDb()
            db.seedTwoSubscriptions(server.url("/sub1.json").toString())
            val repo = newRepo(db)

            val refreshDeferred = async(Dispatchers.IO) {
                runCatching { repo.refreshSubscription("sub-1") }
            }
            assertTrue(requestReceived.await(5, TimeUnit.SECONDS))

            // Delete subscription while keeping its sources detached
            repo.deleteSubscription("sub-1", deleteSources = false)
            assertTrue(db.subscriptions["sub-1"]!!.isDeleted)
            assertFalse(db.sources["src-a"]!!.isDeleted)
            assertNull(db.sources["src-a"]!!.subscriptionId)

            allowResponse.countDown()
            val outcome = refreshDeferred.await()

            assertTrue(outcome.isFailure)
            assertEquals("订阅不存在", outcome.exceptionOrNull()?.message)
            assertTrue(db.subscriptions["sub-1"]!!.isDeleted)
            assertFalse(db.sources["src-a"]!!.isDeleted)
            assertNull(db.sources["src-a"]!!.subscriptionId)
            assertEquals("书源A", db.sources["src-a"]!!.name)
            assertTrue(db.sources.values.none { it.url == "https://d.example" })
        }
    }
}
