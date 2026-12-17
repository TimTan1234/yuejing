package com.yuejing.reader.core.data

import com.yuejing.reader.core.database.SourceCheckResultEntity
import com.yuejing.reader.core.model.SourceCheckErrorCode
import com.yuejing.reader.core.model.SourceCheckInfo
import com.yuejing.reader.core.model.SourceCheckStatus
import com.yuejing.reader.core.model.SourceCheckStep
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.BookSource
import com.yuejing.reader.core.source.BookSourceJson
import com.yuejing.reader.core.source.SearchResult
import com.yuejing.reader.core.source.SourceEngine
import com.yuejing.reader.core.source.SourceException
import com.yuejing.reader.core.source.SourceHttpException
import com.yuejing.reader.core.source.SourceHttpRequestOrigin
import com.yuejing.reader.core.source.SourceRuleMissingException
import com.yuejing.reader.core.source.TocChapter
import com.yuejing.reader.core.source.isSupported
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException

internal const val DEFAULT_CHECK_PRIMARY_KEYWORD = "斗罗大陆"
internal const val DEFAULT_CHECK_FALLBACK_KEYWORD = "知否知否应是绿肥红瘦"
internal const val DEFAULT_SINGLE_SOURCE_TIMEOUT_MS = 30_000L

private const val TOC_PREVIEW_LIMIT = 20
private const val CONTENT_PREVIEW_LIMIT = 3000
private const val MAX_ERROR_MESSAGE_LENGTH = 80

internal interface SourceCheckClock {
    fun nanoTime(): Long
    fun currentTimeMillis(): Long
}

internal object SystemSourceCheckClock : SourceCheckClock {
    override fun nanoTime(): Long = System.nanoTime()
    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}

internal fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

internal fun normalizedEntryHost(url: String): String {
    val trimmed = url.trim()
    trimmed.toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT)?.let { return it }
    runCatching { URI(trimmed).host?.lowercase(Locale.ROOT) }.getOrNull()?.let { return it }
    return trimmed.lowercase(Locale.ROOT)
}

internal interface SourceCheckRunner {
    fun search(source: BookSource, keyword: String): List<SearchResult>
    fun bookDetail(source: BookSource, bookUrl: String): BookDetail
    fun toc(source: BookSource, detail: BookDetail): List<TocChapter>
    fun content(source: BookSource, detail: BookDetail, chapter: TocChapter, nextChapterUrl: String?): String
    fun cancel()
}

internal interface SourceCheckRunnerFactory {
    fun create(
        deadlineNanos: Long?,
        log: (String) -> Unit,
    ): SourceCheckRunner
}

internal class OkHttpSourceCheckRunnerFactory(
    private val baseClient: OkHttpClient,
    private val clock: SourceCheckClock = SystemSourceCheckClock,
) : SourceCheckRunnerFactory {
    override fun create(
        deadlineNanos: Long?,
        log: (String) -> Unit,
    ): SourceCheckRunner {
        val activeCalls = CopyOnWriteArraySet<Call>()
        val builder = baseClient.forBookSources().newBuilder()
            .cookieJar(MemoryCookieJar())
        if (deadlineNanos != null) {
            builder.addInterceptor(
                Interceptor { chain ->
                    val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - clock.nanoTime())
                    if (remainingMs <= 0L) {
                        throw SocketTimeoutException("单源校验超时")
                    }
                    val boundedMs = remainingMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                    val call = chain.call()
                    activeCalls.add(call)
                    try {
                        chain
                            .withConnectTimeout(boundedMs, TimeUnit.MILLISECONDS)
                            .withReadTimeout(boundedMs, TimeUnit.MILLISECONDS)
                            .withWriteTimeout(boundedMs, TimeUnit.MILLISECONDS)
                            .proceed(chain.request())
                    } finally {
                        activeCalls.remove(call)
                    }
                },
            )
        } else {
            builder.addInterceptor(
                Interceptor { chain ->
                    val call = chain.call()
                    activeCalls.add(call)
                    try {
                        chain.proceed(chain.request())
                    } finally {
                        activeCalls.remove(call)
                    }
                },
            )
        }
        val engine = SourceEngine(builder.build(), log)
        return object : SourceCheckRunner {
            override fun search(source: BookSource, keyword: String): List<SearchResult> =
                engine.search(source, keyword)

            override fun bookDetail(source: BookSource, bookUrl: String): BookDetail =
                engine.bookDetail(source, bookUrl)

            override fun toc(source: BookSource, detail: BookDetail): List<TocChapter> =
                engine.toc(source, detail)

            override fun content(
                source: BookSource,
                detail: BookDetail,
                chapter: TocChapter,
                nextChapterUrl: String?,
            ): String = engine.content(source, detail, chapter, nextChapterUrl)

            override fun cancel() {
                activeCalls.forEach { runCatching { it.cancel() } }
                activeCalls.clear()
            }
        }
    }
}

