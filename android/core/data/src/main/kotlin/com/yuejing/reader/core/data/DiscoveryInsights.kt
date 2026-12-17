package com.yuejing.reader.core.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resumeWithException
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
    val cover: String = "", val metric: String = "", val updatedAt: String? = null,
    val chapter: String = "", val chapters: Int? = null,
    /** Former names first, then other names the platform itself gives the book. */
    val aliases: List<String> = emptyList(), val editions: List<InsightBook> = emptyList(),
    val position: Int? = null, val movement: String = "", val change: Int? = null,
    val note: String = "", val stars: Int? = null,
    val pace: String = "", val boards: List<String> = emptyList(), val listCount: Int? = null,
) {
    internal fun trusted(): InsightBook? = takeIf { validLink() }?.copy(
        // Some covers stay on the platform's own image host.
        cover = cover.takeIf { it.toHttpUrlOrNull()?.isHttps == true }.orEmpty(),
        editions = editions.mapNotNull { it.trusted() },
    )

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
    val tracks: List<Track> = emptyList(),
    val boards: List<InsightBoard> = emptyList(), val platforms: Map<String, String> = emptyMap(),
    val lists: List<BookListRef> = emptyList(),
    val options: CatalogOptions? = null, val remaining: Int? = null,
    val last: Int = 1, val total: Int? = null, val capped: Boolean = false, val manual: Boolean = true,
    val reviews: ReviewSignals? = null, val reason: String = "",
)

class InsightFailure(val status: Int, val daily: Boolean = false, val refreshOptions: Boolean = false) : IOException()

