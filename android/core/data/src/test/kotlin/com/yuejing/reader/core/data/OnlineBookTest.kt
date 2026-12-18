package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookIdKey
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.BookSourceEntity
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.ChapterEntity
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.OnlineBookEntity
import com.yuejing.reader.core.database.SubscriptionSourceCount
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.source.SourceException
import com.yuejing.reader.core.source.TocChapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun hit(source: String, name: String, author: String = "作", cover: String? = null, bookUrl: String = "u") =
    OnlineSearchHit(source, source, bookUrl, name, author, cover, null, null, null)

class SerialUnreadTest {
    @Test
    fun onlyOngoingBooksShowUnopenedChapters() {
        assertEquals(69, serialUnreadCount("连载中", 100, 30, false))
        assertEquals(100, serialUnreadCount("连载", 100, null, false))
        assertNull(serialUnreadCount("完结", 100, 30, false))
        assertNull(serialUnreadCount(null, 100, 30, false))
        assertNull(serialUnreadCount("连载", 100, 99, false))
        assertNull(serialUnreadCount("连载", 100, 30, true))
    }
}

class OnlineGroupingTest {
    @Test
    fun bookKeyIgnoresSurroundingWhitespace() {
        assertEquals(onlineBookKey("斗罗大陆", "唐家三少"), onlineBookKey("  斗罗大陆\n", " 唐家三少 "))
        assertNotEquals(onlineBookKey("斗罗大陆", "唐家三少"), onlineBookKey("斗罗大陆", "其他"))
        assertTrue(onlineBookKey("a", "b").matches(Regex("online:[0-9a-f]{64}")))
    }

    @Test
    fun sameNameAndAuthorMergeAndExactTitleSortsFirst() {
        val arrived = listOf(
            ArrivedHit(1, 0, hit("s1", "斗罗大陆二")),
            ArrivedHit(2, 1, hit("s2", "斗罗大陆", cover = "c2")),
            ArrivedHit(0, 2, hit("s0", " 斗罗大陆 ")),
            ArrivedHit(1, 3, hit("s1", "斗罗大陆二", bookUrl = "u2")),
            ArrivedHit(2, 4, hit("s2", "斗罗大陆二")),
            ArrivedHit(0, 5, hit("s0", "2024年第21期")),
            ArrivedHit(1, 6, hit("s1", "2024年第21期")),
        )
        val groups = groupHits("斗罗大陆", arrived, mapOf(onlineBookKey("斗罗大陆", "作") to "shelf-1"))
        // Unrelated listings are dropped even when several sources return them.
        assertEquals(listOf("斗罗大陆", "斗罗大陆二"), groups.map { it.name })
        // Exact title first although the other group has more hits.
        assertEquals(listOf("s0", "s2"), groups[0].hits.map { it.sourceId })
        assertEquals("c2", groups[0].coverUrl)
        assertEquals("shelf-1", groups[0].shelfBookId)
        assertNull(groups[1].shelfBookId)
        assertEquals(3, groups[1].hits.size)
    }

    @Test
    fun authorLabelIsStripped() {
        assertEquals("辰东", cleanAuthor(" 作者：辰东 "))
        assertEquals("辰东", cleanAuthor("作者:辰东"))
        assertEquals("辰东", cleanAuthor("辰东"))
        assertEquals("辰东", cleanAuthor("<b>辰东</b>"))
        assertEquals("", cleanAuthor("<JX_TEXT el_same_tag_index=\"1\" el_sa"))
        assertEquals("季越人", cleanAuthor("季越人…"))
        assertEquals("", cleanAuthor("未知作者"))
    }

    @Test
    fun looseAuthorsMergeIntoMainGroupOfSameTitle() {
        val arrived = listOf(
            ArrivedHit(0, 0, hit("a", "玄鉴仙族", author = "季越人")),
            ArrivedHit(1, 1, hit("b", "玄鉴仙族", author = "季越人")),
            ArrivedHit(2, 2, hit("c", "玄鉴仙族", author = "")),
            ArrivedHit(3, 3, hit("d", "玄鉴仙族", author = "季越人 著")),
            ArrivedHit(4, 4, hit("e", "玄鉴仙族", author = "陆仙天")),
            ArrivedHit(5, 5, hit("f", "玄鉴仙族外传", author = "")),
        )
        val groups = groupHits("玄鉴仙族", arrived, emptyMap())
        assertEquals(listOf("季越人", "陆仙天", ""), groups.map { it.author })
        assertEquals(listOf("a", "b", "c", "d"), groups[0].hits.map { it.sourceId })
        // Merged hits carry the group author, so adding any of them yields the group's bookKey.
        assertTrue(groups[0].hits.all { onlineBookKey(it.name, it.author) == groups[0].bookKey })
    }

