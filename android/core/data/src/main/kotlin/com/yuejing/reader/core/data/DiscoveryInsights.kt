package com.yuejing.reader.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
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
    @Volatile var session = ""

    suspend fun load(action: String, args: Map<String, String>): InsightResponse = withContext(Dispatchers.IO) {
        require(action in setOf("search", "book", "reviews", "similar"))
        val url = endpoint?.resolve(action) ?: throw InsightFailure(0)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $session")
            .post(json.encodeToString(args).toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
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
