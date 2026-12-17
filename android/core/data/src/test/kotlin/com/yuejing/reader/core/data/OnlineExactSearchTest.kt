package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.SubscriptionSourceCount
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.source.SourceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** JJWXC detail matching: exact title + trusted author, filtered before loose author merging. */
class OnlineExactSearchTest {
    private val books = FakeBookDao()
    private val chapters = FakeChapterDao()
    private val online = FakeOnlineBookDao()
    private lateinit var dir: java.io.File
    @Volatile private var slowFirst = false
    @Volatile private var tocBroken = false
    private val requests = AtomicInteger()
    private val goodUrls = setOf("/a-ok", "/b-ok", "/b-colon")

    private fun path(url: String) = url.toHttpUrl().encodedPath

    private fun row(url: String, name: String, author: String) =
        """<div class="r"><a href="$url">$name</a><span class="au">$author</span></div>"""

    private fun source(id: String, root: String, weight: Int, enabled: Boolean = true) = BookSourceEntity(
        id = id, name = "源$id", url = root, group = null, enabled = enabled,
        rawLegadoJson = """{"bookSourceUrl":"$root$id/","bookSourceName":"源$id","searchUrl":"/$id/search?q={{key}}",
            "ruleSearch":{"bookList":"@css:.r","name":"tag.a@text","author":"class.au@text","bookUrl":"tag.a@href"},
            "ruleBookInfo":{"init":"@css:article","name":"tag.h1@text","author":"class.au@text","tocUrl":"tag.a@href"},
            "ruleToc":{"chapterList":"class.c","chapterName":"tag.a@text","chapterUrl":"tag.a@href"},
            "ruleContent":{"content":"@css:div.body@html"}}""",
        weight = weight, subscriptionId = null, updatedAt = 0, isDeleted = false, supported = true, hasJs = false,
    )

