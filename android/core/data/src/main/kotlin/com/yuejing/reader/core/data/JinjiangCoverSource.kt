package com.yuejing.reader.core.data

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal class JinjiangCoverSource @Inject constructor(client: OkHttpClient) {
    private val pageClient = client.newBuilder()
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun search(title: String, author: String): List<String> {
        val wantedTitle = normalizeCoverTitle(title)
        val wantedAuthor = normalizeCoverAuthor(author)
        if (wantedTitle.isBlank()) return emptyList()
        val query = URLEncoder.encode(wantedTitle, "GB18030")
        val matches = linkedSetOf<String>()
        for (pageNumber in 1..MAX_SEARCH_PAGES) {
            val path = if (pageNumber == 1) "search" else "search/index/page/$pageNumber"
            val document = page("https://wap.jjwxc.net/$path?version=1&t=1&kw=$query")
            val books = jinjiangSearchBooks(document)
            for (book in books) {
                if (normalizeCoverTitle(book.title) == wantedTitle &&
                    (wantedAuthor.isEmpty() || normalizeCoverAuthor(book.author).equals(wantedAuthor, ignoreCase = true))
                ) {
                    matches.add(book.id)
                }
            }
            // Search is ordered by relevance. Keep reading adjacent pages while exact titles reach the page boundary.
            val pageCount = document.getElementById("max_page")?.attr("value")?.toIntOrNull() ?: 1
            val exactAtBoundary = books.lastOrNull()?.let { normalizeCoverTitle(it.title) == wantedTitle } == true
            if (matches.size > 1 || pageNumber >= pageCount || !exactAtBoundary) return matches.toList()
            if (pageNumber == MAX_SEARCH_PAGES) throw IOException("Jinjiang exact results exceed lookup limit")
        }
        return matches.toList()
    }

    suspend fun metadata(id: String): MetadataPage =
        jinjiangMetadata(page("https://www.jjwxc.net/onebook.php?novelid=$id", "GB18030"))

    suspend fun coverUrl(id: String): HttpUrl? =
        jinjiangCoverUrl(page("https://www.jjwxc.net/onebook.php?novelid=$id"))

    private suspend fun page(url: String, charset: String? = null): Document = runInterruptible {
        val request = Request.Builder().url(url).header("Accept", "text/html").build()
        pageClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Jinjiang HTTP ${response.code}")
            val source = response.body?.source() ?: throw IOException("Missing Jinjiang page")
            if (source.request(MAX_PAGE_BYTES + 1)) throw IOException("Jinjiang page is too large")
            source.inputStream().use { Jsoup.parse(it, charset, url) }
        }
    }
}

internal fun jinjiangSearchBooks(document: Document): List<CoverBookMatch> {
    val results = document.selectFirst("div.b.module:has(> h2.big.o) > ul")
        ?: throw IOException("Missing Jinjiang search results")
    if (results.ownText().contains("暂无搜索结果")) return emptyList()
    return results.children().mapNotNull { row ->
        val book = row.selectFirst("a[href^=/book2/]") ?: return@mapNotNull null
        val author = row.selectFirst("a[href^=/wapauthor/]")?.text().orEmpty()
        val id = parseJinjiangBookId(book.absUrl("href")) ?: return@mapNotNull null
        CoverBookMatch(id, book.text(), author)
    }
}

internal fun jinjiangCoverUrl(document: Document): HttpUrl? {
    val image = document.selectFirst("img[itemprop=image]") ?: return null
    return sequenceOf(image.absUrl("src"), image.absUrl("_src"))
        .mapNotNull { it.toHttpUrlOrNull() }
        .firstOrNull { it.isHttps && it.port == 443 && it.host.endsWith(".jjwxc.net") }
}

internal fun parseJinjiangBookId(link: String): String? {
    val url = link.trim().toHttpUrlOrNull() ?: return null
    if (url.port != (if (url.isHttps) 443 else 80) || url.host !in jinjiangBookHosts) return null
    val path = url.pathSegments.dropLastWhile { it.isEmpty() }
    val id = when {
        path == listOf("onebook.php") && url.queryParameter("chapterid") == null -> url.queryParameter("novelid")
        path.size == 2 && path.first() == "book2" -> path[1]
        else -> null
    }
    return id?.takeIf { it.length in 1..12 && it.all { char -> char in '0'..'9' } }
}

private val jinjiangBookHosts = setOf("www.jjwxc.net", "wap.jjwxc.net", "m.jjwxc.net", "jjwxc.net")
private const val MAX_SEARCH_PAGES = 3
private const val MAX_PAGE_BYTES = 2L * 1024 * 1024
