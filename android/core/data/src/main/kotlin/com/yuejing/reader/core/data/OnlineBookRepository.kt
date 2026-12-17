package com.yuejing.reader.core.data

import android.content.Context
import androidx.room.withTransaction
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookEntity
import com.yuejing.reader.core.database.BookSourceDao
import com.yuejing.reader.core.database.ChapterDao
import com.yuejing.reader.core.database.ChapterEntity
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.database.OnlineBookEntity
import com.yuejing.reader.core.database.YueJingDatabase
import com.yuejing.reader.core.model.CacheProgress
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.UpdateSummary
import com.yuejing.reader.core.model.SourceCheckStep
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.BookSource
import com.yuejing.reader.core.source.BookSourceJson
import com.yuejing.reader.core.source.SourceEngine
import com.yuejing.reader.core.source.SourceException
import com.yuejing.reader.core.source.TocChapter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val SEARCH_PARALLELISM = 16
private const val SEARCH_TIMEOUT_MS = 15_000L
private const val UPDATE_PARALLELISM = 4
private const val BOOK_TIMEOUT_MS = 30_000L
private const val UPDATE_INTERVAL_MS = 30 * 60_000L
private const val MAX_CONSECUTIVE_FAILURES = 3

/** Identity of an online book; independent of the book source. */
fun onlineBookKey(name: String, author: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("${name.trim()}\n${author.trim()}".toByteArray(Charsets.UTF_8))
    return "online:" + digest.joinToString("") { "%02x".format(it) }
}

private val subtitleSeparator = Regex("[:：（(【—]| - ")

private fun BookDetail.matchesWork(title: String, writer: String): Boolean {
    fun key(value: String) = value.filter(Char::isLetterOrDigit).lowercase()
    fun main(value: String) = key(value.split(subtitleSeparator, limit = 2).first())
    val expected = exactAuthor(writer)
    val actual = exactAuthor(author)
    if (actual.isNotBlank() && expected.isNotBlank() && actual != expected) return false
    return name.isBlank() || key(name) == key(title) ||
        (main(name).isNotEmpty() && (main(name) == key(title) || main(title) == key(name)))
}

private fun BookDetail.forSelection(hit: OnlineSearchHit): BookDetail {
    val trusted = takeIf { matchesWork(hit.name, hit.author) }
    return copy(
        coverUrl = trusted?.coverUrl?.takeIf(String::isNotBlank) ?: hit.coverUrl,
        intro = trusted?.intro?.takeIf(String::isNotBlank) ?: hit.intro,
        kind = trusted?.kind?.takeIf(String::isNotBlank) ?: hit.kind,
        lastChapter = trusted?.lastChapter ?: hit.lastChapter,
    )
}

private val AUTHOR_LABEL = Regex("""^\s*作\s*者\s*[:：]?\s*""")
private val HTML_TAG = Regex("""<[^>]*>""")
private val TRAILING_ELLIPSIS = Regex("""(…|\.{3,})+$""")
private val UNKNOWN_AUTHORS = setOf("未知", "未知作者", "佚名", "null", "undefined")

/**
 * Sources return "作者：X", HTML fragments, truncated "X…" or placeholders like "未知作者".
 * Normalize so the same book groups together; unusable values become "".
 */
internal fun cleanAuthor(raw: String): String {
    var text = raw.replace(HTML_TAG, "")
    if (text.contains('<')) return "" // unclosed markup: the rule grabbed page source
    text = text.replace(AUTHOR_LABEL, "").trim().replace(TRAILING_ELLIPSIS, "").trim()
    return if (text in UNKNOWN_AUTHORS) "" else text
}

private val EXPLICIT_AUTHOR_LABEL = Regex("""^作者\s*[:：]\s*""")

/**
 * Author for an exact match; independent of [cleanAuthor]. Strips one "作者：" label only when a
 * colon follows, so a pen name like "作者小明" stays whole. Truncated ("纪婴…"), placeholder,
 * blank or broken-markup values become "".
 */
internal fun exactAuthor(raw: String): String {
    val noTags = raw.replace(HTML_TAG, "")
    if (noTags.contains('<')) return ""
    val text = noTags.trim().replaceFirst(EXPLICIT_AUTHOR_LABEL, "").trim()
    return if (TRAILING_ELLIPSIS.containsMatchIn(text) || text in UNKNOWN_AUTHORS) "" else text
}

internal class ArrivedHit(val rank: Int, val seq: Int, val hit: OnlineSearchHit)

private class HitBucket(val first: ArrivedHit, val items: MutableList<ArrivedHit>)

