package com.yuejing.reader.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

@Serializable
internal data class CoverBookMatch(val id: String, val title: String, val author: String = "")

@Serializable
private data class CoverLookupResponse(val books: List<CoverBookMatch>)

internal class QidianCoverIndex @Inject constructor(
    @ApplicationContext private val context: Context,
    private val discovery: DiscoveryRepository,
    client: OkHttpClient,
) {
    private val lookupClient = client.newBuilder()
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun lookup(title: String, author: String, searchMobile: Boolean, metadata: Boolean = false): Set<String> {
        val normalizedTitle = normalizeCoverTitle(title)
        val normalizedAuthor = normalizeCoverAuthor(author)
        if (normalizedTitle.isBlank()) return emptySet()
        val catalog = discovery.observeBoards().first().flatMap { board ->
            board.books.map { CoverBookMatch(it.id, it.title, it.author) }
        }
        val matches = exactCoverMatches(normalizedTitle, normalizedAuthor, catalog + verifiedCoverBooks)
        if (matches.isNotEmpty()) return matches

        // Automatic metadata and explicit local cover requests may send the normalized title
        // to mobile search. Metadata never sends an author to a configured cover service.
        val endpoint = if (metadata) null else context.getString(R.string.qidian_cover_lookup_endpoint)
            .toHttpUrlOrNull()?.takeIf { it.isHttps }
        if (endpoint == null) {
            if (!searchMobile) return emptySet()
            return exactCoverMatches(normalizedTitle, normalizedAuthor, searchMobileBooks(normalizedTitle))
        }
        return exactCoverMatches(
            normalizedTitle,
            normalizedAuthor,
            fetchMatches(endpoint, title.trim(), if (normalizedAuthor.isEmpty()) "" else author.trim()),
        )
    }

    suspend fun metadata(id: String): MetadataPage {
        require(isQidianBookId(id))
        val url = HttpUrl.Builder().scheme("https").host("m.qidian.com").addPathSegments("book/$id/").build()
        return qidianMetadata(Jsoup.parse(mobilePage(url)), id)
    }

    private suspend fun searchMobileBooks(title: String): List<CoverBookMatch> {
        val url = HttpUrl.Builder().scheme("https").host("m.qidian.com")
            .addPathSegment("soushu").addPathSegment("$title.html").build()
        return mobileCoverBooks(mobilePage(url))
    }

    private suspend fun mobilePage(url: HttpUrl): String = runInterruptible {
        val request = Request.Builder().url(url).header("Accept", "text/html").build()
        lookupClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Mobile search HTTP ${response.code}")
            val source = response.body?.source() ?: throw IOException("Missing search response")
            if (source.request(2L * 1024 * 1024 + 1)) throw IOException("Search page too large")
            source.readUtf8()
        }
    }

    private suspend fun fetchMatches(endpoint: HttpUrl, title: String, author: String): List<CoverBookMatch> =
        runInterruptible {
            val url = endpoint.newBuilder()
                .setQueryParameter("title", title)
                .apply { if (author.isNotEmpty()) setQueryParameter("author", author) else removeAllQueryParameters("author") }
                .build()
            val request = Request.Builder().url(url).header("Accept", "application/json").build()
            lookupClient.newCall(request).execute().use { response ->
                if (response.code == 404) return@use emptyList()
                if (!response.isSuccessful) throw IOException("Cover lookup HTTP ${response.code}")
                val source = response.body?.source() ?: throw IOException("Missing cover lookup response")
                if (source.request(MAX_LOOKUP_BYTES + 1)) throw IOException("Cover lookup response is too large")
                try {
                    lookupJson.decodeFromString<CoverLookupResponse>(source.readUtf8()).books
                } catch (e: SerializationException) {
                    throw IOException("Invalid cover lookup response", e)
                }
            }
        }
}

internal fun mobileCoverBooks(html: String): List<CoverBookMatch> {
    val page = Jsoup.parse(html)
    val rows = page.select(".y-list__item a[data-bid]")
    if (rows.isEmpty() && page.getElementById("vite-plugin-ssr_pageContext") == null) {
        throw IOException("Missing mobile search results")
    }
    return rows.mapNotNull { row ->
        val title = row.selectFirst("h2")?.text() ?: return@mapNotNull null
        val author = row.selectFirst("p[class*=searchBookAuthor]")?.text().orEmpty()
        CoverBookMatch(row.attr("data-bid"), title, author)
    }
}

internal fun exactCoverMatches(
    normalizedTitle: String,
    normalizedAuthor: String,
    matches: List<CoverBookMatch>,
): Set<String> = matches.asSequence()
    .filter { isQidianBookId(it.id) && normalizeCoverTitle(it.title) == normalizedTitle }
    .filter { normalizedAuthor.isEmpty() || normalizeCoverAuthor(it.author) == normalizedAuthor }
    .map { it.id }
    .toSet()

internal fun normalizeCoverTitle(title: String): String =
    Normalizer.normalize(title, Normalizer.Form.NFKC)
        .trim().removeSurrounding("《", "》").filterNot(Char::isWhitespace)

internal fun normalizeCoverAuthor(author: String): String =
    Normalizer.normalize(author, Normalizer.Form.NFKC).trim()
        .removePrefix("作者:").trim().removeSuffix("著").trim()
        .takeUnless { it in setOf("未知", "佚名", "未知作者") }.orEmpty()

internal fun isQidianBookId(id: String): Boolean = id.matches(qidianIdPattern)

private val qidianIdPattern = Regex("[0-9]{5,12}")
private val lookupJson = Json { ignoreUnknownKeys = true }
internal val verifiedCoverBooks = listOf(
    CoverBookMatch("1040855767", "深空之影", "虚伪王庭"),
    CoverBookMatch("1047811247", "时间停止只是考古学技能的一部分", "迷路的太阳帆"),
)
private const val MAX_LOOKUP_BYTES = 64L * 1024
