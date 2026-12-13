package com.yuejing.reader.core.data

import android.content.Context
import android.util.AtomicFile
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class DiscoveryRefreshOutcome {
    UPDATED,
    UNCHANGED,
    SKIPPED_FRESH,
    SKIPPED_NO_ENDPOINT,
    FAILED,
}

internal interface DiscoverySnapshotStore {
    fun readCached(): ByteArray?
    fun lastModifiedMillis(): Long
    fun writeCached(bytes: ByteArray)
    fun deleteCached()
    fun readBundled(): ByteArray
}

private class AtomicFileSnapshotStore(
    private val context: Context,
) : DiscoverySnapshotStore {
    private val file = AtomicFile(File(context.filesDir, CACHE_FILE_NAME))

    override fun readCached(): ByteArray? {
        if (!file.baseFile.exists()) return null
        return file.readFully()
    }

    override fun lastModifiedMillis(): Long =
        if (file.baseFile.exists()) file.baseFile.lastModified() else 0L

    override fun writeCached(bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    override fun deleteCached() {
        file.delete()
    }

    override fun readBundled(): ByteArray =
        context.assets.open(BUNDLED_ASSET_PATH).use { it.readBytes() }
}

@Serializable
private data class CatalogSnapshotDto(
    val version: Int,
    val boards: List<BookBoardDto>,
)

@Serializable
private data class BookBoardDto(
    val slug: String,
    val name: String,
    val channel: String,
    val date: String,
    val books: List<RankedBookDto>,
    val sourceUpdatedAt: String? = null,
)

@Serializable
private data class RankedBookDto(
    val id: String,
    val title: String,
    val author: String = "",
    val category: String = "",
    val intro: String = "",
    val cover: String = "",
    val status: String = "",
    val rank: Int,
)

internal object DiscoveryCatalogDecoder {
    private val json = Json { ignoreUnknownKeys = true }
    private const val SUPPORTED_VERSION = 1
    internal const val EXPECTED_BOOKS_PER_BOARD = 20
    internal const val ALLOWED_COVER_PREFIX = "https://bookcover.yuewen.com/"
    internal val BEIJING_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val EXPECTED_BOARD_CHANNELS = mapOf(
        "hotsales" to "male",
        "yuepiao" to "male",
        "pubnewbook" to "male",
        "female-hotsales" to "female",
        "female-yuepiao" to "female",
        "female-newsign" to "female",
    )

    fun decodeBoards(
        text: String,
        todayBeijing: LocalDate? = null,
    ): List<BookBoard> {
        val snapshot = json.decodeFromString<CatalogSnapshotDto>(text)
        require(snapshot.version == SUPPORTED_VERSION) {
            "Unsupported discovery catalog version: ${snapshot.version}"
        }
        val boards = snapshot.boards.map { board ->
            val expectedChannel = EXPECTED_BOARD_CHANNELS[board.slug]
            require(expectedChannel != null) {
                "Unexpected discovery board slug: ${board.slug}"
            }
            require(board.channel == expectedChannel) {
                "Channel mismatch for board ${board.slug}: expected $expectedChannel, got ${board.channel}"
            }
            val boardDate = parseBoardDate(board.date, board.slug)
            if (todayBeijing != null) {
                require(!boardDate.isAfter(todayBeijing)) {
                    "Future board date '${board.date}' in board ${board.slug} (today Beijing: $todayBeijing)"
                }
            }
            val normalizedSourceUpdatedAt = board.sourceUpdatedAt?.trim()?.takeIf { it.isNotEmpty() }
            if (normalizedSourceUpdatedAt != null) {
                parseSourceUpdatedAt(normalizedSourceUpdatedAt, board.slug)
            }

            require(board.books.size == EXPECTED_BOOKS_PER_BOARD) {
                "Board ${board.slug} must contain exactly $EXPECTED_BOOKS_PER_BOARD books, got ${board.books.size}"
            }
            val books = board.books.mapIndexed { index, book ->
                val expectedRank = index + 1
                require(book.rank == expectedRank) {
                    "Invalid rank ${book.rank} at position $expectedRank in board ${board.slug}"
                }
                require(book.id.isNotEmpty() && book.id.all { it in '0'..'9' }) {
                    "Invalid book id '${book.id}' in board ${board.slug}"
                }
                require(book.title.isNotBlank()) {
                    "Blank book title for id '${book.id}' in board ${board.slug}"
                }
                RankedBook(
                    id = book.id,
                    title = book.title,
                    author = book.author,
                    category = book.category,
                    intro = book.intro,
                    cover = book.cover.takeIf { it.startsWith(ALLOWED_COVER_PREFIX) }.orEmpty(),
                    status = book.status,
                    rank = book.rank,
                )
            }
            require(books.distinctBy(RankedBook::id).size == books.size) {
                "Duplicate book id in board ${board.slug}"
            }
            BookBoard(
                slug = board.slug,
                name = board.name,
                channel = board.channel,
                date = board.date,
                books = books,
                sourceUpdatedAt = normalizedSourceUpdatedAt,
            )
        }
        require(
            boards.size == EXPECTED_BOARD_CHANNELS.size &&
                boards.map(BookBoard::slug).toSet() == EXPECTED_BOARD_CHANNELS.keys,
        ) {
            "Missing or duplicate discovery boards"
        }
        return boards
    }

    fun hasVersionRegression(current: List<BookBoard>, candidate: List<BookBoard>): Boolean {
        val currentBySlug = current.associateBy(BookBoard::slug)
        return candidate.any { cand ->
            val curr = currentBySlug[cand.slug] ?: return@any false
            val currDate = parseBoardDate(curr.date, curr.slug)
            val candDate = parseBoardDate(cand.date, cand.slug)
            if (candDate.isBefore(currDate)) {
                return@any true
            }
            if (candDate == currDate) {
                val currTs = curr.sourceUpdatedAt?.takeIf { it.isNotBlank() }?.let {
                    parseSourceUpdatedAt(it, curr.slug)
                }
                if (currTs != null) {
                    val candTs = cand.sourceUpdatedAt?.takeIf { it.isNotBlank() }?.let {
                        parseSourceUpdatedAt(it, cand.slug)
                    } ?: return@any true
                    if (candTs.isBefore(currTs)) {
                        return@any true
                    }
                }
            }
            false
        }
    }

    internal fun parseSourceUpdatedAt(value: String, slug: String): Instant {
        val trimmed = value.trim()
        try {
            return OffsetDateTime.parse(trimmed).toInstant()
        } catch (_: DateTimeParseException) {
            // Fall through to naive Beijing timestamp format (e.g. "2026-10-13T10:40:30")
        }
        try {
            return LocalDateTime.parse(trimmed).atZone(BEIJING_ZONE).toInstant()
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("Invalid sourceUpdatedAt '$value' in board $slug", e)
        }
    }

    private fun parseBoardDate(value: String, slug: String): LocalDate = try {
        LocalDate.parse(value)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("Invalid board date '$value' in board $slug", e)
    }
}

@Singleton
class DiscoveryRepository internal constructor(
    private val store: DiscoverySnapshotStore,
    httpClient: OkHttpClient,
    private val endpointProvider: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        httpClient: OkHttpClient,
    ) : this(
        store = AtomicFileSnapshotStore(context),
        httpClient = httpClient,
        endpointProvider = { context.getString(R.string.catalog_endpoint) },
    )

    private val client: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val stateMutex = Mutex()
    private val refreshControlMutex = Mutex()
    private var inFlightRefresh: CompletableDeferred<DiscoveryRefreshOutcome>? = null
    private val _boards = MutableStateFlow<List<BookBoard>?>(null)
    private var hasValidDiskCache = false

    fun observeBoards(): Flow<List<BookBoard>> = flow {
        loadInitial()
        emitAll(_boards.filterNotNull())
    }.flowOn(Dispatchers.IO)

    suspend fun refresh(force: Boolean = false): DiscoveryRefreshOutcome = withContext(Dispatchers.IO) {
        loadInitial()

        val endpoint = endpointProvider().trim()
        if (!endpoint.startsWith("https://")) {
            return@withContext DiscoveryRefreshOutcome.SKIPPED_NO_ENDPOINT
        }

        // Coalesce concurrent refresh requests into a single network fetch.
        var leaderDeferred: CompletableDeferred<DiscoveryRefreshOutcome>? = null
        val existingDeferred: CompletableDeferred<DiscoveryRefreshOutcome>? =
            refreshControlMutex.withLock {
                val active = inFlightRefresh
                if (active != null && active.isActive) {
                    active
                } else {
                    val stale = stateMutex.withLock {
                        !hasValidDiskCache || (clock() - store.lastModifiedMillis() >= DISCOVERY_REFRESH_INTERVAL_MS)
                    }
                    if (!force && !stale) {
                        return@withContext DiscoveryRefreshOutcome.SKIPPED_FRESH
                    }
                    CompletableDeferred<DiscoveryRefreshOutcome>().also {
                        inFlightRefresh = it
                        leaderDeferred = it
                    }
                    null
                }
            }

        if (existingDeferred != null) {
            return@withContext existingDeferred.await()
        }

        val deferred = leaderDeferred!!
        var outcome = DiscoveryRefreshOutcome.FAILED
        try {
            outcome = executeRefresh(endpoint)
            outcome
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DiscoveryRefreshOutcome.FAILED
        } finally {
            refreshControlMutex.withLock {
                if (inFlightRefresh === deferred) {
                    inFlightRefresh = null
                }
            }
            deferred.complete(outcome)
        }
    }

    private fun todayBeijing(): LocalDate =
        Instant.ofEpochMilli(clock()).atZone(DiscoveryCatalogDecoder.BEIJING_ZONE).toLocalDate()

    private suspend fun executeRefresh(endpoint: String): DiscoveryRefreshOutcome {
        val raw = fetchBytes(endpoint)
        val fresh = DiscoveryCatalogDecoder.decodeBoards(
            text = raw.decodeToString(),
            todayBeijing = todayBeijing(),
        )
        val current = stateMutex.withLock { _boards.value }
        if (current != null && DiscoveryCatalogDecoder.hasVersionRegression(current, fresh)) {
            return DiscoveryRefreshOutcome.FAILED
        }

        store.writeCached(raw)
        val changed = stateMutex.withLock {
            val prev = _boards.value
            hasValidDiskCache = true
            _boards.value = fresh
            prev != fresh
        }
        return if (changed) {
            DiscoveryRefreshOutcome.UPDATED
        } else {
            DiscoveryRefreshOutcome.UNCHANGED
        }
    }

    private suspend fun loadInitial(): List<BookBoard> = stateMutex.withLock {
        _boards.value?.let { return it }
        val bundled = DiscoveryCatalogDecoder.decodeBoards(
            text = store.readBundled().decodeToString(),
            todayBeijing = null,
        )
        val rawCached = runCatching { store.readCached() }.getOrNull()
        val cached = rawCached?.let { bytes ->
            runCatching {
                DiscoveryCatalogDecoder.decodeBoards(
                    text = bytes.decodeToString(),
                    todayBeijing = todayBeijing(),
                )
            }.getOrNull()
        }
        val resolved = if (cached != null && !DiscoveryCatalogDecoder.hasVersionRegression(bundled, cached)) {
            hasValidDiskCache = true
            cached
        } else {
            if (rawCached != null) {
                // Remove invalid or future-dated disk cache so it can never lock out future updates.
                runCatching { store.deleteCached() }
            }
            hasValidDiskCache = false
            bundled
        }
        _boards.value = resolved
        resolved
    }

    private suspend fun fetchBytes(url: String): ByteArray {
        val call = client.newCall(Request.Builder().url(url).build())
        return runInterruptible {
            call.execute().use { response ->
                require(response.isSuccessful) { "HTTP ${response.code}" }
                val body = response.body ?: error("Empty response body")
                val declaredLength = body.contentLength()
                require(declaredLength <= MAX_CATALOG_BYTES) {
                    "Catalog exceeds size limit: $declaredLength"
                }
                body.byteStream().use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        require(output.size() + read <= MAX_CATALOG_BYTES) {
                            "Catalog exceeds size limit"
                        }
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
            }
        }
    }
}

private const val CACHE_FILE_NAME = "discovery-catalog.json"
private const val BUNDLED_ASSET_PATH = "qidian/catalog.json"
internal const val DISCOVERY_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1_000L
private const val MAX_CATALOG_BYTES = 2_000_000