/** [shelf] maps bookKey to the shelf book id. [rank] of a hit is its source's position by weight (lower first). */
internal fun groupHits(keyword: String, arrived: List<ArrivedHit>, shelf: Map<String, String>): List<OnlineSearchGroup> {
    val wanted = keyword.trim()
    val buckets = LinkedHashMap<String, HitBucket>()
    for (item in arrived.sortedBy { it.seq }) {
        // Many sources return unrelated listings when nothing matches; keep only hits that mention the keyword.
        if (!item.hit.name.contains(wanted, ignoreCase = true) && !item.hit.author.contains(wanted, ignoreCase = true)) continue
        val key = onlineBookKey(item.hit.name, item.hit.author)
        buckets.getOrPut(key) { HitBucket(item, mutableListOf()) }.items += item
    }
    mergeLooseAuthors(buckets)
    return buckets.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, HitBucket>> { it.value.first.hit.name.trim() == wanted }
                .thenByDescending { it.value.items.size }
                .thenBy { it.value.first.seq },
        )
        .map { (key, bucket) ->
            val author = bucket.first.hit.author.trim()
            // Merged hits carry the group's author so addToShelf derives the same bookKey.
            // Deduplicate per (sourceId, bookUrl) after priority sort so duplicate source hits
            // never collide on LazyColumn keys or distort source counts.
            val hits = bucket.items
                .sortedWith(compareBy({ it.rank }, { it.seq }))
                .map { it.hit.copy(author = author) }
                .distinctBy { it.sourceId to it.bookUrl }
            OnlineSearchGroup(
                bookKey = key,
                name = bucket.first.hit.name.trim(),
                author = author,
                coverUrl = hits.firstNotNullOfOrNull { it.coverUrl?.takeIf(String::isNotBlank) },
                intro = hits.firstNotNullOfOrNull { it.intro?.takeIf(String::isNotBlank) },
                hits = hits,
                shelfBookId = shelf[key],
            )
        }
}

/**
 * Within one title, fold a bucket into a larger one when its author is empty or one author is a
 * prefix of the other ("季越人" vs "季越人 著"). The larger bucket keeps its key and author.
 */
private fun mergeLooseAuthors(buckets: LinkedHashMap<String, HitBucket>) {
    val bySize = buckets.entries.map { it.key to it.value }.sortedByDescending { it.second.items.size }
    for ((key, bucket) in bySize.reversed()) {
        val name = bucket.first.hit.name.trim()
        val author = bucket.first.hit.author.trim()
        val target = bySize.firstOrNull { (otherKey, other) ->
            val otherAuthor = other.first.hit.author.trim()
            otherKey != key && otherKey in buckets && other.items.size >= bucket.items.size &&
                other.first.hit.name.trim() == name && otherAuthor.isNotEmpty() &&
                (author.isEmpty() || author.startsWith(otherAuthor) || otherAuthor.startsWith(author))
        }?.second ?: continue
        target.items += bucket.items
        buckets.remove(key)
    }
}

/** Volume rows are not chapters; their title becomes the volumeTitle of the chapters that follow. */
internal fun buildOnlineChapters(bookId: String, toc: List<TocChapter>, isCached: (Int) -> Boolean): List<ChapterEntity> {
    val chapters = ArrayList<ChapterEntity>()
    var volume: String? = null
    for (item in toc) {
        if (item.isVolume) {
            volume = item.title
            continue
        }
        val index = chapters.size
        chapters += ChapterEntity(
            bookId = bookId,
            chapterIndex = index,
            title = item.title,
            contentOffset = null,
            contentLength = null,
            globalCharStart = null,
            sourceUrl = item.url,
            isCached = isCached(index),
            volumeTitle = volume,
        )
    }
    return chapters
}

