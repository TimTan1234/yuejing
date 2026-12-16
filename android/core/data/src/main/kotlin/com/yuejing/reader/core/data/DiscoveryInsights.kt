package com.yuejing.reader.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class InsightBook(
    val source: String, val platform: String, val id: String, val url: String,
    val title: String, val author: String = "", val genre: String = "",
    val tags: List<String> = emptyList(), val score: Double? = null, val ratings: Long? = null,
    val intro: String = "", val status: String = "", val words: Long? = null,
    val chapter: String = "", val chapters: Int? = null,
) {
    fun validLink(): Boolean = source.matches(Regex("[a-z0-9]+")) && id.matches(Regex("[0-9]{1,24}")) &&
        url.matches(Regex("https://daosearch\\.io/$source/book/$id(?:/[A-Za-z0-9_-]{1,240})?/?"))
}

@Serializable
data class ReviewSignals(
    val sample: Int, val positive: Int = 0, val negative: Int = 0, val mixed: Int = 0,
    val other: Int = 0, val topics: Map<String, Int> = emptyMap(),
)

@Serializable
data class InsightResponse(
    val books: List<InsightBook> = emptyList(), val book: InsightBook? = null,
    val reviews: ReviewSignals? = null, val reason: String = "",
)

class InsightFailure(val status: Int) : IOException()

@Singleton
class DiscoveryInsights @Inject constructor(@ApplicationContext context: Context) {
    private val endpoint = context.getString(R.string.catalog_endpoint).toHttpUrlOrNull()
        ?.takeIf { it.isHttps }?.resolve("/discovery/v1/")
    val serverHost: String? get() = endpoint?.host
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(18, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    // Private server session only. Never save credentials to Android saved state or disk.
    private val revision = MutableStateFlow(0L)
    val sessionRevision = revision.asStateFlow()
    @Volatile private var cache = InsightCache()
    @Volatile var session = ""
        @Synchronized set(value) {
            field = value
            cache = InsightCache()
            revision.value++
        }

    suspend fun load(action: String, args: Map<String, String>): InsightResponse = withContext(Dispatchers.IO) {
        require(action in setOf("search", "book", "reviews", "similar"))
        val (token, current) = synchronized(this@DiscoveryInsights) { session to cache }
        if (token.isBlank()) throw InsightFailure(401)
        current.get(action, args) {
            if (cache !== current) throw InsightFailure(401)
            request(action, args, token)
        }.also { if (cache !== current) throw InsightFailure(401) }
    }

    private fun request(action: String, args: Map<String, String>, token: String): InsightResponse {
        val url = endpoint?.resolve(action) ?: throw InsightFailure(0)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .post(json.encodeToString(args).toRequestBody("application/json".toMediaType())).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw InsightFailure(response.code)
            val body = response.body ?: throw IOException()
            if (body.source().request(512 * 1024L)) throw IOException()
            val data = json.decodeFromString<InsightResponse>(body.string())
            data.copy(
                books = data.books.filter { it.validLink() },
                book = data.book?.takeIf {
                    it.validLink() && it.source == args["source"] && it.id == args["id"]
                },
            )
        }
    }
}


// The NAS serializes upstream calls. Recheck the cache inside the lock to coalesce simultaneous reads.
internal class InsightCache(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val lock = Mutex()
    private data class Entry(val until: Long, val response: InsightResponse)
    private val entries = LinkedHashMap<Pair<String, Map<String, String>>, Entry>(64, 0.75f, true)

    suspend fun get(action: String, args: Map<String, String>, fetch: () -> InsightResponse): InsightResponse =
        lock.withLock {
            val key = action to args.toMap()
            entries[key]?.takeIf { it.until > now() }?.let { return@withLock it.response }
            val result = fetch()
            val minutes = when {
                result.book == null && result.books.isEmpty() && (result.reviews?.sample ?: 0) == 0 -> 10
                action == "search" -> 30
                action == "book" -> 30 // includes latest chapter
                else -> 24 * 60
            }
            entries[key] = Entry(now() + minutes * 60_000L, result)
            if (entries.size > 64) entries.remove(entries.keys.first())
            result
        }
}