internal sealed interface SourceCheckOutcome {
    data object Unsupported : SourceCheckOutcome

    data object InternalError : SourceCheckOutcome

    data class Passed(
        val searchLatencyMs: Long,
        val totalLatencyMs: Long,
    ) : SourceCheckOutcome

    data class Failed(
        val step: SourceCheckStep,
        val errorCode: SourceCheckErrorCode,
        val errorMessage: String,
        val searchLatencyMs: Long?,
        val totalLatencyMs: Long?,
    ) : SourceCheckOutcome
}

@Singleton
class SourceChecker internal constructor(
    private val runnerFactory: SourceCheckRunnerFactory,
    private val clock: SourceCheckClock = SystemSourceCheckClock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    @Inject
    internal constructor(
        baseClient: OkHttpClient,
    ) : this(
        runnerFactory = OkHttpSourceCheckRunnerFactory(baseClient),
        clock = SystemSourceCheckClock,
        ioDispatcher = Dispatchers.IO,
    )

    /** Single-source interactive debug: preserves custom keyword, log stream, previews, and does not write check DB. */
    internal suspend fun debug(
        rawLegadoJson: String,
        keyword: String,
        onLog: (String) -> Unit,
        onEvent: suspend (SourceDebugEvent) -> Unit,
    ) {
        var step = "准备"
        var runner: SourceCheckRunner? = null
        try {
            val source = BookSourceJson.decode(rawLegadoJson)
            if (!source.isSupported()) {
                onEvent(SourceDebugEvent.Failed(step, "不支持此类书源（仅支持文本书源）"))
                return
            }
            val activeRunner = runnerFactory.create(deadlineNanos = null, log = onLog)
            runner = activeRunner

            step = "搜索"
            val results = runInterruptible(ioDispatcher) { activeRunner.search(source, keyword) }
            onEvent(SourceDebugEvent.Searched(results))
            val first = results.firstOrNull() ?: run {
                onEvent(SourceDebugEvent.Failed(step, "没有搜索结果"))
                return
            }

            step = "详情"
            val detail = runInterruptible(ioDispatcher) { activeRunner.bookDetail(source, first.bookUrl) }
            onEvent(SourceDebugEvent.Detail(detail))

            step = "目录"
            val toc = runInterruptible(ioDispatcher) { activeRunner.toc(source, detail) }
            onEvent(SourceDebugEvent.Toc(toc.size, toc.take(TOC_PREVIEW_LIMIT)))
            val index = toc.indexOfFirst { !it.isVolume }
            if (index < 0) {
                onEvent(SourceDebugEvent.Failed(step, "目录中没有可阅读的章节"))
                return
            }

            step = "正文"
            val chapter = toc[index]
            val text = runInterruptible(ioDispatcher) {
                activeRunner.content(source, detail, chapter, toc.getOrNull(index + 1)?.url)
            }
            onEvent(SourceDebugEvent.Content(chapter.title, text.take(CONTENT_PREVIEW_LIMIT)))
            onEvent(SourceDebugEvent.Finished)
        } catch (e: CancellationException) {
            runner?.cancel()
            throw e
        } catch (e: Exception) {
            onEvent(SourceDebugEvent.Failed(step, e.message ?: e.javaClass.simpleName))
        } finally {
            runner?.cancel()
        }
    }

    /** Batch-mode structured check: no log/body/toc retention, strict single-source timeout, fallback keyword only on empty search. */
    internal suspend fun check(
        rawLegadoJson: String,
        primaryKeyword: String = DEFAULT_CHECK_PRIMARY_KEYWORD,
        fallbackKeyword: String = DEFAULT_CHECK_FALLBACK_KEYWORD,
        timeoutMs: Long = DEFAULT_SINGLE_SOURCE_TIMEOUT_MS,
    ): SourceCheckOutcome {
        val source = try {
            BookSourceJson.decode(rawLegadoJson)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return SourceCheckOutcome.Failed(
                step = SourceCheckStep.PREPARE,
                errorCode = SourceCheckErrorCode.INVALID_JSON,
                errorMessage = SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.INVALID_JSON, null),
                searchLatencyMs = null,
                totalLatencyMs = null,
            )
        }
        if (!source.isSupported()) {
            return SourceCheckOutcome.Unsupported
        }

        val startNanos = clock.nanoTime()
        val deadlineNanos = startNanos + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var runner: SourceCheckRunner? = null
        var currentStep = SourceCheckStep.SEARCH
        var searchLatencyMs: Long? = null

        return try {
            val activeRunner = try {
                runnerFactory.create(deadlineNanos = deadlineNanos, log = {})
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return SourceCheckOutcome.InternalError
            }
            runner = activeRunner

            withTimeout(timeoutMs) {
                var results = runInterruptible(ioDispatcher) { activeRunner.search(source, primaryKeyword) }
                if (results.isEmpty() && fallbackKeyword.isNotBlank() && fallbackKeyword != primaryKeyword) {
                    results = runInterruptible(ioDispatcher) { activeRunner.search(source, fallbackKeyword) }
                }
                val first = results.firstOrNull() ?: return@withTimeout SourceCheckOutcome.Failed(
                    step = SourceCheckStep.SEARCH,
                    errorCode = SourceCheckErrorCode.SEARCH_EMPTY,
                    errorMessage = SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.SEARCH_EMPTY, null),
                    searchLatencyMs = null,
                    totalLatencyMs = elapsedMs(startNanos),
                )
                searchLatencyMs = elapsedMs(startNanos)

                suspend fun sample(book: SearchResult): SourceCheckOutcome {
                    currentStep = SourceCheckStep.DETAIL
                    val detail = runInterruptible(ioDispatcher) { activeRunner.bookDetail(source, book.bookUrl) }

                    currentStep = SourceCheckStep.TOC
                    val toc = runInterruptible(ioDispatcher) { activeRunner.toc(source, detail) }
                    val firstChapterIndex = toc.indexOfFirst { !it.isVolume }
                    if (firstChapterIndex < 0) {
                        return SourceCheckOutcome.Failed(
                            step = SourceCheckStep.TOC,
                            errorCode = SourceCheckErrorCode.TOC_EMPTY,
                            errorMessage = SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.TOC_EMPTY, null),
                            searchLatencyMs = searchLatencyMs,
                            totalLatencyMs = elapsedMs(startNanos),
                        )
                    }

                    currentStep = SourceCheckStep.CONTENT
                    val chapter = toc[firstChapterIndex]
                    val text = runInterruptible(ioDispatcher) {
                        activeRunner.content(source, detail, chapter, toc.getOrNull(firstChapterIndex + 1)?.url)
                    }
                    if (text.isBlank()) {
                        return SourceCheckOutcome.Failed(
                            step = SourceCheckStep.CONTENT,
                            errorCode = SourceCheckErrorCode.CONTENT_EMPTY,
                            errorMessage = SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.CONTENT_EMPTY, null),
                            searchLatencyMs = searchLatencyMs,
                            totalLatencyMs = elapsedMs(startNanos),
                        )
                    }

                    return SourceCheckOutcome.Passed(
                        searchLatencyMs = searchLatencyMs!!,
                        totalLatencyMs = elapsedMs(startNanos),
                    )
                }

                val initial = try {
                    sample(first)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (SourceCheckErrorClassifier.classify(e, currentStep).code != SourceCheckErrorCode.HTTP_NOT_FOUND) throw e
                    val alternative = results.firstOrNull { it.bookUrl != first.bookUrl } ?: throw e
                    return@withTimeout sample(alternative)
                }
                // Only empty TOC/content reaches here as a failure. Never retry a rate limit or timeout.
                val alternate = results.firstOrNull { it.bookUrl != first.bookUrl }
                if (initial is SourceCheckOutcome.Failed && alternate != null) sample(alternate) else initial
            }
        } catch (_: TimeoutCancellationException) {
            runner?.cancel()
            currentCoroutineContext().ensureActive()
            SourceCheckOutcome.Failed(
                step = currentStep,
                errorCode = SourceCheckErrorCode.NETWORK_TIMEOUT,
                errorMessage = SourceCheckErrorClassifier.safePersistedMessage(SourceCheckErrorCode.NETWORK_TIMEOUT, null),
                searchLatencyMs = searchLatencyMs,
                totalLatencyMs = elapsedMs(startNanos),
            )
        } catch (e: CancellationException) {
            runner?.cancel()
            throw e
        } catch (e: Exception) {
            val classified = SourceCheckErrorClassifier.classify(e, currentStep)
            SourceCheckOutcome.Failed(
                step = currentStep,
                errorCode = classified.code,
                errorMessage = classified.summary,
                searchLatencyMs = searchLatencyMs,
                totalLatencyMs = elapsedMs(startNanos),
            )
        } finally {
            runner?.cancel()
        }
    }

    private fun elapsedMs(startNanos: Long): Long =
        TimeUnit.NANOSECONDS.toMillis((clock.nanoTime() - startNanos).coerceAtLeast(0L))
}

