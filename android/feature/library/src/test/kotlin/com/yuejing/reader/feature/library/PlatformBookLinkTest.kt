package com.yuejing.reader.feature.library

import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlatformBookLinkTest {
    private fun book(url: String, platform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN) = RankedBook(
        id = "42", title = "title", author = "author", category = "", intro = "", cover = "", status = "",
        rank = 1, platform = platform, url = url,
    )

    @Test fun `only secure platform-owned links can be opened`() {
        assertEquals("https://www.qidian.com/book/42/", book("https://www.qidian.com/book/42/").safePlatformUrl())
        assertEquals("https://www.jjwxc.net/onebook.php?novelid=42", book(
            "https://www.jjwxc.net/onebook.php?novelid=42", DiscoveryPlatform.JJWXC,
        ).safePlatformUrl())
        assertNull(book("http://www.qidian.com/book/42/").safePlatformUrl())
        assertNull(book("https://qidian.com.example.evil/book/42/").safePlatformUrl())
        assertNull(book("https://evil.example/redirect?q=https://qidian.com").safePlatformUrl())
        assertNull(book("https://u:p@qidian.com/book/42/").safePlatformUrl())
    }

    @Test fun platformReadLabelsMatchBothPlatformLinks() {
        val qidian = book("").copy(title = "玄鉴仙族")
        val jinjiang = book("", DiscoveryPlatform.JJWXC)
        assertEquals(R.string.discovery_read_on_qidian, qidian.platformReadLabel())
        assertEquals("https://www.qidian.com/book/42/", qidian.safePlatformUrl())
        assertEquals(R.string.discovery_read_on_jjwxc, jinjiang.platformReadLabel())
        assertEquals("https://www.jjwxc.net/onebook.php?novelid=42", jinjiang.safePlatformUrl())
        assertNull(qidian.copy(url = jinjiang.resolvedUrl).safePlatformUrl())
        assertNull(jinjiang.copy(url = qidian.resolvedUrl).safePlatformUrl())
    }

    @Test fun relatedBooksPreferCategoryAndKeepOnlyFourUniqueOtherBooks() {
        val current = book("").copy(category = "仙侠")
        val other = book("").copy(id = "90")
        val same = current.copy(id = "10")
        val pool = listOf(current, other, same, same, same.copy(platform = DiscoveryPlatform.JJWXC, id = "12"),
            other.copy(id = "91"), other.copy(id = "92"), other.copy(id = "93"))
        assertEquals(listOf("10", "90", "91", "92"), relatedBoardBooks(current, pool).map { it.id })
        assertEquals(emptyList<RankedBook>(), relatedBoardBooks(current, listOf(current)))
    }
}
