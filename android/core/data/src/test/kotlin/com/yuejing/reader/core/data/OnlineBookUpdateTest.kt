package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.SubscriptionSourceCount
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.source.SourceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnlineBookUpdateTest {
    @Volatile private var detailTitle = "斗罗"

    @Test
    fun foreignDetailDoesNotOverrideSearch() = withRepo { repo, _ ->
        detailTitle = "海贼之银狐大将"
        val id = repo.addToShelf(hit().copy(intro = "搜索", coverUrl = "正确", kind = "校园"))
        val row = online.getByBookId(id)!!
        assertEquals("搜索", row.intro)
        assertEquals("正确", row.coverUrl)
        assertEquals("校园", row.kind)
    }
    @Test
    fun refreshRepairsLegacyMetadataAndSwitchRejectsForeignDetail() = withRepo { repo, _ ->
        detailTitle = "《斗 罗》：番外"
        val id = shelve(repo)
        val metadata = com.yuejing.reader.core.database.BookMetadataEntity(id, "jjwxc", "12345", "补充", null, null, 1)
        books.saveMetadata(metadata)
        val row = online.getByBookId(id)!!
        assertEquals("详情", row.intro)
        online.upsert(row.copy(coverPath = "manual"))
        detailTitle = "异书"
        repo.checkUpdates(force = true)
        assertEquals(metadata, books.metadata[id])
        val fixed = online.getByBookId(id)!!
        assertEquals(null, fixed.intro)
        assertEquals(null, fixed.coverUrl)
        assertEquals("manual", fixed.coverPath)
        repo.changeSource(id, hit("s2").copy(intro = "新源"))
        assertEquals(metadata, books.metadata[id])
        assertEquals("新源", online.getByBookId(id)!!.intro)
        assertEquals("manual", online.getByBookId(id)!!.coverPath)
    }
    @Test
    fun changeSourceKeepsMetadataTheNewSourceLacks() = withRepo { repo, _ ->
        val id = shelve(repo)
        online.upsert(online.getByBookId(id)!!.copy(intro = "原简介", coverUrl = "原封面", kind = "原分类", tocUpdatedAt = 1))
        detailTitle = "异书"
        repo.changeSource(id, hit("s2").copy(intro = null, coverUrl = "", kind = null))
        val row = online.getByBookId(id)!!
        assertEquals("s2", row.sourceId)
        assertEquals("原简介", row.intro)
        assertEquals("原封面", row.coverUrl)
        assertEquals("原分类", row.kind)
        assertTrue(repo.tocVersion(id)!! > 1)
    }

    private val books = FakeBookDao()
    private val chapters = FakeChapterDao()
    private val online = FakeOnlineBookDao()
    private val sources = mutableListOf<BookSourceEntity>()
    private val hits = ConcurrentHashMap<String, AtomicInteger>()
    @Volatile private var toc = listOf("第一章", "第二章")
    @Volatile private var blankChapters = false
    @Volatile private var slowChapters = false
    @Volatile private var chapterGate: CountDownLatch? = null
    private lateinit var dir: File

    private fun source(id: String, root: String) = BookSourceEntity(
        id = id, name = id, url = root, group = null, enabled = true,
        rawLegadoJson = """{"bookSourceUrl":"$root","bookSourceName":"$id",
            "ruleBookInfo":{"init":"@css:article","name":"tag.h1@text","author":"class.au@text","intro":"tag.p@text","kind":"tag.b@text","coverUrl":"tag.img@src","tocUrl":"tag.a@href"},
            "ruleToc":{"chapterList":"class.c","chapterName":"tag.a@text","chapterUrl":"tag.a@href"},
            "ruleContent":{"content":"@css:div.body@html"}}""",
        weight = 0, subscriptionId = null, updatedAt = 0, isDeleted = false, supported = true, hasJs = false,
    )

    private fun withRepo(test: suspend (OnlineBookRepository, String) -> Unit) {
        dir = Files.createTempDirectory("online-update-test").toFile()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val gate = chapterGate
                    hits.getOrPut(path) { AtomicInteger() }.incrementAndGet()
                    if (path.startsWith("/c")) gate?.await(10, TimeUnit.SECONDS)
                    return when {
                        path == "/book" -> MockResponse().setBody("""<article><h1>$detailTitle</h1><p>详情</p><b>分类</b><img src="/wrong"><span class="au">三少</span><a href="/toc">目录</a></article>""")
                        path == "/toc" -> MockResponse().setBody(
                            toc.mapIndexed { i, t -> """<div class="c"><a href="/c$i">$t</a></div>""" }.joinToString(""),
                        )
                        path.startsWith("/c") -> MockResponse()
                            .setBody(if (blankChapters) "<div class=\"body\"><p> </p></div>" else "<div class=\"body\"><p>正文${path.drop(2)}</p></div>")
                            .also { if (slowChapters) it.setBodyDelay(5, java.util.concurrent.TimeUnit.SECONDS) }
                        else -> MockResponse().setBody("<p>?</p>")
                    }
                }
            }
            server.start()
            val root = server.url("/").toString()
            sources += source("s1", root)
            sources += source("s2", root + "second/")
            val sourceDao = object : BookSourceDao {
                override fun observeActive(): Flow<List<BookSourceEntity>> = MutableStateFlow(sources.toList())
                override suspend fun getById(id: String) = sources.firstOrNull { it.id == id }
                override suspend fun getAllIncludingDeleted() = TODO()
                override suspend fun activeIdsBySubscription(subscriptionId: String) = TODO()
                override fun observeCountsBySubscription(): Flow<List<SubscriptionSourceCount>> = emptyFlow()
                override suspend fun upsertAll(entities: List<BookSourceEntity>) = TODO()
                override suspend fun setEnabled(ids: List<String>, enabled: Boolean, now: Long) = TODO()
                override suspend fun softDelete(ids: List<String>, now: Long) = TODO()
                override suspend fun detachSubscription(subscriptionId: String) = TODO()
                override suspend fun softDeleteBySubscription(subscriptionId: String, now: Long) = TODO()
            }
            val repo = OnlineBookRepository(
                filesDir = dir, bookDao = books, chapterDao = chapters, onlineBookDao = online, sourceDao = sourceDao,
                client = OkHttpClient(), inTransaction = { it() },
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO), cacheGapMs = 0,
            )
            try {
                runBlocking { withTimeout(60_000) { test(repo, root) } }
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    private fun hit(sourceId: String = "s1") = OnlineSearchHit(sourceId, sourceId, "/book", "斗罗", "三少", null, null, null, null)

    private suspend fun shelve(repo: OnlineBookRepository) = repo.addToShelf(hit())

    private fun cacheFile(id: String, i: Int) = File(dir, "online/$id/$i.txt")

    private suspend fun awaitFinished(repo: OnlineBookRepository, id: String) =
        withTimeout(15_000) { repo.cacheProgress.first { it[id]?.running == false } }.getValue(id)

    @Test
    fun reAddingDeletedBookFromAnotherSourceDropsOldText() = withRepo { repo, _ ->
        val id = shelve(repo)
        repo.chapterText(id, 0)
        books.update(books.rows.single().copy(isDeleted = true))
        assertEquals(id, repo.addToShelf(hit("s2")))
        assertTrue(repo.cachedChapterIndices(id).isEmpty())
        assertFalse(chapters.rows.first().isCached)
        assertEquals(id, repo.addToShelf(hit("s2")))
        assertEquals(1, books.rows.size)
    }

    @Test
    fun delayedChapterCannotRepopulateCacheAfterSourceChange() = withRepo { repo, _ ->
        val id = shelve(repo)
        coroutineScope {
            val gate = CountDownLatch(1)
            chapterGate = gate
            val pending = async { runCatching { repo.chapterText(id, 0) } }
            try {
                withTimeout(5000) { while (hits["/c0"]?.get() != 1) delay(10) }
                repo.changeSource(id, hit("s2"))
            } finally {
                gate.countDown()
            }
            assertEquals("书源或目录已变更，请重新加载", pending.await().exceptionOrNull()?.message)
        }
        assertFalse(cacheFile(id, 0).exists())
        assertFalse(chapters.rows.first().isCached)
        assertTrue(repo.chapterText(id, 0).contains("正文"))
        assertEquals(2, hits["/c0"]?.get())
    }

    @Test
    fun cachingRepairsTruncatedFilesAndOfflineReadingUsesDisk() = withRepo { repo, _ ->
        val id = shelve(repo)
        repo.chapterText(id, 0)
        cacheFile(id, 0).writeText("")
        assertFalse(0 in repo.cachedChapterIndices(id))
        assertTrue(repo.startCaching(id, 0, 1))
        assertEquals(1, awaitFinished(repo, id).done)
        sources.clear()
        assertTrue(repo.chapterText(id, 0).contains("正文"))
        assertEquals(2, hits["/c0"]?.get())
    }

    @Test
    fun changeSourceReplacesChaptersDropsCacheKeepsCover() = withRepo { repo, _ ->
        val id = shelve(repo)
        repo.chapterText(id, 0)
        val cover = File(dir, "online/$id/cover").apply { writeText("img") }
        online.rows[id] = online.rows.getValue(id).copy(coverPath = cover.path, newChapterCount = 3)
        toc = listOf("第一章", "第二章", "第三章")
        assertEquals("s1", repo.currentSourceId(id))

        repo.changeSource(id, hit("s2"))

        assertEquals("s2", repo.currentSourceId(id))
        assertEquals(3, chapters.rows.size)
        assertTrue(chapters.rows.none { it.isCached })
        assertEquals(3, books.rows.single().totalChapters)
        assertFalse(cacheFile(id, 0).exists())
        assertTrue(cover.exists())
        assertEquals(cover.path, online.rows.getValue(id).coverPath)
        assertEquals(0, online.rows.getValue(id).newChapterCount)
    }

    @Test
    fun changeSourceFailureLeavesBookUntouched() = withRepo { repo, _ ->
        val id = shelve(repo)
        repo.chapterText(id, 0)
        toc = emptyList()
        val error = assertFailsWith<SourceException> { repo.changeSource(id, hit("s2")) }
        assertEquals("目录为空", error.message)
        assertEquals("s1", repo.currentSourceId(id))
        assertEquals(2, chapters.rows.size)
        assertTrue(cacheFile(id, 0).exists())
        assertTrue(chapters.rows[0].isCached)
    }

    @Test
    fun longerTocAppendsAndAccumulatesNewChapterCount() = withRepo { repo, _ ->
        val id = shelve(repo)
        repo.chapterText(id, 0)
        toc = listOf("第一章", "第二章", "第三章")
        assertEquals(1, repo.checkUpdates(true).updatedBooks)
        assertEquals(1, online.rows.getValue(id).newChapterCount)
        toc = listOf("第一章", "第二章", "第三章", "第四章", "第五章")
        val summary = repo.checkUpdates(true)
        assertEquals(1, summary.checked)
        assertEquals(0, summary.failed)
        assertEquals(3, online.rows.getValue(id).newChapterCount)
        assertEquals(listOf("第一章", "第二章", "第三章", "第四章", "第五章"), chapters.rows.map { it.title })
        assertEquals(5, books.rows.single().totalChapters)
        assertEquals("第五章", online.rows.getValue(id).lastChapter)
        assertTrue(chapters.rows[0].isCached)
        repo.clearNewChapters(id)
        assertEquals(0, online.rows.getValue(id).newChapterCount)
    }

    @Test
    fun renamedChapterReplacesTocKeepsCacheOfSameNameSameIndex() = withRepo { repo, _ ->
        val id = shelve(repo)
        repo.chapterText(id, 0)
        repo.chapterText(id, 1)
        toc = listOf("第一章", "改名后", "第三章")
        val summary = repo.checkUpdates(true)
        assertEquals(0, summary.updatedBooks)
        assertEquals(listOf("第一章", "改名后", "第三章"), chapters.rows.map { it.title })
        assertEquals(listOf(true, false, false), chapters.rows.map { it.isCached })
        assertTrue(cacheFile(id, 0).exists())
        assertFalse(cacheFile(id, 1).exists())
        assertEquals(0, online.rows.getValue(id).newChapterCount)
        assertEquals(3, books.rows.single().totalChapters)
    }

    @Test
    fun unforcedCheckWithinThirtyMinutesIsSkipped() = withRepo { repo, _ ->
        shelve(repo)
        assertEquals(1, repo.checkUpdates(false).checked)
        val before = hits.getValue("/toc").get()
        assertEquals(0, repo.checkUpdates(false).checked)
        assertEquals(before, hits.getValue("/toc").get())
        assertEquals(1, repo.checkUpdates(true).checked)
    }

    @Test
    fun missingSourceCountsAsFailed() = withRepo { repo, _ ->
        shelve(repo)
        sources.clear()
        val summary = repo.checkUpdates(true)
        assertEquals(1, summary.failed)
        assertEquals(0, summary.updatedBooks)
    }

    @Test
    fun cachingSkipsCachedChaptersAndCountsDone() = withRepo { repo, _ ->
        toc = listOf("一", "二", "三", "四", "五")
        val id = shelve(repo)
        repo.chapterText(id, 1)
        val before = hits.getValue("/c1").get()
        assertTrue(repo.startCaching(id, 0, null))
        val result = awaitFinished(repo, id)
        assertEquals(4, result.done)
        assertEquals(4, result.total)
        assertEquals(0, result.failed)
        assertEquals(before, hits.getValue("/c1").get())
        assertEquals(setOf(0, 1, 2, 3, 4), repo.cachedChapterIndices(id))
        // count limits the range: nothing left to fetch.
        assertTrue(repo.startCaching(id, 2, 2))
        assertEquals(0, awaitFinished(repo, id).total)
    }

    @Test
    fun cachingStopsAfterThreeConsecutiveFailures() = withRepo { repo, _ ->
        toc = listOf("一", "二", "三", "四", "五")
        val id = shelve(repo)
        blankChapters = true
        assertTrue(repo.startCaching(id, 0, null))
        val result = awaitFinished(repo, id)
        assertEquals(3, result.failed)
        assertEquals(0, result.done)
        assertEquals("正文为空", result.error)
        assertFalse(hits.containsKey("/c3"))
    }

    @Test
    fun completedCacheCanRestartImmediately() = withRepo { repo, _ ->
        val id = shelve(repo)
        repeat(40) {
            assertTrue(repo.startCaching(id, 0, 0))
            assertEquals(0, awaitFinished(repo, id).total)
        }
    }

    @Test
    fun secondStartIsRejectedAndCancelStopsTheJob() = withRepo { repo, _ ->
        val id = shelve(repo)
        slowChapters = true
        assertTrue(repo.startCaching(id, 0, null))
        assertFalse(repo.startCaching(id, 0, null))
        assertTrue(repo.cacheProgress.value.getValue(id).running)
        repo.cancelCaching(id)
        val result = awaitFinished(repo, id)
        assertEquals(0, result.done)
        slowChapters = false
        assertTrue(repo.startCaching(id, 0, null)) // job slot was released
        assertEquals(2, awaitFinished(repo, id).done)
    }
}