internal data class ClassifiedSourceError(
    val code: SourceCheckErrorCode,
    val summary: String,
)

internal object SourceCheckErrorClassifier {
    private val CONTROLLED_HTTP_MESSAGE_REGEX =
        Regex("^(?:搜索入口不存在|请求返回|访问受限|请求频繁|需要登录|服务器异常|HTTP 异常) \\(\\d{3}\\)$")

    private val HTTP_CODES = setOf(
        SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND,
        SourceCheckErrorCode.HTTP_NOT_FOUND,
        SourceCheckErrorCode.HTTP_BLOCKED,
        SourceCheckErrorCode.HTTP_AUTH,
        SourceCheckErrorCode.HTTP_SERVER_ERROR,
        SourceCheckErrorCode.HTTP_OTHER,
    )

    fun classify(
        error: Throwable,
        step: SourceCheckStep = SourceCheckStep.SEARCH,
    ): ClassifiedSourceError {
        // 0. Structured local config error raised by the engine itself (top level only, never from text).
        if (error is SourceRuleMissingException) return fixed(SourceCheckErrorCode.MISSING_RULE)

        val chain = generateSequence(error) { it.cause }.take(12).toList()

        // 1. Structured HTTP status exception only: never infer definitive 404/410 from plain text.
        chain.filterIsInstance<SourceHttpException>().firstOrNull()?.let { http ->
            return classifyHttpException(http, step)
        }

        // 2. Network / timeout IO exceptions
        if (chain.any { it is SocketTimeoutException || it is InterruptedIOException }) {
            return fixed(SourceCheckErrorCode.NETWORK_TIMEOUT)
        }
        if (chain.any { it is UnknownHostException || it is ConnectException || it is SSLException || it is IOException }) {
            return fixed(SourceCheckErrorCode.NETWORK_ERROR)
        }

        // 3. Display-only hints from text. None of these codes is definitive (see SourceCheckEvaluator),
        //    so message text can never promote an error to a countable failure. Never echo raw text.
        val combinedMessage = chain.mapNotNull { it.message }.joinToString(" | ")
        val lower = combinedMessage.lowercase(Locale.ROOT)
        return when {
            combinedMessage.contains("不支持的书源类型") -> fixed(SourceCheckErrorCode.UNSUPPORTED_TYPE)
            combinedMessage.contains("导入书源失败") -> fixed(SourceCheckErrorCode.INVALID_JSON)
            combinedMessage.contains("JS 执行") || lower.contains("javascript") || lower.contains("rhino") ->
                fixed(SourceCheckErrorCode.JS_ERROR)
            combinedMessage.contains("无效的 HTTP 地址") || combinedMessage.contains("不支持的请求方法") ->
                fixed(SourceCheckErrorCode.INVALID_URL)
            lower.contains("cloudflare") || lower.contains("captcha") ||
                combinedMessage.contains("验证码") || combinedMessage.contains("安全验证") ->
                fixed(SourceCheckErrorCode.CAPTCHA_OR_VERIFY)
            lower.contains("login") || combinedMessage.contains("登录") ->
                fixed(SourceCheckErrorCode.HTTP_AUTH)
            combinedMessage.contains("超时") || lower.contains("timeout") ->
                fixed(SourceCheckErrorCode.NETWORK_TIMEOUT)
            else -> fixed(SourceCheckErrorCode.UNKNOWN)
        }
    }

