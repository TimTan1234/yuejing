package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.SearchResult
import com.yuejing.reader.core.source.TocChapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

sealed interface SourceDebugEvent {
    data class Log(val message: String) : SourceDebugEvent
    data class Searched(val results: List<SearchResult>) : SourceDebugEvent
    data class Detail(val detail: BookDetail) : SourceDebugEvent
    data class Toc(val total: Int, val preview: List<TocChapter>) : SourceDebugEvent
    data class Content(val chapterTitle: String, val text: String) : SourceDebugEvent
    data class Failed(val step: String, val message: String) : SourceDebugEvent
    data object Finished : SourceDebugEvent
}

internal class MemoryCookieJar : CookieJar {
    private val store = mutableListOf<Cookie>()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        store.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
        store.addAll(cookies)
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        store.removeAll { it.expiresAt < now }
        return store.filter { it.matches(url) }
    }
}

/**
 * Client for the book-source engine only: many source sites have broken certificates and Legado ignores them,
 * so this client trusts every certificate. Never use it for anything but book-source requests.
 */
internal fun OkHttpClient.forBookSources(): OkHttpClient {
    val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
    return newBuilder()
        .sslSocketFactory(context.socketFactory, trustAll)
        .hostnameVerifier(HostnameVerifier { _, _ -> true })
        .build()
}

@Singleton
class SourceDebugRepository @Inject internal constructor(
    private val sourceDao: BookSourceDao,
    private val sourceChecker: SourceChecker,
) {
    /** Runs search, detail, toc and first-chapter content. Emits [SourceDebugEvent.Failed] and completes on error. */
    fun debug(sourceId: String, keyword: String): Flow<SourceDebugEvent> = channelFlow {
        val entity = sourceDao.getById(sourceId)
        if (entity == null) {
            send(SourceDebugEvent.Failed("准备", "书源不存在"))
            return@channelFlow
        }
        sourceChecker.debug(
            rawLegadoJson = entity.rawLegadoJson,
            keyword = keyword,
            onLog = { trySend(SourceDebugEvent.Log(it)) },
            onEvent = { send(it) },
        )
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)
}
