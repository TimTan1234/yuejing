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

    suspend fun lookup(title: String, author: String): Set<String> {
        val normalizedTitle = normalizeCoverTitle(title)
        val normalizedAuthor = normalizeCoverAuthor(author)
        if (normalizedTitle.isBlank()) return emptySet()
        val catalog = discovery.observeBoards().first().flatMap { board ->
            board.books.map { CoverBookMatch(it.id, it.title, it.author) }
        }
        val matches = exactCoverMatches(normalizedTitle, normalizedAuthor, catalog + verifiedCoverBooks)
        if (matches.isNotEmpty()) return matches

        val endpoint = context.getString(R.string.qidian_cover_lookup_endpoint)
            .toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return emptySet()
        return exactCoverMatches(
            normalizedTitle,
            normalizedAuthor,
            fetchMatches(endpoint, title.trim(), if (normalizedAuthor.isEmpty()) "" else author.trim()),
        )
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
private val verifiedCoverBooks = listOf(
    CoverBookMatch("1047811247", "时间停止只是考古学技能的一部分", "迷路的太阳帆"),
)
private const val MAX_LOOKUP_BYTES = 64L * 1024
