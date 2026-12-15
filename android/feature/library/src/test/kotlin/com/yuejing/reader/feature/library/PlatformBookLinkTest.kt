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
}