    @Test
    fun moreHitsThenFirstArrivalOrder() {
        val arrived = listOf(
            ArrivedHit(0, 0, hit("a", "甲x")),
            ArrivedHit(0, 1, hit("a", "乙x")),
            ArrivedHit(1, 2, hit("b", "乙x")),
            ArrivedHit(0, 3, hit("a", "丙x")),
        )
        assertEquals(listOf("乙x", "甲x", "丙x"), groupHits("x", arrived, emptyMap()).map { it.name })
    }

    @Test
    fun deduplicatesHitsBySourceIdAndBookUrlKeepingPriority() {
        val arrived = listOf(
            ArrivedHit(0, 0, hit("A", "诡秘之主", author = "乌贼", cover = "first", bookUrl = "1")),
            ArrivedHit(0, 1, hit("A", "诡秘之主", author = "乌贼", cover = "dup", bookUrl = "1")),
            ArrivedHit(0, 2, hit("A", "诡秘之主", author = "乌贼", cover = "second", bookUrl = "2")),
            ArrivedHit(1, 3, hit("B", "诡秘之主", author = "乌贼", cover = "other", bookUrl = "1")),
        )
        val groups = groupHits("诡秘之主", arrived, emptyMap())
        assertEquals(1, groups.size)
        val hits = groups[0].hits
        assertEquals(3, hits.size)
        assertEquals(listOf("A" to "1", "A" to "2", "B" to "1"), hits.map { it.sourceId to it.bookUrl })
        assertEquals("first", hits[0].coverUrl)
    }

    @Test
    fun volumeRowsBecomeVolumeTitleOfFollowingChapters() {
        val toc = listOf(
            TocChapter("卷一", "v1", true), TocChapter("一", "c1", false), TocChapter("二", "c2", false),
            TocChapter("卷二", "v2", true), TocChapter("三", "c3", false),
        )
        val chapters = buildOnlineChapters("b", toc) { it == 1 }
        assertEquals(listOf("一", "二", "三"), chapters.map { it.title })
        assertEquals(listOf(0, 1, 2), chapters.map { it.chapterIndex })
        assertEquals(listOf("卷一", "卷一", "卷二"), chapters.map { it.volumeTitle })
        assertEquals(listOf("c1", "c2", "c3"), chapters.map { it.sourceUrl })
        assertEquals(listOf(false, true, false), chapters.map { it.isCached })
    }
}

class OnlineBookRepositoryTest {
    private val books = FakeBookDao()
    private val chapters = FakeChapterDao()
    private val online = FakeOnlineBookDao()
    private val sources = FakeSourceDao()
    private val requests = AtomicInteger()
    private lateinit var dir: File

