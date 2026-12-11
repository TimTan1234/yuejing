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
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.BookSource
import com.yuejing.reader.core.source.BookSourceJson
import com.yuejing.reader.core.source.SourceEngine
import com.yuejing.reader.core.source.SourceException
import com.yuejing.reader.core.source.TocChapter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.async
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

/** Identity of an online book; independent of the book source. */
fun onlineBookKey(name: String, author: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("${name.trim()}\n${author.trim()}".toByteArray(Charsets.UTF_8))
    return "online:" + digest.joinToString("") { "%02x".format(it) }
}

private val AUTHOR_LABEL = Regex("""^\s*作\s*者\s*[:：]?\s*""")

/** Sources often return "作者：X"; strip the label so the same book groups together. */
internal fun cleanAuthor(raw: String): String = raw.replace(AUTHOR_LABEL, "").trim()

internal class ArrivedHit(val rank: Int, val seq: Int, val hit: OnlineSearchHit)

/** [shelf] maps bookKey to the shelf book id. [rank] of a hit is its source's position by weight (lower first). */
internal fun groupHits(keyword: String, arrived: List<ArrivedHit>, shelf: Map<String, String>): List<OnlineSearchGroup> {
    val wanted = keyword.trim()
    class Bucket(val first: ArrivedHit, val items: MutableList<ArrivedHit>)
    val buckets = LinkedHashMap<String, Bucket>()
    for (item in arrived.sortedBy { it.seq }) {
        // Many sources return unrelated listings when nothing matches; keep only hits that mention the keyword.
        if (!item.hit.name.contains(wanted, ignoreCase = true) && !item.hit.author.contains(wanted, ignoreCase = true)) continue
        val key = onlineBookKey(item.hit.name, item.hit.author)
        buckets.getOrPut(key) { Bucket(item, mutableListOf()) }.items += item
    }
    return buckets.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Bucket>> { it.value.first.hit.name.trim() == wanted }
                .thenByDescending { it.value.items.size }
                .thenBy { it.value.first.seq },
        )
        .map { (key, bucket) ->
            val hits = bucket.items.sortedWith(compareBy({ it.rank }, { it.seq })).map { it.hit }
            OnlineSearchGroup(
                bookKey = key,
                name = bucket.first.hit.name.trim(),
                author = bucket.first.hit.author.trim(),
                coverUrl = hits.firstNotNullOfOrNull { it.coverUrl?.takeIf(String::isNotBlank) },
                intro = hits.firstNotNullOfOrNull { it.intro?.takeIf(String::isNotBlank) },
                hits = hits,
                shelfBookId = shelf[key],
            )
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

    fun search(keyword: String): Flow<OnlineSearchState> = channelFlow {
        val wanted = keyword.trim()
        if (wanted.isEmpty()) {
            send(OnlineSearchState(keyword, emptyList(), 0, 0, 0, true))
            return@channelFlow
        }
        val sources = sourceDao.observeActive().first().filter { it.enabled && it.supported }
        val arrived = ArrayList<ArrivedHit>()
        var done = 0
        var failed = 0
        var seq = 0
        val lock = Mutex()

        // Caller holds [lock].
        suspend fun publish(finished: Boolean) {
            val shelf = bookDao.getActiveOnlineKeys().associate { it.bookKey to it.id }
            send(OnlineSearchState(keyword, groupHits(wanted, arrived, shelf), done, sources.size, failed, finished))
        }

        lock.withLock { publish(false) }
        val gate = Semaphore(SEARCH_PARALLELISM)
        sources.mapIndexed { rank, entity ->
            launch {
                val found = gate.withPermit {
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
                lock.withLock {
                    done++
                    if (found == null) failed++
                    found?.forEach { result ->
                        val name = result.name.trim()
                        if (name.isEmpty()) return@forEach
                        arrived += ArrivedHit(
                            rank, seq++,
                            OnlineSearchHit(
                                sourceId = entity.id,
                                sourceName = entity.name,
                                bookUrl = result.bookUrl,
                                name = name,
                                author = cleanAuthor(result.author),
                                coverUrl = result.coverUrl,
                                intro = result.intro,
                                kind = result.kind,
                                lastChapter = result.lastChapter,
                            ),
                        )
                    }
                    publish(false)
                }
            }
        }.joinAll()
        lock.withLock { publish(true) }
    }

    /** Returns the shelf book id. An existing shelf book with the same identity is reused; a soft-deleted one is restored. */
    suspend fun addToShelf(hit: OnlineSearchHit): String {
        val name = hit.name.trim()
        val author = hit.author.trim()
        val key = onlineBookKey(name, author)
        bookDao.getByBookKey(key)?.takeIf { !it.isDeleted }?.let { return it.id }

        val source = loadSource(hit.sourceId)
        val detail = blocking { engine.bookDetail(source, hit.bookUrl) }
        val toc = blocking { engine.toc(source, detail) }
        if (toc.none { !it.isVolume }) throw SourceException("目录为空")

        var bookId = ""
        shelfLock.withLock {
            inTransaction {
                val existing = bookDao.getByBookKey(key)
                if (existing != null && !existing.isDeleted) {
                    bookId = existing.id
                    return@inTransaction
                }
                val id = existing?.id ?: UUID.randomUUID().toString()
                val chapters = buildOnlineChapters(id, toc) { cacheFile(id, it).exists() }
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
                    bookDao.update(
                        existing.copy(
                            title = name, author = author, totalChapters = chapters.size,
                            groupId = null, addedAt = now, updatedAt = now, isDeleted = false,
                        ),
                    )
                }
                val existingCoverPath = onlineBookDao.getByBookId(id)?.coverPath?.takeIf { File(it).isFile }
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
        }
        return bookId
    }

    /** Cached text if present; otherwise fetches from the book source and caches it. Throws [SourceException] with a Chinese message. */
    suspend fun chapterText(bookId: String, chapterIndex: Int): String = withContext(Dispatchers.IO) {
        val file = cacheFile(bookId, chapterIndex)
        readCache(file)?.let { return@withContext it }
        chapterLocks.getOrPut("$bookId:$chapterIndex") { Mutex() }.withLock {
            readCache(file)?.let { return@withLock it }
            val book = bookDao.getById(bookId) ?: throw SourceException("书籍不存在")
            val online = onlineBookDao.getByBookId(bookId) ?: throw SourceException("书籍不存在")
            val chapter = chapterDao.getByIndex(bookId, chapterIndex) ?: throw SourceException("章节不存在")
            val chapterUrl = chapter.sourceUrl ?: throw SourceException("章节地址缺失")
            val source = loadSource(online.sourceId)
            val detail = BookDetail(
                book.title, book.author, online.bookUrl, online.tocUrl,
                online.coverUrl, online.intro, online.kind, online.lastChapter, null,
            )
            val next = chapterDao.getByIndex(bookId, chapterIndex + 1)?.sourceUrl
            val text = try {
                blocking { engine.content(source, detail, TocChapter(chapter.title, chapterUrl, false), next) }
            } catch (e: SourceException) {
                if (generateSequence<Throwable>(e) { it.cause }.any { it is IOException }) {
                    throw SourceException("网络连接失败", e)
                }
                throw e
            }
            if (text.isBlank()) throw SourceException("正文为空")
            writeCache(file, text)
            chapterDao.markCached(bookId, chapterIndex)
            text
        }
    }

    /** Fire-and-forget: caches [count] chapters from [fromIndex]; stops at the first failure. */
    fun prefetch(bookId: String, fromIndex: Int, count: Int = 2) {
        scope.launch {
            for (index in fromIndex until fromIndex + count) {
                if (cacheFile(bookId, index).exists()) continue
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

    /** Indexes of chapters whose text is on disk. */
    fun cachedChapterIndices(bookId: String): Set<Int> =
        onlineDir(bookId).listFiles().orEmpty()
            .filter { it.name.endsWith(".txt") }
            .mapNotNullTo(HashSet()) { it.name.removeSuffix(".txt").toIntOrNull() }

    private suspend fun loadSource(sourceId: String): BookSource {
        val entity = sourceDao.getById(sourceId)?.takeIf { it.enabled } ?: throw SourceException("书源已被删除或停用")
        return BookSourceJson.decode(entity.rawLegadoJson)
    }

    private suspend fun <T> blocking(run: () -> T): T = runInterruptible(Dispatchers.IO, block = run)

    private fun onlineDir(bookId: String) = File(filesDir, "online/$bookId")

    private fun cacheFile(bookId: String, chapterIndex: Int) = File(onlineDir(bookId), "$chapterIndex.txt")

    private fun readCache(file: File): String? =
        if (file.isFile) file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } else null

    private fun writeCache(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}