    fun classifyHttpException(
        http: SourceHttpException,
        step: SourceCheckStep,
    ): ClassifiedSourceError = when (http.code) {
        404, 410 -> {
            val isDirectSearchEntry = step == SourceCheckStep.SEARCH &&
                http.origin == SourceHttpRequestOrigin.SEARCH_PRIMARY &&
                !http.redirected
            if (isDirectSearchEntry) {
                ClassifiedSourceError(SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND, "搜索入口不存在 (${http.code})")
            } else {
                ClassifiedSourceError(SourceCheckErrorCode.HTTP_NOT_FOUND, "请求返回 (${http.code})")
            }
        }
        403 -> ClassifiedSourceError(SourceCheckErrorCode.HTTP_BLOCKED, "访问受限 (403)")
        429 -> ClassifiedSourceError(SourceCheckErrorCode.HTTP_BLOCKED, "请求频繁 (429)")
        401 -> ClassifiedSourceError(SourceCheckErrorCode.HTTP_AUTH, "需要登录 (401)")
        in 500..599 -> ClassifiedSourceError(SourceCheckErrorCode.HTTP_SERVER_ERROR, "服务器异常 (${http.code})")
        else -> ClassifiedSourceError(SourceCheckErrorCode.HTTP_OTHER, "HTTP 异常 (${http.code})")
    }

