package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.BookSourceJson
import com.yuejing.reader.core.source.SearchResult
import com.yuejing.reader.core.source.SourceEngine
import com.yuejing.reader.core.source.TocChapter
import com.yuejing.reader.core.source.isSupported
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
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

private const val TOC_PREVIEW = 20
private const val CONTENT_PREVIEW = 3000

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
    private val baseClient: OkHttpClient,
) {
    /** Runs search, detail, toc and first-chapter content. Emits [SourceDebugEvent.Failed] and completes on error. */
    fun debug(sourceId: String, keyword: String): Flow<SourceDebugEvent> = channelFlow {
        var step = "准备"
        try {
            val entity = sourceDao.getById(sourceId)
            if (entity == null) {
                send(SourceDebugEvent.Failed(step, "书源不存在"))
                return@channelFlow
            }
            val source = BookSourceJson.decode(entity.rawLegadoJson)
            if (!source.isSupported()) {
                send(SourceDebugEvent.Failed(step, "不支持此类书源（仅支持文本书源）"))
                return@channelFlow
            }
            val client = baseClient.forBookSources().newBuilder().cookieJar(MemoryCookieJar()).build()
            val engine = SourceEngine(client) { trySend(SourceDebugEvent.Log(it)) }

            step = "搜索"
            val results = runInterruptible { engine.search(source, keyword) }
            send(SourceDebugEvent.Searched(results))
            val first = results.firstOrNull() ?: run {
                send(SourceDebugEvent.Failed(step, "没有搜索结果"))
                return@channelFlow
            }

            step = "详情"
            val detail = runInterruptible { engine.bookDetail(source, first.bookUrl) }
            send(SourceDebugEvent.Detail(detail))

            step = "目录"
            val toc = runInterruptible { engine.toc(source, detail) }
            send(SourceDebugEvent.Toc(toc.size, toc.take(TOC_PREVIEW)))
            val index = toc.indexOfFirst { !it.isVolume }
            if (index < 0) {
                send(SourceDebugEvent.Failed(step, "目录中没有可阅读的章节"))
                return@channelFlow
            }

            step = "正文"
            val chapter = toc[index]
            val text = runInterruptible {
                engine.content(source, detail, chapter, toc.getOrNull(index + 1)?.url)
            }
            send(SourceDebugEvent.Content(chapter.title, text.take(CONTENT_PREVIEW)))
            send(SourceDebugEvent.Finished)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            send(SourceDebugEvent.Failed(step, e.message ?: e.javaClass.simpleName))
        }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)
}