    private fun withRepo(test: suspend (OnlineBookRepository, String) -> Unit) {
        dir = Files.createTempDirectory("online-test").toFile()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests.incrementAndGet()
                    val path = request.path.orEmpty()
                    val body = when {
                        path.startsWith("/search") ->
                            """<div class="r"><a href="/book">斗罗</a><span class="au">三少</span></div>"""
                        path == "/book" -> """<article><h1>斗罗</h1><span class="au">三少</span><a href="/toc">目录</a></article>"""
                        path == "/toc" -> """
                            <div class="c"><a href="/v" data-v="true">卷一</a></div>
                            <div class="c"><a href="/c0">第一章</a></div>
                            <div class="c"><a href="/c1">第二章</a></div>"""
                        path == "/c0" -> """<div class="body"><p>第一章正文</p></div>"""
                        path == "/c1" -> """<div class="body"><p>   </p></div>"""
                        else -> "<p>?</p>"
                    }
                    return MockResponse().setBody(body)
                }
            }
            server.start()
            val root = server.url("/").toString()
            sources.rows += BookSourceEntity(
                id = "s1", name = "测试源", url = root, group = null, enabled = true,
                rawLegadoJson = """{"bookSourceUrl":"$root","bookSourceName":"测试源","searchUrl":"search?q={{key}}",
                    "ruleSearch":{"bookList":"@css:.r","name":"tag.a@text","author":"class.au@text","bookUrl":"tag.a@href"},
                    "ruleBookInfo":{"init":"@css:article","name":"tag.h1@text","author":"class.au@text","tocUrl":"tag.a@href"},
                    "ruleToc":{"chapterList":"class.c","chapterName":"tag.a@text","chapterUrl":"tag.a@href","isVolume":"tag.a@data-v"},
                    "ruleContent":{"content":"@css:div.body@html"}}""",
                weight = 0, subscriptionId = null, updatedAt = 0, isDeleted = false, supported = true, hasJs = false,
            )
            val repo = OnlineBookRepository(
                filesDir = dir, bookDao = books, chapterDao = chapters, onlineBookDao = online, sourceDao = sources,
                client = OkHttpClient(), inTransaction = { it() },
                scope = CoroutineScope(Dispatchers.IO),
            )
            try {
                runBlocking { test(repo, root) }
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun searchAddReadFirstChapterEndToEnd() = withRepo { repo, _ ->
        val final = repo.search("斗罗").last()
        assertTrue(final.finished)
        assertEquals(1, final.doneSources)
        assertEquals(0, final.failedSources)
        val group = final.groups.single()
        assertEquals("斗罗", group.name)
        assertNull(group.shelfBookId)

        val id = repo.addToShelf(group.hits.single())
        val book = books.rows.single()
        assertEquals(onlineBookKey("斗罗", "三少"), book.bookKey)
        assertEquals(id, book.id)
        assertEquals(listOf("第一章", "第二章"), chapters.rows.map { it.title })
        assertEquals(listOf("卷一", "卷一"), chapters.rows.map { it.volumeTitle })
        assertEquals(2, book.totalChapters)

        assertEquals("第一章正文", repo.chapterText(id, 0))
        assertTrue(File(dir, "online/$id/0.txt").exists())
        assertTrue(chapters.rows[0].isCached)
        assertEquals(setOf(0), repo.cachedChapterIndices(id))
        assertEquals(id, repo.search("斗罗").last().groups.single().shelfBookId)
    }

    @Test
    fun cachedChapterNeedsNoNetworkAndBlankContentIsNotCached() = withRepo { repo, _ ->
        val id = repo.addToShelf(hit("s1", "斗罗", "三少", bookUrl = "/book"))
        repo.chapterText(id, 0)
        val before = requests.get()
        val saved = sources.rows.toList()
        sources.rows.clear() // source gone: cached text must still be readable
        assertEquals("第一章正文", repo.chapterText(id, 0))
        assertEquals(before, requests.get())

        sources.rows += saved
        val error = assertFailsWith<SourceException> { repo.chapterText(id, 1) }
        assertEquals("正文为空", error.message)
        assertFalse(File(dir, "online/$id/1.txt").exists())
        assertFalse(chapters.rows[1].isCached)

        sources.rows.clear()
        val gone = assertFailsWith<SourceException> { repo.chapterText(id, 1) }
        assertEquals("书源已被删除或停用", gone.message)
    }

    @Test
    fun addToShelfReusesLiveBookAndRestoresSoftDeletedOne() = withRepo { repo, _ ->
        val hit = hit("s1", " 斗罗 ", "三少", bookUrl = "/book")
        val id = repo.addToShelf(hit)
        val requestsAfterFirst = requests.get()
        assertEquals(id, repo.addToShelf(hit))
        assertEquals(requestsAfterFirst, requests.get())
        assertEquals(1, books.rows.size)

        books.rows[0] = books.rows[0].copy(isDeleted = true)
        assertEquals(id, repo.addToShelf(hit))
        assertEquals(1, books.rows.size)
        assertFalse(books.rows[0].isDeleted)
        assertEquals(2, chapters.rows.size)
    }

    private inner class FakeSourceDao : BookSourceDao {
        val rows = mutableListOf<BookSourceEntity>()
        override fun observeActive(): Flow<List<BookSourceEntity>> = MutableStateFlow(rows.toList())
        override suspend fun getById(id: String) = rows.firstOrNull { it.id == id && !it.isDeleted }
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

internal class FakeBookDao : BookDao {
    val metadata = mutableMapOf<String, com.yuejing.reader.core.database.BookMetadataEntity>()
    override suspend fun saveMetadata(metadata: com.yuejing.reader.core.database.BookMetadataEntity) {
        this.metadata[metadata.bookId] = metadata
    }
    override fun observeDetailRow(id: String) = kotlinx.coroutines.flow.flowOf(
        rows.firstOrNull { it.id == id && !it.isDeleted }?.let {
            com.yuejing.reader.core.database.BookDetailRow(it, metadata[id], null, null)
        },
    )
    override fun observeMetadataKeys() = kotlinx.coroutines.flow.flowOf(metadata.values.map {
        com.yuejing.reader.core.database.BookMetadataKey(it.bookId, it.platform, it.platformBookId, it.provider)
    })
    override fun observePlatformIds() = kotlinx.coroutines.flow.flowOf(metadata.values.toList())
    override suspend fun clearMetadata(id: String) { metadata.remove(id) }
    val rows = mutableListOf<BookEntity>()
    override suspend fun insert(entity: BookEntity) { rows += entity }
    override suspend fun update(entity: BookEntity) { rows[rows.indexOfFirst { it.id == entity.id }] = entity }
    override suspend fun getById(id: String) = rows.firstOrNull { it.id == id }
    override suspend fun getByBookKey(bookKey: String) = rows.firstOrNull { it.bookKey == bookKey }
    override suspend fun getActiveOnlineKeys() = rows.filter { !it.isDeleted && it.bookKey.startsWith("online:") }.map { BookIdKey(it.id, it.bookKey) }
    override suspend fun updateAll(entities: List<BookEntity>) = TODO()
    override suspend fun getByIds(ids: List<String>) = TODO()
    override fun observeBookshelf(): Flow<List<BookEntity>> = TODO()
    override suspend fun getActiveByGroupIds(groupIds: List<String>) = TODO()
    override suspend fun getAll() = TODO()
    override suspend fun upsertAll(entities: List<BookEntity>) = TODO()
}

internal class FakeChapterDao : ChapterDao {
    val rows = mutableListOf<ChapterEntity>()
    override suspend fun insertAll(entities: List<ChapterEntity>) { rows += entities }
    override suspend fun deleteByBookId(bookId: String) { rows.removeAll { it.bookId == bookId } }
    override suspend fun getByIndex(bookId: String, chapterIndex: Int) =
        rows.firstOrNull { it.bookId == bookId && it.chapterIndex == chapterIndex }
    override suspend fun markCached(bookId: String, chapterIndex: Int) {
        val i = rows.indexOfFirst { it.bookId == bookId && it.chapterIndex == chapterIndex }
        rows[i] = rows[i].copy(isCached = true)
    }
    override suspend fun getByBookId(bookId: String) = rows.filter { it.bookId == bookId }.sortedBy { it.chapterIndex }
    override suspend fun getByIndexRange(bookId: String, startIndex: Int, endIndex: Int) =
        getByBookId(bookId).filter { it.chapterIndex in startIndex..endIndex }
    override suspend fun countByBookId(bookId: String) = rows.count { it.bookId == bookId }
    override suspend fun getLastByBookId(bookId: String) = getByBookId(bookId).lastOrNull()
    override suspend fun insert(entity: ChapterEntity): Long = TODO()
    override suspend fun update(entity: ChapterEntity) = TODO()
    override suspend fun getById(id: Long) = TODO()
    override fun observeByBookId(bookId: String): Flow<List<ChapterEntity>> = TODO()
}

internal class FakeOnlineBookDao : OnlineBookDao {
    val rows = mutableMapOf<String, OnlineBookEntity>()
    override suspend fun upsert(entity: OnlineBookEntity) { rows[entity.bookId] = entity }
    override suspend fun getByBookId(bookId: String) = rows[bookId]
    override fun observeAll(): Flow<List<OnlineBookEntity>> = MutableStateFlow(rows.values.toList())
    override suspend fun setCoverPath(bookId: String, coverPath: String?) {
        rows[bookId]?.let { rows[bookId] = it.copy(coverPath = coverPath) }
    }
    override suspend fun deleteByBookId(bookId: String) { rows.remove(bookId) }
}

class ProgressAlignTest {
    private val chapters = listOf(
        com.yuejing.reader.core.model.Chapter(0, "甲", null),
        com.yuejing.reader.core.model.Chapter(1, "乙", null),
        com.yuejing.reader.core.model.Chapter(2, "丙", null),
    )

    private fun progress(index: Int, title: String) = com.yuejing.reader.core.model.ReadingProgress(
        "k", index, 5, null, title, 0.5f, "d", 0,
    )

    @Test
    fun followsTitleWhenIndexMovedAndKeepsIndexWhenTitleMissing() {
        assertEquals(2, progress(0, "丙").alignedTo(chapters).chapterIndex)
        assertEquals(1, progress(1, "乙").alignedTo(chapters).chapterIndex)
        assertEquals(7, progress(7, "无").alignedTo(chapters).chapterIndex)
    }
}