@Singleton
class DiscoveryInsights internal constructor(
    catalogUrl: String,
    directory: File,
    private val encrypt: (String) -> String,
    private val decrypt: (String) -> String?,
    private val client: OkHttpClient,
) {
    @Inject constructor(@ApplicationContext context: Context) : this(
        context.getString(R.string.catalog_endpoint), context.noBackupFilesDir,
        CredentialCipher()::encrypt, CredentialCipher()::decrypt,
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(18, TimeUnit.SECONDS).build(),
    )

    private val endpoint = catalogUrl.toHttpUrlOrNull()?.takeIf { it.isHttps }?.resolve("/discovery/v1/")
    val serverHost: String? get() = endpoint?.host
    private val json = Json { ignoreUnknownKeys = true }
    private val credential = File(directory, "discovery-session")
    private val favorites = File(directory, "discovery-lists")
    private val daily = File(directory, "discovery-picks")
    @Volatile private var picks = emptyList<InsightBook>()
    private val pickLock = Mutex()

    fun favorites() = runCatching { json.decodeFromString<List<BookListRef>>(favorites.readText()) }
        .getOrDefault(emptyList())

    fun saveFavorites(value: List<BookListRef>) = runCatching { favorites.writeText(json.encodeToString(value)) }.isSuccess

    suspend fun recommendations(keys: List<String>): List<InsightBook> = withContext(Dispatchers.IO) {
        pickLock.withLock {
            if (!connected || keys.isEmpty()) return@withLock emptyList()
            val day = (System.currentTimeMillis() / 86400000).toString()
            if (daily.exists() && daily.readText() == day) return@withLock picks
            daily.writeText(day)
            val current = cache
            val rows = keys.distinct().take(3).flatMap { key ->
                catalog(CatalogQuery(key.substringBefore(':'), id = key.substringAfter(':'), action = "like",
                    prefetch = "true")).books.distinctBy { it.source to it.id }
            }
            synchronized(this@DiscoveryInsights) {
                if (cache === current) picks = rows
                picks
            }
        }
    }

    @Volatile private var pausedDay = -1L

    private suspend fun background(action: String, payload: String): InsightResponse {
        val today = System.currentTimeMillis() / 86_400_000
        if (pausedDay == today) throw InsightFailure(429, daily = true)
        return try {
            send(action, payload, emptyMap())
        } catch (e: InsightFailure) {
            if (e.status == 429 && e.daily) pausedDay = today
            throw e
        }
    }

    suspend fun match(title: String, author: String): InsightResponse {
        val name = normalizeCoverTitle(title)
        val writer = normalizeCoverAuthor(author)
        if (!connected || name.length !in 1..100 || writer.length > 80 ||
            name.contains('/') || name.contains('\\') || name.endsWith(".txt", true) || name.endsWith(".epub", true)
        ) return InsightResponse()
        return background("match", json.encodeToString(mapOf("title" to name, "author" to writer)))
    }

    private val history = File(directory, "discovery-track")
    private val tracking = MutableStateFlow(runCatching {
        json.decodeFromString<Map<String, Track>>(history.readText())
    }.getOrDefault(emptyMap()))
    val tracks = tracking.asStateFlow()

    internal suspend fun track(keys: Set<String>, day: Long) = withContext(Dispatchers.IO) {
        if (!connected) return@withContext
        val saved = tracking.value.filter { (id, row) -> row.day >= day - 1 || id in keys && row.label == "平台已完结" }.toMutableMap()
        val due = keys.filter { saved[it]?.day != day && saved[it]?.label != "平台已完结" }
        for (batch in due.chunked(50)) {
            if (!connected) break
            // Reserve this day's attempt before I/O, including failures and process restarts.
            batch.forEach { id -> saved[id] = (saved[id] ?: Track(id)).copy(day = day) }
            history.writeText(json.encodeToString(saved))
            tracking.value = saved.toMap()
            val result = background("track", json.encodeToString(mapOf("ids" to batch)))
            batch.forEach { saved[it] = Track(it, day = day) }
            result.tracks.filter { it.id in batch }.forEach { saved[it.id] = it.copy(day = day) }
            history.writeText(json.encodeToString(saved))
            tracking.value = saved.toMap()
        }
    }

    private val presets = File(directory, "discovery-filters")

    fun savedQueries(): List<CatalogQuery> = runCatching {
        json.decodeFromString<List<CatalogQuery>>(presets.readText())
    }.getOrDefault(emptyList())

    fun saveQueries(queries: List<CatalogQuery>) = runCatching {
        presets.writeText(json.encodeToString(queries.distinct().take(20)))
    }.isSuccess

    private fun restore(): String = runCatching {
        decrypt(credential.readText())?.removePrefixForHost()
    }.getOrNull().orEmpty()

    private fun String.removePrefixForHost() = takeIf { startsWith("$serverHost\n") }?.substringAfter('\n')

    @Volatile var rejected = false
        private set
    private val revision = MutableStateFlow(0L)
    val sessionRevision = revision.asStateFlow()
    @Volatile private var cache = InsightCache()
    val connected: Boolean get() = session.isNotEmpty()
    @Volatile private var session = restore()

    @Synchronized fun connect(value: String): Boolean {
        if (serverHost == null || value.length !in 24..512 || value.startsWith("ds_") ||
            !value.all { it.code in 33..126 }) return false
        if (runCatching { credential.writeText(encrypt("$serverHost\n$value")) }.isFailure) return false
        changeSession(value, false)
        return true
    }

    @Synchronized fun disconnect() = changeSession("", false)

    private fun changeSession(value: String, invalid: Boolean) {
        if (value.isEmpty()) credential.delete()
        picks = emptyList()
        pausedDay = -1L
        session = value
        rejected = invalid
        cache = InsightCache()
        revision.value++
    }

    suspend fun catalog(query: CatalogQuery): InsightResponse {
        val args = mapOf("source" to query.source)
        require(query.action in setOf("catalog", "like", "board", "lists", "list"))
        // Route titles and navigation state stay local.
        val payload = json.encodeToString(query.copy(title = "", action = "catalog"))
        return try {
            send(query.action, payload, args)
        } catch (error: InsightFailure) {
            if (!error.refreshOptions) throw error
            load("options", if (query.prefetch == null) args else args + ("prefetch" to query.prefetch))
            send(query.action, payload, args)
        }
    }

    suspend fun load(action: String, args: Map<String, String>): InsightResponse {
        require(action in setOf("search", "book", "reviews", "similar", "options", "usage", "boards"))
        return send(action, json.encodeToString(args), args)
    }

    private suspend fun send(action: String, body: String, args: Map<String, String>): InsightResponse =
        withContext(Dispatchers.IO) {
            val (token, current) = synchronized(this@DiscoveryInsights) { session to cache }
            if (token.isBlank()) throw InsightFailure(401)
            suspend fun fetch(): InsightResponse {
                if (current !== cache) throw kotlinx.coroutines.CancellationException()
                return try {
                    request(action, args, body, token)
                } catch (e: InsightFailure) {
                    synchronized(this@DiscoveryInsights) {
                        if (current !== cache) throw kotlinx.coroutines.CancellationException()
                        if (e.status == 401) changeSession("", true)
                    }
                    throw e
                }
            }
            val result = if (action !in setOf("book", "similar", "search", "reviews")) fetch()
                else current.get(action, args - "prefetch") { fetch() }
            if (current !== cache) throw kotlinx.coroutines.CancellationException()
            result
        }

    private suspend fun request(action: String, args: Map<String, String>, payload: String, token: String): InsightResponse {
        val url = endpoint?.resolve(action) ?: throw InsightFailure(0)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .post(payload.toRequestBody("application/json".toMediaType())).build()
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    continuation.resumeWith(runCatching { response.use { decode(it, args, action) } })
                }
            })
        }
    }

    private fun decode(response: okhttp3.Response, args: Map<String, String>, action: String): InsightResponse {
        if (!response.isSuccessful) {
            val reason = runCatching {
                json.decodeFromString<InsightResponse>(response.peekBody(1024).string()).reason
            }.getOrNull()
            throw InsightFailure(response.code, reason == "daily", response.code == 400 && reason == "options")
        }
        val body = response.body ?: throw IOException()
        if (body.source().request(512 * 1024L)) throw IOException()
        val data = json.decodeFromString<InsightResponse>(body.string())
        return data.copy(
            books = data.books.mapNotNull { it.trusted() }.filter { action !in setOf("catalog", "like", "board") || it.source == args["source"] },
            book = data.book?.trusted()?.takeIf { action == "match" || it.source == args["source"] && it.id == args["id"] },
        )
    }
}


// The NAS serializes upstream calls. Recheck the cache inside the lock to coalesce simultaneous reads.
internal class InsightCache(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val lock = Mutex()
    private data class Entry(val until: Long, val response: InsightResponse)
    private val entries = LinkedHashMap<Pair<String, Map<String, String>>, Entry>(64, 0.75f, true)

    suspend fun get(action: String, args: Map<String, String>, fetch: suspend () -> InsightResponse): InsightResponse =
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

@Serializable
data class Track(
    val id: String, val status: String = "", val canonical: String = id,
    val label: String = "", val url: String = "", val day: Long = 0,
) {
    fun credit() = InsightBook(canonical.substringBefore(':'), "", canonical.substringAfter(':'), url, "")
        .takeIf { label.isNotBlank() && it.validLink() }
}