    fun safePersistedMessage(code: SourceCheckErrorCode, candidate: String?): String {
        val trimmed = candidate?.trim()
        if (trimmed != null && code in HTTP_CODES && CONTROLLED_HTTP_MESSAGE_REGEX.matches(trimmed)) {
            return trimmed
        }
        return defaultMessageFor(code)
    }

    private fun fixed(code: SourceCheckErrorCode): ClassifiedSourceError =
        ClassifiedSourceError(code, defaultMessageFor(code))

    private fun defaultMessageFor(code: SourceCheckErrorCode): String = when (code) {
        SourceCheckErrorCode.UNSUPPORTED_TYPE -> "不支持此类书源"
        SourceCheckErrorCode.INVALID_JSON -> "规则格式无效"
        SourceCheckErrorCode.MISSING_RULE -> "缺少必需规则"
        SourceCheckErrorCode.INVALID_URL -> "入口地址无效"
        SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND -> "搜索入口不存在"
        SourceCheckErrorCode.HTTP_NOT_FOUND -> "页面不存在"
        SourceCheckErrorCode.HTTP_BLOCKED -> "访问受限"
        SourceCheckErrorCode.HTTP_AUTH -> "需要登录"
        SourceCheckErrorCode.HTTP_SERVER_ERROR -> "服务器异常"
        SourceCheckErrorCode.HTTP_OTHER -> "HTTP 异常"
        SourceCheckErrorCode.CAPTCHA_OR_VERIFY -> "需要安全验证"
        SourceCheckErrorCode.NETWORK_TIMEOUT -> "请求超时"
        SourceCheckErrorCode.NETWORK_ERROR -> "网络连接失败"
        SourceCheckErrorCode.JS_ERROR -> "JS 执行异常"
        SourceCheckErrorCode.SEARCH_EMPTY -> "两个关键词均无搜索结果"
        SourceCheckErrorCode.TOC_EMPTY -> "目录无可读章节"
        SourceCheckErrorCode.CONTENT_EMPTY -> "正文内容为空"
        SourceCheckErrorCode.UNKNOWN -> "检测失败，请在书源调试页查看"
    }
}

