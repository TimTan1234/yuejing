package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.DiscoveryPlatform
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.jsoup.nodes.Document

internal sealed interface MetadataHit {
    val source: String
    val id: String
}
internal data class BookReference(val platform: DiscoveryPlatform, override val id: String) : MetadataHit {
    override val source get() = platform.id
}
internal data class MatchedWork(val book: InsightBook) : MetadataHit {
    override val source get() = book.source
    override val id get() = book.id
}

internal fun bookReference(link: String): BookReference? =
    parseJinjiangBookId(link)?.let { BookReference(DiscoveryPlatform.JJWXC, it) }
        ?: parseQidianBookId(link)?.let { BookReference(DiscoveryPlatform.QIDIAN, it) }

internal fun uniqueBook(jinjiang: Collection<String>, qidian: Collection<String>): BookReference? =
    (jinjiang.map { BookReference(DiscoveryPlatform.JJWXC, it) } +
        qidian.map { BookReference(DiscoveryPlatform.QIDIAN, it) }).distinct().singleOrNull()

internal suspend fun metadataMatch(
    author: String,
    jinjiang: suspend () -> Collection<String>,
    qidian: suspend () -> Collection<String>,
    discovery: suspend () -> InsightResponse = { InsightResponse() },
): MetadataHit? {
    val known = normalizeCoverAuthor(author).isNotEmpty()
    var failed: IOException? = null
    val first = try {
        jinjiang()
    } catch (e: IOException) {
        if (!known) throw e
        failed = e
        emptyList()
    }
    if (first.size > 1) return null
    if (first.size == 1 && known) return uniqueBook(first, emptyList())
    val response = try {
        discovery()
    } catch (e: IOException) {
        if (!known) throw e
        failed = e
        InsightResponse()
    }
    if (response.reason == "ambiguous") return null
    val match = response.book
    if (known && match != null) return MatchedWork(match)
    val last = qidian()
    if (match != null) {
        // Without an author every provider must agree on a single platform id.
        val keys = first.map { "jjwxc:$it" } + last.map { "qidian:$it" }
        return MatchedWork(match).takeIf { keys.all { it == "${match.source}:${match.id}" } }
    }
    return uniqueBook(first, last) ?: failed?.let { throw it }
}

internal data class MetadataPage(
    val title: String,
    val author: String,
    val intro: String?,
    val category: String?,
    val status: String?,
) {
    fun matches(expectedTitle: String, expectedAuthor: String): Boolean {
        val wanted = normalizeCoverAuthor(expectedAuthor)
        return title.isNotBlank() && normalizeCoverTitle(title) == normalizeCoverTitle(expectedTitle) &&
            (wanted.isEmpty() || normalizeCoverAuthor(author) == wanted) &&
            listOf(intro, category, status).any { !it.isNullOrBlank() }
    }
}

internal fun jinjiangMetadata(page: Document): MetadataPage {
    fun field(name: String) = page.selectFirst("[itemprop=$name]")?.let {
        it.attr("content").ifBlank { if (name == "description") it.wholeText() else it.text() }
    }?.trim()?.takeIf(String::isNotBlank)
    return MetadataPage(field("name").orEmpty(), field("author").orEmpty(),
        field("description"), field("genre"), field("updataStatus"))
}

internal fun qidianMetadata(page: Document, id: String): MetadataPage {
    fun meta(name: String) = page.selectFirst("meta[property=og:$name]")?.attr("content")
        ?.trim()?.takeIf(String::isNotBlank)
    val summary = meta("description")
    val full = page.getElementById("vite-plugin-ssr_pageContext")?.data()?.let { embeddedIntro(it, id) }
    return MetadataPage(
        meta("novel:book_name") ?: meta("title").orEmpty(), meta("novel:author").orEmpty(),
        full?.takeIf { it.length > summary.orEmpty().trimEnd('.', '…').length } ?: summary,
        meta("novel:category"), meta("novel:status"),
    )
}

private fun embeddedIntro(json: String, id: String): String? {
    val root = try {
        Json.parseToJsonElement(json) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }
    // Only the detail object can supply the description. The same payload contains recommendations.
    val info = listOf("pageContext", "pageProps", "pageData", "bookInfo").fold(root) { obj, key ->
        obj?.get(key) as? JsonObject
    } ?: return null
    if ((info["bookId"] as? JsonPrimitive)?.contentOrNull != id) return null
    return (info["desc"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf(String::isNotBlank)
}