    private fun withRepo(extra: Int = 0, test: suspend (OnlineBookRepository) -> Unit) {
        dir = Files.createTempDirectory("exact-test").toFile()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests.incrementAndGet()
                    val path = request.path.orEmpty()
                    return when {
                        // Higher-weight source answers first; one correct hit surrounded by wrong ones.
                        path.startsWith("/a/search") && slowFirst -> MockResponse()
                            .setBody(row("/a-ok", "小师妹", "纪婴")).setBodyDelay(4, TimeUnit.SECONDS)
                        path.startsWith("/a/search") -> MockResponse().setBody(
                            row("/a-trunc", "小师妹", "纪婴…") + row("/a-prefix", "小师妹", "纪") +
                                row("/a-longer", "小师妹", "纪婴甲") + row("/a-ok", "小师妹", "作者：纪婴") +
                                row("/a-unknown", "小师妹", "未知作者") + row("/a-blank", "小师妹", "") +
                                row("/a-extra", "小师妹番外", "纪婴") +
                                // Pen names that start with "作者".
                                row("/p-full", "同名书", "作者小明") + row("/p-short", "同名书", "小明"),
                        )
                        path.startsWith("/b/search") -> MockResponse()
                            .setBody(
                                row("/b-ok", "小师妹", "纪婴") + row("/b-dots", "小师妹", "纪婴...") +
                                    row("/b-colon", "小师妹", "作者: 纪婴") + row("/p-labeled", "同名书", "作者：作者小明") +
                                    row("/p-short-b", "同名书", "小明"),
                            )
                            .setBodyDelay(300, TimeUnit.MILLISECONDS)
                        path.startsWith("/c/search") -> MockResponse().setResponseCode(500)
                        path.startsWith("/d/search") -> MockResponse().setBody(row("/d-ok", "小师妹", "纪婴"))
                        // Book detail and TOC for every candidate; source b books ("-b", "labeled", "colon") have 3 chapters.
                        path.startsWith("/toc/") -> if (tocBroken) {
                            MockResponse().setResponseCode(500)
                        } else {
                            val count = if (path.endsWith("-b") || "labeled" in path || "colon" in path || "b-ok" in path) 3 else 2
                            MockResponse().setBody(
                                (0 until count).joinToString("") { """<div class="c"><a href="/c$path/$it">第${it + 1}章</a></div>""" },
                            )
                        }
                        path.startsWith("/c/toc/") -> MockResponse().setBody("""<div class="body"><p>正文$path</p></div>""")
                        path.indexOf('/', 1) < 0 && '?' !in path ->
                            MockResponse().setBody("""<article><h1>书</h1><span class="au">x</span><a href="/toc$path">目录</a></article>""")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            server.start()
            val root = server.url("/").toString()
            val sources = FakeSources(
                listOf(source("a", root, 0), source("b", root, 1), source("c", root, 2), source("d", root, 3, enabled = false)) + List(extra) { source("e$it", root, it + 4) },
            )
            val repo = OnlineBookRepository(
                filesDir = dir, bookDao = books, chapterDao = chapters, onlineBookDao = online,
                sourceDao = sources, client = OkHttpClient(), inTransaction = { it() },
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            )
            try {
                runBlocking { test(repo) }
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun detailSearchPausesThenResumesWithoutRepeatingSources() = withRepo(extra = 10) { repo ->
        val gate = DetailSearchGate()
        var pauses = 0
        repo.searchDetail("小师妹", "纪婴", true, gate).collect { state ->
            if (state.paused) {
                pauses++
                assertEquals(10, state.doneSources)
                assertEquals(10, requests.get())
                gate.continueAll()
            }
            if (state.finished) {
                assertEquals(13, state.doneSources)
                assertEquals(13, requests.get())
                assertTrue(state.groups.single().hits.all { path(it.bookUrl) in goodUrls && it.searchLatencyMs != null })
            }
        }
        assertEquals(1, pauses)
    }

    @Test
    fun renamedBookIsFoundByAnotherNameOfTheSameAuthor() = withRepo(extra = 10) { repo ->
        suspend fun search(author: String, vararg names: String) =
            repo.searchDetail("新书名", author, true, DetailSearchGate()) { names.toList() }

        val found = DetailSearchGate().let { gate ->
            repo.searchDetail("新书名", "纪婴", true, gate) { listOf("新书名", "没有的书", "小师妹", "不再尝试") }
                .onEach { if (it.paused) gate.continueAll() }.toList()
        }
        assertEquals("小师妹", found.last().alias)
        assertTrue(found.last().finished)
        assertTrue(found.last().groups.single().hits.all { path(it.bookUrl) in goodUrls })
        // A different author never counts, and only two other names are tried.
        for (names in listOf(arrayOf("小师妹"), arrayOf("一", "二", "小师妹"))) {
            val author = if (names.size == 1) "别的作者" else "纪婴"
            val state = search(author, *names).first { it.finished || it.groups.isNotEmpty() }
            assertTrue(state.groups.isEmpty())
            assertEquals(null, state.alias)
        }
    }

    @Test
    fun originalSearchResumesWhenOtherNamesFindNothing() = withRepo(extra = 50) { repo ->
        val gate = DetailSearchGate()
        val states = repo.searchDetail("新书名", "纪婴", true, gate) { listOf("没有的书") }
            .onEach { if (it.paused) gate.continueAll() }.toList()
        assertEquals(1, states.count { it.paused })
        assertTrue(states.last().finished && states.last().alias == null)
        assertEquals(53, states.last().doneSources)
    }

    @Test
    fun slowPreferredResultsStillArriveAfterBackupStarts() = withRepo(extra = 10) { repo ->
        slowFirst = true
        val gate = DetailSearchGate()
        val updates = repo.searchDetail("小师妹", "纪婴", true, gate).toList()
        assertTrue(updates.any { it.doneSources >= 10 && it.groups.single().hits.none { hit -> hit.sourceId == "a" } })
        assertTrue(updates.last().groups.single().hits.any { it.sourceId == "a" })
        assertEquals(13, requests.get())
    }

    @Test
    fun stagesAndRanking() {
        assertEquals(listOf(4, 10, 30, 338), searchStages(382, 6).map { it.count() })
        assertEquals((0..381).toList(), searchStages(382, 0).flatten())
        assertTrue(searchStages(0, 0).isEmpty())
        val healthy = SourceHistory(chapters = 10, validChapters = 10, selections = 1)
        assertTrue(healthy.rank(1) > healthy.copy(failures = 3).rank(1))
    }

    @Test
    fun exactAuthorStripsOnlyAnExplicitLabelAndRejectsUnusableValues() {
        assertEquals("纪婴", exactAuthor(" 作者：纪婴 "))
        assertEquals("纪婴", exactAuthor("作者: 纪婴"))
        assertEquals("纪婴", exactAuthor("作者 ： 纪婴"))
        assertEquals("纪婴", exactAuthor("<b>纪婴</b>"))
        assertEquals("作者小明", exactAuthor("作者小明"))
        assertEquals("作者小明", exactAuthor("作者：作者小明"))
        assertEquals("", exactAuthor("纪婴…"))
        assertEquals("", exactAuthor("作者：纪婴..."))
        assertEquals("", exactAuthor("未知作者"))
        assertEquals("", exactAuthor("  "))
        assertEquals("", exactAuthor("<span class=\"au"))
        // Loose cleaning for ordinary search is unchanged.
        assertEquals("纪婴", cleanAuthor("纪婴…"))
        assertEquals("小明", cleanAuthor("作者小明"))
    }

    @Test
    fun penNameStartingWithAuthorMatchesOnlyItself() = withRepo { repo ->
        val states = repo.searchExact("同名书", "作者小明").toList()
        for (state in states) {
            val hits = state.groups.flatMap { it.hits }
            assertTrue(hits.all { path(it.bookUrl) in setOf("/p-full", "/p-labeled") && it.author == "作者小明" }, "$hits")
        }
        val group = states.last().groups.single()
        assertEquals("作者小明", group.author)
        assertEquals(onlineBookKey("同名书", "作者小明"), group.bookKey)
        assertTrue(onlineBookKey("同名书", "作者小明") != onlineBookKey("同名书", "小明"))
        assertEquals(setOf("/p-full", "/p-labeled"), group.hits.map { path(it.bookUrl) }.toSet())

        val short = repo.searchExact("同名书", "小明").last().groups.single()
        assertEquals(setOf("/p-short", "/p-short-b"), short.hits.map { path(it.bookUrl) }.toSet())
        assertTrue(short.hits.all { it.author == "小明" })
    }

    @Test
    fun penNameMatchDoesNotReuseAnotherAuthorsShelfBook() = withRepo { repo ->
        books.rows += BookEntity(
            id = "shelf-xm", bookKey = onlineBookKey("同名书", "小明"), title = "同名书", author = "小明",
            sourceType = SourceType.BOOK_SOURCE, totalChapters = 1, tocRegex = null, readStatus = ReadStatus.READING,
            groupId = null, isPinned = false, pinnedAt = null, lastReadAt = null, addedAt = 0, updatedAt = 0, isDeleted = false,
        )
        assertEquals(null, repo.searchExact("同名书", "作者小明").last().groups.single().shelfBookId)
        assertEquals("shelf-xm", repo.searchExact("同名书", "小明").last().groups.single().shelfBookId)
    }

    @Test
    fun everyStateKeepsOnlyExactTitleAndAuthorHits() = withRepo { repo ->
        val states = repo.searchExact(" 小师妹 ", "纪婴").toList()
        for (state in states) {
            assertTrue(state.groups.size <= 1)
            val hits = state.groups.flatMap { it.hits }
            assertTrue(hits.all { path(it.bookUrl) in goodUrls && it.name == "小师妹" && it.author == "纪婴" }, "$hits")
        }
        val final = states.last()
        assertTrue(final.finished)
        assertEquals(3, final.totalSources) // disabled source d is not searched
        assertEquals(1, final.failedSources)
        val group = final.groups.single()
        assertEquals(onlineBookKey("小师妹", "纪婴"), group.bookKey)
        assertEquals(
            listOf("a" to "/a-ok", "b" to "/b-ok", "b" to "/b-colon"),
            group.hits.map { it.sourceId to path(it.bookUrl) },
        )
        // The correct source arrives in an intermediate state before the slow one finishes.
        assertTrue(states.any { !it.finished && it.groups.singleOrNull()?.hits?.size == 1 })
    }

    @Test
    fun ordinarySearchStillMergesLooseAuthors() = withRepo { repo ->
        val group = repo.search("小师妹").last().groups.first()
        assertEquals("小师妹", group.name)
        val urls = group.hits.map { path(it.bookUrl) }
        assertTrue(urls.containsAll(listOf("/a-ok", "/b-ok", "/a-prefix", "/a-blank", "/a-trunc")), "$urls")
    }

    @Test
    fun ordinarySearchKeepsLooseAuthorPrefixStripping() = withRepo { repo ->
        // Ordinary cleaning still strips a bare "作者" prefix, so "作者小明" folds into "小明".
        val group = repo.search("同名书").last().groups.first()
        assertEquals("小明", group.author)
        assertEquals(setOf("/p-full", "/p-short", "/p-short-b"), group.hits.map { path(it.bookUrl) }.toSet())
    }

    @Test
    fun unusableTargetEndsWithoutRequests() = withRepo { repo ->
        for ((title, author) in listOf("小师妹" to "纪婴…", "小师妹" to "", "小师妹" to "未知作者", " " to "纪婴")) {
            val states = repo.searchExact(title, author).toList()
            val only = states.single()
            assertTrue(only.finished && only.groups.isEmpty())
            assertEquals(3, only.totalSources)
            assertEquals(only.totalSources, only.doneSources)
        }
        assertEquals(0, requests.get())
    }

    @Test
    fun shelvedBookIsReusedNotAddedAgain() = withRepo { repo ->
        val key = onlineBookKey("小师妹", "纪婴")
        books.rows += BookEntity(
            id = "shelf-1", bookKey = key, title = "小师妹", author = "纪婴", sourceType = SourceType.BOOK_SOURCE,
            totalChapters = 1, tocRegex = null, readStatus = ReadStatus.READING, groupId = null, isPinned = false,
            pinnedAt = null, lastReadAt = null, addedAt = 0, updatedAt = 0, isDeleted = false,
        )
        val group = repo.searchExact("小师妹", "纪婴").last().groups.single()
        assertEquals("shelf-1", group.shelfBookId)
        val before = requests.get()
        assertEquals("shelf-1", repo.addToShelf(group.hits.last()))
        assertEquals(before, requests.get())
        assertEquals(1, books.rows.size)
    }

    // ---- Reader source switch: exact search -> addToShelf -> findSources -> changeSource ----

    private fun cacheFile(id: String, i: Int) = java.io.File(dir, "online/$id/$i.txt")

    private suspend fun shelve(repo: OnlineBookRepository, title: String, author: String, bookPath: String): String {
        val hit = repo.searchExact(title, author).last().groups.single().hits.first { path(it.bookUrl) == bookPath }
        return repo.addToShelf(hit)
    }

    /** Every emitted frame: each hit has the stored author and lands in the stored bookKey's group. */
    private suspend fun findAll(repo: OnlineBookRepository, id: String, allowed: Set<String>) =
        repo.findSources(id).toList().onEach { state ->
            val book = books.rows.single { it.id == id }
            assertTrue(state.groups.all { it.bookKey == book.bookKey && it.author == book.author }, "${state.groups}")
            val hits = state.groups.flatMap { it.hits }
            assertTrue(hits.all { path(it.bookUrl) in allowed && it.author == book.author }, "$hits")
        }

    @Test
    fun penNameBookSwitchesSourceAcrossTheWholeChain() = withRepo { repo ->
        val id = shelve(repo, "同名书", "作者小明", "/p-full")
        val before = books.rows.single()
        assertEquals("作者小明", before.author)
        assertEquals(onlineBookKey("同名书", "作者小明"), before.bookKey)
        assertEquals(2, chapters.rows.size)
        repo.chapterText(id, 0)
        assertTrue(cacheFile(id, 0).exists())

        val states = findAll(repo, id, setOf("/p-full", "/p-labeled"))
        assertTrue(states.last().finished)
        val target = states.last().groups.single().hits.single { it.sourceId == "b" }
        assertEquals("作者小明", target.author) // "作者：作者小明" lost only its label

        repo.changeSource(id, target)

        assertEquals("b", repo.currentSourceId(id))
        assertEquals("/p-labeled", path(online.rows.getValue(id).bookUrl))
        assertEquals(3, chapters.rows.size)
        assertTrue(chapters.rows.none { it.isCached })
        assertFalse(cacheFile(id, 0).exists())
        val after = books.rows.single()
        assertEquals(listOf(before.id, before.bookKey, before.title, before.author), listOf(after.id, after.bookKey, after.title, after.author))
        assertEquals(3, after.totalChapters)
    }

    @Test
    fun shortAuthorBookNeverSeesThePenNameBookAndRejectsIt() = withRepo { repo ->
        val id = shelve(repo, "同名书", "小明", "/p-short")
        assertEquals(onlineBookKey("同名书", "小明"), books.rows.single().bookKey)
        repo.chapterText(id, 0)

        val final = findAll(repo, id, setOf("/p-short", "/p-short-b")).last()
        assertEquals(setOf("/p-short", "/p-short-b"), final.groups.single().hits.map { path(it.bookUrl) }.toSet())

        // Wrong author or title passed straight in: rejected before any request, nothing changes.
        val wrongAuthor = repo.searchExact("同名书", "作者小明").last().groups.single().hits.first()
        val wrongTitle = final.groups.single().hits.last().copy(name = "同名书番外")
        val requestsBefore = requests.get()
        for (hit in listOf(wrongAuthor, wrongTitle)) {
            val error = assertFailsWith<SourceException> { repo.changeSource(id, hit) }
            assertEquals("书名或作者不一致", error.message)
        }
        assertEquals(requestsBefore, requests.get())
        assertEquals("a", repo.currentSourceId(id))
        assertEquals(2, chapters.rows.size)
        assertTrue(cacheFile(id, 0).exists())
        assertEquals(1, books.rows.size)
    }

    @Test
    fun brokenTocOnTheNewSourceKeepsTheBookReadable() = withRepo { repo ->
        val id = shelve(repo, "同名书", "作者小明", "/p-full")
        repo.chapterText(id, 0)
        val target = repo.findSources(id).last().groups.single().hits.single { it.sourceId == "b" }
        tocBroken = true
        assertFailsWith<SourceException> { repo.changeSource(id, target) }
        assertEquals("a", repo.currentSourceId(id))
        assertEquals(2, chapters.rows.size)
        assertTrue(cacheFile(id, 0).exists())
        assertTrue(repo.chapterText(id, 0).startsWith("正文"))
    }

    @Test
    fun exactAuthorBookFindsOnlyExplicitMatchesWithoutLooseFallback() = withRepo { repo ->
        val id = shelve(repo, "小师妹", "纪婴", "/a-ok")
        val final = findAll(repo, id, goodUrls).last()
        assertTrue(final.finished)
        assertEquals(goodUrls, final.groups.single().hits.map { path(it.bookUrl) }.toSet())
    }

    @Test
    fun legacyBlankAuthorRecordKeepsOnlyUnsignedCandidates() = withRepo { repo ->
        books.rows += BookEntity(
            id = "old", bookKey = onlineBookKey("小师妹", ""), title = "小师妹", author = "",
            sourceType = SourceType.BOOK_SOURCE, totalChapters = 1, tocRegex = null, readStatus = ReadStatus.READING,
            groupId = null, isPinned = false, pinnedAt = null, lastReadAt = null, addedAt = 0, updatedAt = 0, isDeleted = false,
        )
        val final = findAll(repo, "old", setOf("/a-unknown", "/a-blank")).last()
        assertEquals(setOf("/a-unknown", "/a-blank"), final.groups.single().hits.map { path(it.bookUrl) }.toSet())
    }

    @Test
    fun recordWhoseIdentityCannotBeRebuiltGetsNoCandidatesAndNoSearch() = withRepo { repo ->
        books.rows += BookEntity(
            id = "odd", bookKey = onlineBookKey("小师妹", "别人"), title = "小师妹", author = "纪婴",
            sourceType = SourceType.BOOK_SOURCE, totalChapters = 1, tocRegex = null, readStatus = ReadStatus.READING,
            groupId = null, isPinned = false, pinnedAt = null, lastReadAt = null, addedAt = 0, updatedAt = 0, isDeleted = false,
        )
        val only = repo.findSources("odd").toList().single()
        assertTrue(only.finished && only.groups.isEmpty())
        assertEquals(0, requests.get())
    }

    private class FakeSources(private val rows: List<BookSourceEntity>) : BookSourceDao {
        override fun observeActive(): Flow<List<BookSourceEntity>> = MutableStateFlow(rows)
        override suspend fun getById(id: String) = rows.firstOrNull { it.id == id }
        override suspend fun getAllIncludingDeleted() = TODO()
        override suspend fun activeIdsBySubscription(subscriptionId: String) = TODO()
        override fun observeCountsBySubscription(): Flow<List<SubscriptionSourceCount>> = emptyFlow()
        override suspend fun upsertAll(entities: List<BookSourceEntity>) = TODO()
        override suspend fun setEnabled(ids: List<String>, enabled: Boolean, now: Long) = TODO()
        override suspend fun softDelete(ids: List<String>, now: Long) = TODO()
        override suspend fun detachSubscription(subscriptionId: String) = TODO()
        override suspend fun softDeleteBySubscription(subscriptionId: String, now: Long) = TODO()
    }
}