internal object SourceCheckEvaluator {
    // Only structurally produced codes count: engine-raised missing search rule, direct unredirected
    // search-request 404/410, and JSON that cannot be decoded at all. INVALID_URL is excluded because
    // the address may come from a JS-built dynamic URL.
    private val DEFINITIVE_SEARCH_ERRORS = setOf(
        SourceCheckErrorCode.MISSING_RULE,
        SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND,
    )

    private fun isDefinitive(outcome: SourceCheckOutcome.Failed): Boolean = when (outcome.step) {
        SourceCheckStep.SEARCH -> outcome.errorCode in DEFINITIVE_SEARCH_ERRORS
        SourceCheckStep.PREPARE -> outcome.errorCode == SourceCheckErrorCode.INVALID_JSON
        else -> false
    }

    fun evaluate(
        sourceId: String,
        sourceHash: String,
        outcome: SourceCheckOutcome,
        previous: SourceCheckResultEntity?,
        checkedAt: Long,
    ): SourceCheckResultEntity = when (outcome) {
        SourceCheckOutcome.Unsupported -> SourceCheckResultEntity(
            sourceId = sourceId,
            sourceHash = sourceHash,
            status = SourceCheckStatus.UNSUPPORTED.name,
            failedStep = null,
            errorCode = SourceCheckErrorCode.UNSUPPORTED_TYPE.name,
            errorMessage = null,
            searchLatencyMs = null,
            totalLatencyMs = null,
            failureCount = 0,
            checkedAt = checkedAt,
        )

        SourceCheckOutcome.InternalError -> error("InternalError must not be persisted as a source check result")

        is SourceCheckOutcome.Passed -> SourceCheckResultEntity(
            sourceId = sourceId,
            sourceHash = sourceHash,
            status = SourceCheckStatus.OK.name,
            failedStep = null,
            errorCode = null,
            errorMessage = null,
            searchLatencyMs = outcome.searchLatencyMs,
            totalLatencyMs = outcome.totalLatencyMs,
            failureCount = 0,
            checkedAt = checkedAt,
        )

        is SourceCheckOutcome.Failed -> {
            val isPostSearchFailure = outcome.step == SourceCheckStep.DETAIL ||
                outcome.step == SourceCheckStep.TOC ||
                outcome.step == SourceCheckStep.CONTENT

            val code = outcome.errorCode
            val restricted = code == SourceCheckErrorCode.HTTP_BLOCKED ||
                code == SourceCheckErrorCode.HTTP_AUTH || code == SourceCheckErrorCode.CAPTCHA_OR_VERIFY
            val entry = code == SourceCheckErrorCode.SEARCH_ENTRY_NOT_FOUND
            val definitive = isDefinitive(outcome)
            val hour = 3_600_000L
            val interval = when {
                isPostSearchFailure -> null
                definitive && !entry -> hour
                definitive || code == SourceCheckErrorCode.NETWORK_ERROR ||
                    code == SourceCheckErrorCode.HTTP_SERVER_ERROR -> 12 * hour
                code == SourceCheckErrorCode.NETWORK_TIMEOUT -> 3 * hour
                else -> null
            }
            val prior = previous?.takeIf {
                it.sourceHash == sourceHash && it.errorCode == code.name &&
                    it.failedStep == outcome.step.name && it.countedAt != null
            }
            val last = prior?.countedAt
            val advance = interval != null && (last == null || checkedAt - last >= interval)
            val failureCount = if (interval == null) 0 else
                ((prior?.failureCount ?: 0) + if (advance) 1 else 0).coerceAtMost(3)
            val status = when {
                restricted -> SourceCheckStatus.RESTRICTED
                isPostSearchFailure -> SourceCheckStatus.PARTIAL
                definitive && failureCount >= (if (entry) 3 else 2) -> SourceCheckStatus.INVALID
                definitive && (!entry || failureCount >= 2) -> SourceCheckStatus.SUSPECT
                failureCount >= 3 -> SourceCheckStatus.SUSPECT
                else -> SourceCheckStatus.TEMPORARY
            }

            SourceCheckResultEntity(
                sourceId = sourceId,
                sourceHash = sourceHash,
                status = status.name,
                failedStep = outcome.step.name,
                errorCode = outcome.errorCode.name,
                errorMessage = SourceCheckErrorClassifier.safePersistedMessage(outcome.errorCode, outcome.errorMessage),
                searchLatencyMs = outcome.searchLatencyMs,
                totalLatencyMs = outcome.totalLatencyMs,
                failureCount = failureCount,
                countedAt = if (advance) checkedAt else last,
                checkedAt = checkedAt,
            )
        }
    }.withHistory(previous)
}