@Singleton
class OnlineBookRepository internal constructor(
    private val filesDir: File,
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val onlineBookDao: OnlineBookDao,
    private val sourceDao: BookSourceDao,
    private val client: OkHttpClient,
    private val inTransaction: suspend (suspend () -> Unit) -> Unit,
    private val scope: CoroutineScope,
    private val cacheGapMs: Long = 300,
    private val history: SourceHistoryStore = SourceHistoryStore(null),
    private val checks: com.yuejing.reader.core.database.SourceCheckResultDao? = null,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        database: YueJingDatabase,
        bookDao: BookDao,
        chapterDao: ChapterDao,
        onlineBookDao: OnlineBookDao,
        sourceDao: BookSourceDao,
        baseClient: OkHttpClient,
    ) : this(
        filesDir = context.filesDir,
        history = SourceHistoryStore(context.getSharedPreferences("source_history", Context.MODE_PRIVATE)),
        checks = database.sourceCheckResultDao(),
        bookDao = bookDao,
        chapterDao = chapterDao,
        onlineBookDao = onlineBookDao,
        sourceDao = sourceDao,
        client = baseClient.forBookSources().newBuilder().cookieJar(MemoryCookieJar()).build(),
        inTransaction = { block -> database.withTransaction { block() } },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    private val engine = SourceEngine(client)
    private val shelfLock = Mutex()
    private val chapterLocks = ConcurrentHashMap<String, Mutex>()
    private val cacheJobs = ConcurrentHashMap<String, Job>()
    private val progress = MutableStateFlow<Map<String, CacheProgress>>(emptyMap())
    private val updateLock = Mutex()
    private var updating: Deferred<UpdateSummary>? = null
    private var lastCheckAt = 0L

    /** Entry stays after a job finishes (running=false) until the next start for that book. */
    val cacheProgress: StateFlow<Map<String, CacheProgress>> = progress

    fun search(keyword: String): Flow<OnlineSearchState> = searchSources(keyword) { _, rawAuthor -> cleanAuthor(rawAuthor) }

    /**
     * Searches by [title] but keeps only hits whose trimmed name equals the title and whose
     * [exactAuthor] equals the target's. Filtering happens on raw hits, before [groupHits] can
     * merge loose authors, so every hit in the result is the exact book. A blank title or untrusted
     * author ends the search at once without any request.
     */
    fun searchExact(title: String, author: String): Flow<OnlineSearchState> {
        val wantedTitle = title.trim()
        val wantedAuthor = exactAuthor(author)
        if (wantedTitle.isEmpty() || wantedAuthor.isEmpty()) {
            return flow {
                val total = sourceDao.observeActive().first().count { it.enabled && it.supported }
                emit(OnlineSearchState(wantedTitle, emptyList(), total, total, 0, true))
            }
        }
        return searchByIdentity(wantedTitle, wantedAuthor)
    }

    /**
     * One search round keeping only hits named [title] (trimmed) whose [exactAuthor] equals the
     * already-normalized [author]. Filtering runs before [groupHits], so loose author merging never
     * adds or renames candidates and every hit carries the author that derives the same bookKey.
     */
    private fun searchByIdentity(title: String, author: String): Flow<OnlineSearchState> =
        searchSources(title) { name, rawAuthor -> exactAuthor(rawAuthor).takeIf { name == title && it == author } }

    /**
     * When the first pass over the sources finds nothing for [title], up to two [aliases] are tried the
     * same way. The author must still match. Without a hit the original search resumes where it stood.
     */
    fun searchDetail(title: String, author: String, exact: Boolean, gate: DetailSearchGate,
                     aliases: suspend () -> List<String>): Flow<OnlineSearchState> = flow {
        var tried = author.isBlank()
        emitAll(searchDetail(title, author, exact, gate).transformWhile { own ->
            if (!tried && own.groups.isEmpty() && (own.finished || own.paused)) {
                tried = true
                for (name in aliases().map(String::trim).filter { it.isNotEmpty() && it != title.trim() }.distinct().take(2)) {
                    var found = false
                    val inner = DetailSearchGate()
                    gate.inner = inner
                    emitAll(searchDetail(name, author, exact, inner).transformWhile { state ->
                        found = found || state.groups.isNotEmpty()
                        val goOn = found || !(state.finished || state.paused)
                        if (goOn) emit(state.copy(alias = name))
                        goOn
                    })
                    if (found) return@transformWhile false
                }
                gate.inner = null
            }
            emit(own)
            true
        })
    }

    /**
     * [resolveAuthor] gets the trimmed name and raw author of each hit and returns the author the hit
     * carries into grouping, bookKey and addToShelf, or null to drop the hit.
     */
    fun searchDetail(title: String, author: String, exact: Boolean, gate: DetailSearchGate): Flow<OnlineSearchState> {
        val name = title.trim()
        val trusted = if (exact) exactAuthor(author) else author.trim()
        if (exact && trusted.isBlank()) return searchExact(title, author)
        val key = onlineBookKey(name, trusted)
        return searchSources(name, gate) { candidate, raw ->
            val resolved = if (exact) exactAuthor(raw) else cleanAuthor(raw)
            resolved.takeIf { candidate == name && onlineBookKey(candidate, it) == key && (!exact || it == trusted) }
        }
    }

    private fun searchSources(keyword: String, continuation: DetailSearchGate? = null, resolveAuthor: (String, String) -> String?): Flow<OnlineSearchState> = channelFlow {
        val wanted = keyword.trim()
        if (wanted.isEmpty()) {
            send(OnlineSearchState(keyword, emptyList(), 0, 0, 0, true))
            return@channelFlow
        }
        val active = sourceDao.observeActive().first().filter { it.enabled && it.supported }
        val now = System.currentTimeMillis()
        val scores = if (continuation == null) emptyMap() else withContext(Dispatchers.IO) {
            val tested = checks?.observeAll()?.first().orEmpty().associateBy { it.sourceId }
            active.associate { source ->
                val check = tested[source.id]?.takeIf { it.sourceHash == sha256Hex(source.rawLegadoJson) }
                val bonus = when (check?.status) {
                    "OK" -> 20
                    "INVALID" -> -90
                    "SUSPECT" -> -30
                    else -> 0
                }
                val past = history.read(source.id)
                source.id to (past.rank(now) + bonus to (past.lastSuccess > 0 && past.failures == 0 && bonus >= 0))
            }
        }
        val sources = if (continuation == null) active else active.sortedWith(
            compareByDescending<com.yuejing.reader.core.database.BookSourceEntity> { scores.getValue(it.id).second }
                .thenByDescending { scores.getValue(it.id).first })
        val samples = mutableMapOf<String, Pair<Boolean?, Long>>()
        val arrived = ArrayList<ArrivedHit>()
        var done = 0
        var failed = 0
        var seq = 0
        val lock = Mutex()

        // Caller holds [lock].
        suspend fun publish(finished: Boolean, paused: Boolean = false) {
            val shelf = bookDao.getActiveOnlineKeys().associate { it.bookKey to it.id }
            send(OnlineSearchState(keyword, groupHits(wanted, arrived, shelf), done, sources.size, failed, finished, paused))
        }

        lock.withLock { publish(false) }
        val gate = Semaphore(SEARCH_PARALLELISM)
        val stages = if (continuation == null) listOf(sources.indices)
            else searchStages(sources.size, scores.values.count { it.second })
        val pending = mutableListOf<Job>()
        suspend fun flushSamples() {
            val batch = lock.withLock { samples.toMap().also { samples.clear() } }
            if (batch.isNotEmpty()) withContext(Dispatchers.IO) { history.searches(batch) }
        }
        var fullSearch = false
        for ((index, stage) in stages.withIndex()) {
            val allRemaining = stage.first >= minOf(4, scores.values.count { it.second }) + 40
            if (continuation != null && !fullSearch && index > 0 &&
                (allRemaining || lock.withLock { arrived.distinctBy { it.hit.sourceId }.size >= 2 })) {
                pending.joinAll()
                flushSamples()
                publish(false, paused = true)
                continuation.awaitContinuation()
                fullSearch = true
                publish(false)
            }
            pending += stage.map { rank ->
                val entity = sources[rank]
                launch {
                    var start = 0L
                    val found = gate.withPermit {
                        start = System.nanoTime()
                        try {
                            // Run detached and await with a timeout: a blocked OkHttp read ignores interrupts,
                            // so waiting for runInterruptible to return could hang the whole search.
                            val call = scope.async {
                                runInterruptible { engine.search(BookSourceJson.decode(entity.rawLegadoJson), wanted) }
                            }
                            try {
                                withTimeoutOrNull(SEARCH_TIMEOUT_MS) { call.await() }
                            } finally {
                                call.cancel() // no-op when finished; on timeout or search cancel, interrupts the call
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    }
                    val elapsed = (System.nanoTime() - start) / 1_000_000L
                    if (found?.any { it.name.isNotBlank() && it.bookUrl.isNotBlank() } == true) {
                        recover(entity.id, entity.rawLegadoJson, SourceCheckStep.SEARCH)
                    }
                    lock.withLock {
                        val previous = arrived.size
                        done++
                        if (found == null) failed++
                        found?.forEach { result ->
                            val name = result.name.trim()
                            if (name.isEmpty()) return@forEach
                            val author = resolveAuthor(name, result.author) ?: return@forEach
                            arrived += ArrivedHit(
                                rank, seq++,
                                OnlineSearchHit(
                                    sourceId = entity.id,
                                    sourceName = entity.name,
                                    bookUrl = result.bookUrl,
                                    name = name,
                                    author = author,
                                    coverUrl = result.coverUrl,
                                    intro = result.intro,
                                    kind = result.kind,
                                    lastChapter = result.lastChapter,
                                    searchLatencyMs = elapsed.takeIf { continuation != null },
                                ),
                            )
                        }
                        if (continuation != null) {
                            if (arrived.size > previous) {
                                // A reader may stop or leave as soon as a matching source appears.
                                withContext(Dispatchers.IO) { history.searches(mapOf(entity.id to (true to elapsed))) }
                            } else {
                                samples[entity.id] = (if (found == null) null else false) to elapsed
                            }
                        }
                        publish(false)
                    }
                }
            }
            // Give preferred sources a head start. Slow calls keep their permit and can still match.
            if (index < stages.lastIndex && !fullSearch) {
                withTimeoutOrNull(1800L) { pending.joinAll() }
                flushSamples()
            }
        }
        pending.joinAll()
        flushSamples()
        lock.withLock { publish(true) }
    }

    /** Returns the shelf book id. An existing shelf book with the same identity is reused; a soft-deleted one is restored. */
    suspend fun addToShelf(hit: OnlineSearchHit): String {
        val name = hit.name.trim()
        val author = hit.author.trim()
        val key = onlineBookKey(name, author)
        bookDao.getByBookKey(key)?.takeIf { !it.isDeleted }?.let { return it.id }

        val (source, raw) = loadSource(hit.sourceId)
        val (response, toc) = history.track(hit.sourceId, selected = true) { fetchToc(source, hit.bookUrl) }
        val detail = response.forSelection(hit)
        recover(hit.sourceId, raw, SourceCheckStep.TOC)

        var bookId = ""
        var discardCache = false
        shelfLock.withLock {
            inTransaction {
                val existing = bookDao.getByBookKey(key)
                if (existing != null && !existing.isDeleted) {
                    bookId = existing.id
                    return@inTransaction
                }
                val id = existing?.id ?: UUID.randomUUID().toString()
                val previous = onlineBookDao.getByBookId(id)
                discardCache = existing != null && (previous?.sourceId != hit.sourceId || previous.bookUrl != detail.bookUrl)
                val chapters = buildOnlineChapters(id, toc) { !discardCache && cacheFile(id, it).hasContent() }
                val now = System.currentTimeMillis()
                if (existing == null) {
                    bookDao.insert(
                        BookEntity(
                            id = id, bookKey = key, title = name, author = author,
                            sourceType = SourceType.BOOK_SOURCE, totalChapters = chapters.size, tocRegex = null,
                            readStatus = ReadStatus.UNREAD, groupId = null, isPinned = false, pinnedAt = null,
                            lastReadAt = null, addedAt = now, updatedAt = now, isDeleted = false,
                        ),
                    )
                } else {
                    bookDao.invalidateIfRenamed(existing, name, author)
                    bookDao.update(
                        existing.copy(
                            title = name, author = author, totalChapters = chapters.size,
                            groupId = null, addedAt = now, updatedAt = now, isDeleted = false,
                        ),
                    )
                }
                val existingCoverPath = previous?.coverPath?.takeIf { File(it).isFile }
                onlineBookDao.upsert(
                    OnlineBookEntity(
                        bookId = id,
                        sourceId = hit.sourceId,
                        sourceUrl = source.bookSourceUrl,
                        bookUrl = detail.bookUrl,
                        tocUrl = detail.tocUrl,
                        coverUrl = detail.coverUrl?.takeIf { it.isNotBlank() } ?: hit.coverUrl,
                        coverPath = existingCoverPath
                            ?: File(onlineDir(id), "cover").takeIf { it.exists() }?.path,
                        intro = detail.intro ?: hit.intro,
                        kind = detail.kind ?: hit.kind,
                        lastChapter = detail.lastChapter ?: hit.lastChapter,
                        tocUpdatedAt = now,
                    ),
                )
                chapterDao.deleteByBookId(id)
                chapterDao.insertAll(chapters)
                bookId = id
            }
            if (discardCache) deleteCaches(bookId) { true }
        }
        return bookId
    }

    /** Cached text if present; otherwise fetches from the book source and caches it. Throws [SourceException] with a Chinese message. */
    suspend fun chapterText(bookId: String, chapterIndex: Int): String = withContext(Dispatchers.IO) {
        val file = cacheFile(bookId, chapterIndex)
        chapterLocks.getOrPut("$bookId:$chapterIndex") { Mutex() }.withLock {
            // Snapshot under the same lock as directory replacement, but never hold it during HTTP.
            val (book, online, chapter) = shelfLock.withLock {
                readCache(file)?.let { return@withContext it }
                Triple(
                    bookDao.getById(bookId)?.takeUnless { it.isDeleted } ?: throw SourceException("书籍不存在"),
                    onlineBookDao.getByBookId(bookId) ?: throw SourceException("书籍不存在"),
                    chapterDao.getByIndex(bookId, chapterIndex) ?: throw SourceException("章节不存在"),
                )
            }
            val chapterUrl = chapter.sourceUrl ?: throw SourceException("章节地址缺失")
            val (source, raw) = loadSource(online.sourceId)
            val detail = BookDetail(
                book.title, book.author, online.bookUrl, online.tocUrl,
                online.coverUrl, online.intro, online.kind, online.lastChapter, null,
            )
            val next = chapterDao.getByIndex(bookId, chapterIndex + 1)?.sourceUrl
            val text = try {
                history.track(online.sourceId, chapter = true) {
                    blocking { engine.content(source, detail, TocChapter(chapter.title, chapterUrl, false), next) }
                        .also { if (it.isBlank()) throw SourceException("正文为空") }
                }.also { recover(online.sourceId, raw, SourceCheckStep.CONTENT) }
            } catch (e: SourceException) {
                if (generateSequence<Throwable>(e) { it.cause }.any { it is IOException }) {
                    throw SourceException("网络连接失败", e)
                }
                throw e
            }
            shelfLock.withLock {
                val active = onlineBookDao.getByBookId(bookId)
                val current = chapterDao.getByIndex(bookId, chapterIndex)
                if (active?.sourceId != online.sourceId || active.bookUrl != online.bookUrl ||
                    current?.id != chapter.id || current.title != chapter.title || current.sourceUrl != chapterUrl
                ) {
                    throw SourceException("书源或目录已变更，请重新加载")
                }
                writeCache(file, text)
                chapterDao.markCached(bookId, chapterIndex)
            }
            text
        }
    }

    /** Fire-and-forget: caches [count] chapters from [fromIndex]; stops at the first failure. */
    fun prefetch(bookId: String, fromIndex: Int, count: Int = 2) {
        scope.launch {
            for (index in fromIndex until fromIndex + count) {
                if (cacheFile(bookId, index).hasContent()) continue
                if (chapterDao.getByIndex(bookId, index) == null) break
                try {
                    chapterText(bookId, index)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    break
                }
            }
        }
    }

    /** Search results narrowed to this book: zero or one group. */
    fun findSources(bookId: String): Flow<OnlineSearchState> = flow {
        val book = bookDao.getById(bookId)
        if (book == null) {
            emit(OnlineSearchState("", emptyList(), 0, 0, 0, true))
        } else {
            val title = book.title.trim()
            val author = book.author.trim()
            val candidates = when {
                // The stored author is already normalized: never clean it again.
                author.isNotEmpty() && onlineBookKey(title, author) == book.bookKey -> searchByIdentity(title, author)
                // Legacy blank-author record: only hits that also lack a usable author keep its identity.
                author.isEmpty() && onlineBookKey(title, "") == book.bookKey ->
                    searchSources(title) { name, rawAuthor -> "".takeIf { name == title && cleanAuthor(rawAuthor).isEmpty() } }
                else -> null
            }
            if (candidates == null) {
                // Identity cannot be reproduced from the stored record; offer nothing rather than guess.
                val total = sourceDao.observeActive().first().count { it.enabled && it.supported }
                emit(OnlineSearchState(title, emptyList(), total, total, 0, true))
            } else {
                emitAll(candidates.map { state -> state.copy(groups = state.groups.filter { it.bookKey == book.bookKey }) })
            }
        }
    }

    suspend fun currentSourceId(bookId: String): String? = onlineBookDao.getByBookId(bookId)?.sourceId

    /** Changes whenever the stored chapter list is replaced or extended. Null for local books. */
    suspend fun tocVersion(bookId: String): Long? = onlineBookDao.getByBookId(bookId)?.tocUpdatedAt

    /** Replaces the chapter list with the one from [hit]'s source and drops cached text. Throws [SourceException] with a Chinese message; on failure nothing changes. */
    suspend fun changeSource(bookId: String, hit: OnlineSearchHit) {
        val book = bookDao.getById(bookId) ?: throw SourceException("书籍不存在")
        onlineBookDao.getByBookId(bookId) ?: throw SourceException("书籍不存在")
        // Same key derivation as addToShelf; hits from findSources are already normalized.
        if (onlineBookKey(hit.name, hit.author) != book.bookKey) throw SourceException("书名或作者不一致")
        cacheJobs[bookId]?.cancelAndJoin()
        val (source, raw) = loadSource(hit.sourceId)
        val (response, toc) = history.track(hit.sourceId, selected = true) { fetchToc(source, hit.bookUrl) }
        val detail = response.forSelection(hit)
        recover(hit.sourceId, raw, SourceCheckStep.TOC)
        val now = System.currentTimeMillis()
        shelfLock.withLock {
            inTransaction {
                val current = onlineBookDao.getByBookId(bookId) ?: throw SourceException("书籍不存在")
                val chapters = buildOnlineChapters(bookId, toc) { false }
                chapterDao.deleteByBookId(bookId)
                chapterDao.insertAll(chapters)
                onlineBookDao.upsert(
                    current.copy(
                        // A source without these fields must not erase what the shelf already has.
                        coverUrl = detail.coverUrl?.takeIf(String::isNotBlank) ?: current.coverUrl,
                        intro = detail.intro?.takeIf(String::isNotBlank) ?: current.intro,
                        kind = detail.kind?.takeIf(String::isNotBlank) ?: current.kind,
                        sourceId = hit.sourceId,
                        sourceUrl = source.bookSourceUrl,
                        bookUrl = detail.bookUrl,
                        tocUrl = detail.tocUrl,
                        lastChapter = detail.lastChapter ?: hit.lastChapter ?: chapters.last().title,
                        tocUpdatedAt = now,
                        newChapterCount = 0,
                    ),
                )
                bookDao.update(book.copy(totalChapters = chapters.size, updatedAt = now))
            }
            deleteCaches(bookId) { true }
        }
    }

    /** Caches [count] chapters (all when null) from [fromIndex], skipping cached ones. Returns false when this book already has a job. */
    fun startCaching(bookId: String, fromIndex: Int, count: Int?): Boolean {
        val job = scope.launch(start = CoroutineStart.LAZY) { runCaching(bookId, fromIndex, count) }
        synchronized(cacheJobs) {
            if (cacheJobs.putIfAbsent(bookId, job) != null) {
                job.cancel()
                return false
            }
            setProgress(bookId, CacheProgress(0, 0, 0, true, null))
            job.invokeOnCompletion {
                // A collector may restart synchronously on the final update. Release the slot
                // first and exclude concurrent starts until this job publishes its final state.
                synchronized(cacheJobs) {
                    if (cacheJobs.remove(bookId, job)) {
                        progress.update { m -> m[bookId]?.let { m + (bookId to it.copy(running = false)) } ?: m }
                    }
                }
            }
        }
        job.start()
        return true
    }

    fun cancelCaching(bookId: String) {
        cacheJobs[bookId]?.cancel()
    }

    private suspend fun runCaching(bookId: String, fromIndex: Int, count: Int?) {
        val end = count?.let { fromIndex.toLong() + it } ?: Long.MAX_VALUE
        val todo = chapterDao.getByBookId(bookId)
            .filter { it.chapterIndex >= fromIndex && it.chapterIndex < end && !cacheFile(bookId, it.chapterIndex).hasContent() }
            .map { it.chapterIndex }
        var done = 0
        var failed = 0
        var streak = 0
        var error: String? = null
        setProgress(bookId, CacheProgress(0, todo.size, 0, true, null))
        for ((n, index) in todo.withIndex()) {
            try {
                detached(null) { chapterText(bookId, index) }
                done++
                streak = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                streak++
                error = e.message
                if (streak >= MAX_CONSECUTIVE_FAILURES) {
                    setProgress(bookId, CacheProgress(done, todo.size, failed, true, error ?: "未知错误"))
                    return
                }
            }
            setProgress(bookId, CacheProgress(done, todo.size, failed, true, null))
            if (n < todo.lastIndex) delay(cacheGapMs)
        }
    }

    private fun setProgress(bookId: String, value: CacheProgress) = progress.update { it + (bookId to value) }

    /** Checks every shelf online book for new chapters. force=false skips when the last check was under 30 minutes ago. Concurrent calls share one run. */
    suspend fun checkUpdates(force: Boolean): UpdateSummary {
        val run = updateLock.withLock {
            updating?.takeIf { it.isActive } ?: run {
                val now = System.currentTimeMillis()
                if (!force && lastCheckAt != 0L && now - lastCheckAt < UPDATE_INTERVAL_MS) return UpdateSummary(0, 0, 0)
                lastCheckAt = now
                scope.async { runUpdates() }.also { updating = it }
            }
        }
        return run.await()
    }

    private suspend fun runUpdates(): UpdateSummary {
        val rows = onlineBookDao.observeAll().first().filter { bookDao.getById(it.bookId)?.isDeleted == false }
        val gate = Semaphore(UPDATE_PARALLELISM)
        // null = failed, otherwise the number of chapters added.
        val results = coroutineScope {
            rows.map { row ->
                async {
                    gate.withPermit {
                        try {
                            updateBook(row)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    }
                }
            }.awaitAll()
        }
        return UpdateSummary(rows.size, results.count { (it ?: 0) > 0 }, results.count { it == null })
    }

    private suspend fun updateBook(row: OnlineBookEntity): Int {
        val (source, raw) = loadSource(row.sourceId)
        val (detail, toc) = history.track(row.sourceId) { fetchToc(source, row.bookUrl) }
        recover(row.sourceId, raw, SourceCheckStep.TOC)
        return shelfLock.withLock {
            var added = 0
            var obsolete: ((Int) -> Boolean)? = null
            inTransaction {
                val book = bookDao.getById(row.bookId)?.takeIf { !it.isDeleted } ?: return@inTransaction
                val stored = onlineBookDao.getByBookId(row.bookId) ?: return@inTransaction
                if (stored.sourceId != row.sourceId || stored.bookUrl != row.bookUrl) return@inTransaction
                val matches = detail.matchesWork(book.title, book.author)
                // Legacy downloads and user covers share coverPath. Only repair remote fields.
                val current = if (matches) stored.copy(
                    intro = detail.intro ?: stored.intro, kind = detail.kind ?: stored.kind,
                    coverUrl = detail.coverUrl ?: stored.coverUrl,
                ) else stored.copy(
                    intro = stored.intro?.takeUnless { it == detail.intro },
                    kind = stored.kind?.takeUnless { it == detail.kind },
                    coverUrl = stored.coverUrl?.takeUnless { it == detail.coverUrl },
                )
                val old = chapterDao.getByBookId(row.bookId)
                val fresh = buildOnlineChapters(row.bookId, toc) { false }
                val now = System.currentTimeMillis()
                val prefixKept = fresh.size >= old.size && old.indices.all { old[it].title == fresh[it].title }
                val lastChapter = detail.lastChapter?.takeIf { matches } ?: fresh.last().title
                if (prefixKept && fresh.size == old.size) {
                    if (stored != current) onlineBookDao.upsert(current.copy(lastChapter = lastChapter))
                    return@inTransaction
                }
                if (prefixKept) {
                    added = fresh.size - old.size
                    chapterDao.insertAll(fresh.drop(old.size))
                    onlineBookDao.upsert(
                        current.copy(newChapterCount = current.newChapterCount + added, lastChapter = lastChapter, tocUpdatedAt = now),
                    )
                } else {
                    val keep = old.filter { cacheFile(row.bookId, it.chapterIndex).hasContent() }
                        .mapNotNullTo(HashSet()) { o -> o.chapterIndex.takeIf { fresh.getOrNull(it)?.title == o.title } }
                    chapterDao.deleteByBookId(row.bookId)
                    chapterDao.insertAll(fresh.map { it.copy(isCached = it.chapterIndex in keep) })
                    onlineBookDao.upsert(current.copy(lastChapter = lastChapter, tocUpdatedAt = now))
                    obsolete = { it !in keep }
                }
                bookDao.update(book.copy(totalChapters = fresh.size))
            }
            obsolete?.let { deleteCaches(row.bookId, it) }
            added
        }
    }

    suspend fun clearNewChapters(bookId: String) {
        shelfLock.withLock {
            val row = onlineBookDao.getByBookId(bookId) ?: return
            if (row.newChapterCount != 0) onlineBookDao.upsert(row.copy(newChapterCount = 0))
        }
    }

    private suspend fun fetchToc(source: BookSource, bookUrl: String): Pair<BookDetail, List<TocChapter>> {
        val result = try {
            detached(BOOK_TIMEOUT_MS) { blocking { engine.bookDetail(source, bookUrl).let { it to engine.toc(source, it) } } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            throw SourceException("网络连接失败", e)
        } ?: throw SourceException("书源响应超时")
        if (result.second.none { !it.isVolume }) throw SourceException("目录为空")
        return result
    }

    /** Runs [block] detached with an optional timeout (null result = timed out). A blocked OkHttp read ignores interrupts, so waiting for it in place could hang. */
    private suspend fun <T> detached(timeoutMs: Long?, block: suspend () -> T): T? {
        val call = scope.async { block() }
        try {
            return if (timeoutMs == null) call.await() else withTimeoutOrNull(timeoutMs) { call.await() }
        } finally {
            call.cancel()
        }
    }

    private fun deleteCaches(bookId: String, matches: (Int) -> Boolean) {
        onlineDir(bookId).listFiles().orEmpty().forEach { f ->
            if (f.name.endsWith(".txt") && f.name.removeSuffix(".txt").toIntOrNull()?.let(matches) == true) f.delete()
        }
    }

    /** Indexes of chapters whose text is on disk. */
    fun cachedChapterIndices(bookId: String): Set<Int> =
        onlineDir(bookId).listFiles().orEmpty()
            .filter { it.name.endsWith(".txt") && it.hasContent() }
            .mapNotNullTo(HashSet()) { it.name.removeSuffix(".txt").toIntOrNull() }

    private suspend fun recover(id: String, raw: String, step: SourceCheckStep) {
        val dao = checks ?: return
        try {
            val observed = dao.getBySourceId(id) ?: return
            if (observed.failedStep == null || observed.sourceHash != sha256Hex(raw)) return
            val recovered = observed.recoverStep(step, System.currentTimeMillis()) ?: return
            inTransaction {
                if (dao.getBySourceId(id) == observed && sourceDao.getById(id)?.rawLegadoJson == raw) {
                    dao.upsert(recovered)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Health metadata must never turn a successful read into an error.
        }
    }

    private suspend fun loadSource(sourceId: String): Pair<BookSource, String> {
        val entity = sourceDao.getById(sourceId)?.takeIf { it.enabled } ?: throw SourceException("书源已被删除或停用")
        return BookSourceJson.decode(entity.rawLegadoJson) to entity.rawLegadoJson
    }

    private suspend fun <T> blocking(run: () -> T): T = runInterruptible(Dispatchers.IO, block = run)

    private fun onlineDir(bookId: String) = File(filesDir, "online/$bookId")

    private fun cacheFile(bookId: String, chapterIndex: Int) = File(onlineDir(bookId), "$chapterIndex.txt")

    private fun File.hasContent() = isFile && length() > 0L

    private fun readCache(file: File): String? =
        if (file.isFile) file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } else null

    private fun writeCache(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
