package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookMetadataEntity
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import com.yuejing.reader.core.model.DiscoveryPlatform
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookMetadataTest {
    @Test fun platformDoesNotDefaultToAnotherSource() {
        assertNull(DiscoveryPlatform.fromId("fanqie"))
        val extra = BookMetadataEntity("id", "fanqie", "1", "简介", null, null, 1)
        assertEquals("fanqie", detailFields(null, null, extra).platform)
        assertEquals(2, DiscoveryPlatform.entries.size)
    }

    private fun page(name: String) = Jsoup.parse(checkNotNull(javaClass.getResource("/metadata/$name.html")).readText())

    @Test
    fun jinjiangFieldsAndIdentity() {
        val result = jinjiangMetadata(page("jinjiang"))
        assertEquals(MetadataPage("远山", "甲", "第一段\n第二段", "原创-幻想", "完结"), result)
        assertTrue(result.matches("《远 山》", "作者：甲 著"))
        assertFalse(result.matches("远山传", "甲"))
        assertFalse(result.matches("远山", "乙"))
        assertFalse(result.matches("远山", "甲乙"))
    }

    @Test
    fun currentBookOnlyEvenWithRecommendationsFirst() {
        val doc = page("mobile")
        assertEquals(MetadataPage("远山", "甲", "第一段\n第二段", "幻想", "连载"), qidianMetadata(doc, "12345"))
        assertEquals("第一段…", qidianMetadata(doc, "12346").intro)
        doc.select("script").first()!!.html("bad json")
        assertEquals("第一段…", qidianMetadata(doc, "12345").intro)
    }

    @Test
    fun missingIntroKeepsOtherFieldsAndMissingIdentityFailsClosed() {
        val jj = page("jinjiang")
        jj.select("[itemprop=description]").remove()
        assertNull(jinjiangMetadata(jj).intro)
        assertEquals("完结", jinjiangMetadata(jj).status)
        jj.select("h1").remove()
        assertFalse(jinjiangMetadata(jj).matches("远山", "甲"))
        val mobile = page("mobile")
        mobile.select("script, meta[property=og:description]").remove()
        assertNull(qidianMetadata(mobile, "12345").intro)
        mobile.select("meta[property=og:novel:author]").remove()
        assertFalse(qidianMetadata(mobile, "12345").matches("远山", "甲"))
    }

    @Test
    fun unknownAuthorRequiresUniqueCombinedResult() = runBlocking {
        assertNull(metadataMatch("未知", { listOf("12345") }, { listOf("12345") }))
        assertNull(metadataMatch("", { emptyList() }, { listOf("12345", "12346") }))
        assertEquals(BookReference(DiscoveryPlatform.JJWXC, "12345"),
            metadataMatch("甲", { listOf("12345") }, { error("unnecessary search") }))
        assertEquals(BookReference(DiscoveryPlatform.QIDIAN, "12345"),
            metadataMatch("", { emptyList() }, { listOf("12345") }))
        assertFailsWith<IOException> { metadataMatch("", { listOf("12345") }, { throw IOException() }) }
        Unit
    }

    @Test
    fun outageDoesNotEstablishUniquenessForUnknownAuthor() = runBlocking {
        assertEquals(BookReference(DiscoveryPlatform.QIDIAN, "12345"),
            metadataMatch("甲", { throw IOException() }, { listOf("12345") }))
        assertFailsWith<IOException> { metadataMatch("佚名", { throw IOException() }, { listOf("12345") }) }
        assertFailsWith<IOException> { metadataMatch("甲", { throw IOException() }, { emptyList() }) }
        Unit
    }

    @Test
    fun onlyUsesMissingFieldsAndCreditsOnlyVisibleMetadata() {
        val extra = BookMetadataEntity("id", "jjwxc", "12345", "补充", "幻想", "完结", 1)
        assertEquals(DetailFields("原简介", "都市", "完结", "jjwxc"),
            detailFields("原简介", "都市 23:01", extra))
        assertEquals(DetailFields("原简介", "都市", "连载", null), detailFields("原简介", "都市、连载", extra))
        assertEquals(DetailFields("补充", "幻想", "连载", "jjwxc"), detailFields(" ", "连载", extra))
        assertEquals(DetailFields(null, null, null, null), detailFields(null, null, null))
    }

    private inline fun <reified T> emptyDao(): T = Proxy.newProxyInstance(
        T::class.java.classLoader, arrayOf(T::class.java),
    ) { _, method, _ ->
        check(method.name in setOf("getByBookId", "getByBookKey"))
        null
    } as T

    @Test
    fun openEpubDetailUpdatesOnMetadataInsertAndRemoval() = runBlocking {
        val extra = BookMetadataEntity("id", "jjwxc", "12345", "补充", "幻想", "完结", 1)
        val dao = object : BookDao by FakeBookDao() {
            override fun observeMetadata(id: String) = flowOf(null, extra, extra, null)
        }
        dao.insert(BookEntity(
            "id", "key", "远山", "甲", SourceType.LOCAL_EPUB, 0, null, ReadStatus.UNREAD,
            null, false, null, null, 1, 1, false,
        ))
        val repository = BookDetailRepository(dao, emptyDao(), FakeOnlineBookDao(), FakeChapterDao(), emptyDao(), emptyDao())
        val intros = repository.observeDetail("id").map { it?.intro }.toList()
        assertEquals(listOf(null, "补充", null), intros)
    }

    @Test fun discoveryChecksBetweenWebProvidersAndNeedsUniqueUnknownAuthor() = runBlocking {
        val work = InsightBook("fanqie", "番茄", "1", "https://daosearch.io/fanqie/book/1", "远山", "甲")
        val response = InsightResponse(book = work)
        assertEquals(MatchedWork(work), metadataMatch("甲", { emptyList() }, { error("unexpected") }, { response }))
        assertNull(metadataMatch("", { emptyList() }, { listOf("2") }, { response }))
        assertNull(metadataMatch("", { listOf("2") }, { emptyList() }, { response }))
        assertEquals(MatchedWork(work), metadataMatch("", { emptyList() }, { emptyList() }, { response }))
        assertNull(metadataMatch("", { emptyList() }, { listOf("1") }, { InsightResponse(reason = "ambiguous") }))
        assertEquals(BookReference(DiscoveryPlatform.QIDIAN, "1"),
            metadataMatch("甲", { emptyList() }, { listOf("1") }, { throw InsightFailure(429) }))
        assertTrue(completedStatus("幻想、已完本"))
        assertFalse(completedStatus("连载中"))
    }

    @Test fun fanqieCreditAndCoverReachDetail() = runBlocking {
        val dao = FakeBookDao()
        dao.insert(BookEntity("id", "key", "远山", "甲", SourceType.LOCAL_EPUB, 0, null, ReadStatus.UNREAD,
            null, false, null, null, 1, 1, false))
        val extra = BookMetadataEntity("id", "fanqie", "1", "简介", "幻想", "连载", 1, "daosearch",
            "番茄", "https://daosearch.io/fanqie/book/1", "https://example.invalid/1")
        dao.saveMetadata(extra)
        val repository = BookDetailRepository(dao, emptyDao(), FakeOnlineBookDao(), FakeChapterDao(), emptyDao(), emptyDao())
        val detail = checkNotNull(repository.load("id"))
        assertEquals("番茄", detail.metadataName)
        assertEquals("fanqie:1", detail.platformKey)
        assertEquals(extra.creditUrl, detail.metadataUrl)
        assertEquals(extra.coverUrl, detail.coverUrl)
    }
}