private fun SourceCheckResultEntity.withHistory(previous: SourceCheckResultEntity?): SourceCheckResultEntity {
    val recent = previous?.takeIf { it.sourceHash == sourceHash }?.recentStatuses.orEmpty()
    return copy(recentStatuses = (recent.split(',').filter(String::isNotEmpty) + status).takeLast(5).joinToString(","))
}

internal fun SourceCheckResultEntity?.toCheckInfo(
    supported: Boolean,
    currentSourceHash: String,
): SourceCheckInfo {
    if (!supported) {
        return SourceCheckInfo(
            status = SourceCheckStatus.UNSUPPORTED,
            checkedAt = this?.takeIf { it.sourceHash == currentSourceHash }?.checkedAt,
        )
    }
    if (this == null || sourceHash != currentSourceHash) {
        return SourceCheckInfo(status = SourceCheckStatus.UNCHECKED)
    }
    val parsedStatus = runCatching { SourceCheckStatus.valueOf(status) }
        .getOrDefault(SourceCheckStatus.UNCHECKED)
    val parsedStep = failedStep?.let { runCatching { SourceCheckStep.valueOf(it) }.getOrNull() }
    val parsedError = errorCode?.let { runCatching { SourceCheckErrorCode.valueOf(it) }.getOrNull() }
    return SourceCheckInfo(
        status = parsedStatus,
        recentStatuses = recentStatuses.orEmpty().split(',').mapNotNull { name ->
            SourceCheckStatus.entries.find { it.name == name }
        },
        failedStep = parsedStep,
        errorCode = parsedError,
        errorMessage = errorMessage,
        searchLatencyMs = searchLatencyMs,
        totalLatencyMs = totalLatencyMs,
        failureCount = failureCount,
        checkedAt = checkedAt,
    )
}

internal fun SourceCheckResultEntity.recoverStep(step: SourceCheckStep, now: Long): SourceCheckResultEntity? {
    // fetchToc always fetches detail first. Reading cached metadata proves nothing about search.
    if (failedStep != step.name && !(step == SourceCheckStep.TOC && failedStep == SourceCheckStep.DETAIL.name)) {
        return null
    }
    if (checkedAt > now) return null
    return copy(
        status = SourceCheckStatus.OK.name, failedStep = null, errorCode = null, errorMessage = null,
        failureCount = 0, countedAt = null, checkedAt = now, searchLatencyMs = null, totalLatencyMs = null,
    ).withHistory(this)
}
