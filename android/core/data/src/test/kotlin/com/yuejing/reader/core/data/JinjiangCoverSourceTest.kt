package com.yuejing.reader.core.data

import org.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JinjiangCoverSourceTest {
    @Test
    fun parsesOfficialBookLinksAndRejectsChaptersAndLookalikeHosts() {
        assertEquals("3200611", parseJinjiangBookId("https://www.jjwxc.net/onebook.php?novelid=3200611"))
        assertEquals("3200611", parseJinjiangBookId("https://wap.jjwxc.net/book2/3200611/"))
        assertNull(parseJinjiangBookId("https://www.jjwxc.net/onebook.php?novelid=3200611&chapterid=2"))
        assertNull(parseJinjiangBookId("https://jjwxc.net.example.org/book2/3200611"))
    }

    @Test
    fun readsHighlightedSearchRowsAndIgnoresRecommendationsForEmptyResults() {
        val search = parseSearch(
            """
            <li><a href="/book2/2771073"><span>默</span><span>读</span></a>
                - <a href="/wapauthor/145956">priest</a></li>
            <li><a href="/book2/7147562"><span>默</span><span>读</span></a>
                - <a href="/wapauthor/4803975">珍兮</a></li>
            <li class="pagination"><a href="/search/index/page/2">下一页</a></li>
            """,
        )
        assertEquals(
            listOf(CoverBookMatch("2771073", "默读", "priest"), CoverBookMatch("7147562", "默读", "珍兮")),
            jinjiangSearchBooks(search),
        )
        assertEquals(emptyList(), jinjiangSearchBooks(parseSearch("暂无搜索结果，为你推荐其他内容<li><a href='/book2/7'>推荐</a></li>")))
    }

    @Test
    fun extractsWorkImageAndFallsBackToOfficialStaticHost() {
        val page = Jsoup.parse(
            """
            <img src="//static.jjwxc.net/logo.png">
            <img itemprop="image" src="//example.com/my-cover.jpg"
                 _src="//i9-static.jjwxc.net/novelimage.php?novelid=3200611">
            """,
            "https://www.jjwxc.net/onebook.php?novelid=3200611",
        )
        assertEquals(
            "https://i9-static.jjwxc.net/novelimage.php?novelid=3200611",
            jinjiangCoverUrl(page).toString(),
        )
    }

    private fun parseSearch(rows: String) = Jsoup.parse(
        """<div class="b module"><h2 class="big o">搜索结果</h2><ul>$rows</ul></div>""",
        "https://wap.jjwxc.net/search",
    )
}
