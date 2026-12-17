package com.yuejing.reader.core.data

import android.content.Context
import android.util.AtomicFile
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.parseDiscoveryBookKey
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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import com.yuejing.reader.core.model.DaoSearchEdition
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    fun readBundled(): ByteArray?
}

internal interface DiscoveryPlatformPreferenceStore {
    fun readSelectedPlatformId(): String?
    fun writeSelectedPlatformId(id: String)
}

private class SharedPrefsPlatformPreferenceStore(
    context: Context,
) : DiscoveryPlatformPreferenceStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readSelectedPlatformId(): String? = prefs.getString(KEY_SELECTED_PLATFORM, null)

    override fun writeSelectedPlatformId(id: String) {
        prefs.edit().putString(KEY_SELECTED_PLATFORM, id).apply()
    }

    companion object {
        private const val PREFS_NAME = "discovery_platform_prefs"
        private const val KEY_SELECTED_PLATFORM = "selected_platform"
    }
}

private class AtomicFileSnapshotStore(
    private val context: Context,
    cacheFileName: String,
    private val bundledAssetPath: String?,
) : DiscoverySnapshotStore {
    private val file = AtomicFile(File(context.filesDir, cacheFileName))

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

    override fun readBundled(): ByteArray? =
        bundledAssetPath?.let { path -> context.assets.open(path).use { it.readBytes() } }
}

@Serializable
private data class CatalogSnapshotDto(
    val version: Int,
    val platform: String? = null,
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
    val dateMeaning: String? = null,
    val fetchedAt: String? = null,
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
    val url: String = "",
    val metricText: String = "",
    val wordCount: Int? = null,
    val wordCountText: String = "",
    val favoriteCount: Int? = null,
    val nutritionCount: Int? = null,
    val tags: List<String> = emptyList(),
    val protagonist: String = "",
    val viewpoint: String = "",
    val style: String = "",
    val lastChapterUpdatedAt: String = "",
    val daoSearch: JsonElement? = null,
)

// A malformed optional extension must not invalidate the entire offline catalogue.
private fun RankedBookDto.edition(platform: DiscoveryPlatform): DaoSearchEdition? {
    val obj = daoSearch as? JsonObject ?: return null
    fun text(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
    val url = text("url") ?: return null
    val prefix = "https://daosearch.io/${platform.id}/book/$id"
    if (!url.startsWith(prefix) || !editionSuffix.matches(url.removePrefix(prefix))) return null
    val chapter = text("latestChapter")?.takeIf { it.isNotBlank() }?.take(160) ?: return null
    val count = (obj["chapterCount"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..1_000_000 }
    return DaoSearchEdition(url, chapter, count)
}

private val editionSuffix = Regex("(?:/[a-zA-Z0-9_-]{1,240})?/?")


internal data class PlatformDecoderSpec(
    val platform: DiscoveryPlatform,
    val requireExplicitPlatformField: Boolean,
    val allowedBoardChannels: Map<String, String>,
    val requiredBoardSlugs: Set<String>,
    val expectedBooksPerBoard: Int,
    val allowedCoverHosts: Set<String>,
)

internal object DiscoveryCatalogDecoder {
    private val json = Json { ignoreUnknownKeys = true }
    private const val SUPPORTED_VERSION = 1
    internal const val EXPECTED_BOOKS_PER_BOARD = 20
    internal val BEIJING_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val QIDIAN_SPEC = PlatformDecoderSpec(
        platform = DiscoveryPlatform.QIDIAN,
        requireExplicitPlatformField = false,
        allowedBoardChannels = mapOf(
            "hotsales" to "male",
            "yuepiao" to "male",
            "pubnewbook" to "male",
            "female-hotsales" to "female",
            "female-yuepiao" to "female",
            "female-newsign" to "female",
        ),
        requiredBoardSlugs = setOf(
            "hotsales",
            "yuepiao",
            "pubnewbook",
            "female-hotsales",
            "female-yuepiao",
            "female-newsign",
        ),
        expectedBooksPerBoard = EXPECTED_BOOKS_PER_BOARD,
        allowedCoverHosts = setOf("bookcover.yuewen.com"),
    )

    private val JJWXC_SPEC = PlatformDecoderSpec(
        platform = DiscoveryPlatform.JJWXC,
        requireExplicitPlatformField = true,
        allowedBoardChannels = mapOf(
            "romance-month" to "romance",
            "romance-gold-modern" to "romance",
            "romance-finished-modern" to "romance",
            "danmei-month" to "danmei",
            "danmei-gold-urban" to "danmei",
            "danmei-finished-urban" to "danmei",
        ),
        requiredBoardSlugs = setOf("romance-month", "danmei-month"),
        expectedBooksPerBoard = EXPECTED_BOOKS_PER_BOARD,
        allowedCoverHosts = (0..9).map { "i$it-static.jjwxc.net" }.toSet() + "s9-static.jjwxc.net",
    )

    internal fun specFor(platform: DiscoveryPlatform): PlatformDecoderSpec = when (platform) {
        DiscoveryPlatform.QIDIAN -> QIDIAN_SPEC
        DiscoveryPlatform.JJWXC -> JJWXC_SPEC
    }

    fun decodeBoards(
        text: String,
        todayBeijing: LocalDate? = null,
        platform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN,
    ): List<BookBoard> {
        val spec = specFor(platform)
        val snapshot = json.decodeFromString<CatalogSnapshotDto>(text)
        require(snapshot.version == SUPPORTED_VERSION) {
            "Unsupported discovery catalog version: ${snapshot.version}"
        }
        val declaredPlatform = snapshot.platform?.trim()?.takeIf { it.isNotEmpty() }
        if (spec.requireExplicitPlatformField) {
            require(declaredPlatform == spec.platform.id) {
                "Catalog platform mismatch: expected '${spec.platform.id}', got '$declaredPlatform'"
            }
        } else if (declaredPlatform != null) {
            require(declaredPlatform == spec.platform.id) {
                "Catalog platform mismatch: expected '${spec.platform.id}', got '$declaredPlatform'"
            }
        }

        val boards = snapshot.boards.map { board ->
            val expectedChannel = spec.allowedBoardChannels[board.slug]
            require(expectedChannel != null) {
                "Unexpected discovery board slug '${board.slug}' for ${spec.platform.id}"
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
                parseTimestamp(normalizedSourceUpdatedAt, board.slug, "sourceUpdatedAt")
            }
            val normalizedFetchedAt = board.fetchedAt?.trim()?.takeIf { it.isNotEmpty() }
            if (normalizedFetchedAt != null) {
                parseTimestamp(normalizedFetchedAt, board.slug, "fetchedAt")
            }

            require(board.books.size == spec.expectedBooksPerBoard) {
                "Board ${board.slug} must contain exactly ${spec.expectedBooksPerBoard} books, got ${board.books.size}"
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
                val expectedUrl = spec.platform.bookUrl(book.id)
                val resolvedUrl = if (book.url.isNotBlank() && book.url == expectedUrl) {
                    book.url
                } else {
                    expectedUrl
                }
                val safeCover = sanitizeCoverUrl(book.cover, spec.allowedCoverHosts)
                RankedBook(
                    id = book.id,
                    title = book.title,
                    author = book.author,
                    category = book.category,
                    intro = book.intro,
                    cover = safeCover,
                    status = book.status,
                    rank = book.rank,
                    platform = spec.platform,
                    url = resolvedUrl,
                    metricText = book.metricText,
                    wordCount = book.wordCount?.takeIf { it >= 0 },
                    wordCountText = book.wordCountText,
                    favoriteCount = book.favoriteCount?.takeIf { it >= 0 },
                    nutritionCount = book.nutritionCount?.takeIf { it >= 0 },
                    tags = book.tags.map(String::trim).filter(String::isNotEmpty),
                    protagonist = book.protagonist,
                    viewpoint = book.viewpoint,
                    style = book.style,
                    lastChapterUpdatedAt = book.lastChapterUpdatedAt,
                    daoSearch = book.edition(spec.platform),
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
                platform = spec.platform,
                dateMeaning = board.dateMeaning.orEmpty(),
                fetchedAt = normalizedFetchedAt,
            )
        }

        val decodedSlugs = boards.map(BookBoard::slug)
        require(decodedSlugs.distinct().size == decodedSlugs.size) {
            "Duplicate discovery boards in ${spec.platform.id}"
        }
        require(spec.requiredBoardSlugs.all { it in decodedSlugs }) {
            "Missing required discovery boards for ${spec.platform.id}"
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
                    parseTimestamp(it, curr.slug, "sourceUpdatedAt")
                }
                if (currTs != null) {
                    val candTs = cand.sourceUpdatedAt?.takeIf { it.isNotBlank() }?.let {
                        parseTimestamp(it, cand.slug, "sourceUpdatedAt")
                    } ?: return@any true
                    if (candTs.isBefore(currTs)) {
                        return@any true
                    }
                } else {
                    val currFetch = curr.fetchedAt?.takeIf { it.isNotBlank() }?.let {
                        parseTimestamp(it, curr.slug, "fetchedAt")
                    }
                    val candFetch = cand.fetchedAt?.takeIf { it.isNotBlank() }?.let {
                        parseTimestamp(it, cand.slug, "fetchedAt")
                    }
                    if (currFetch != null && candFetch != null && candFetch.isBefore(currFetch)) {
                        return@any true
                    }
                }
            }
            false
        }
    }

    private fun sanitizeCoverUrl(url: String, allowedHosts: Set<String>): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        val parsed = trimmed.toHttpUrlOrNull() ?: return ""
        if (!parsed.isHttps) return ""
        return if (parsed.host.lowercase() in allowedHosts) trimmed else ""
    }

    internal fun parseTimestamp(value: String, slug: String, fieldName: String): Instant {
        val trimmed = value.trim()
        try {
            return OffsetDateTime.parse(trimmed).toInstant()
        } catch (_: DateTimeParseException) {
            // Fall through to naive Beijing timestamp format (e.g. "2026-10-13T10:40:30")
        }
        try {
            return LocalDateTime.parse(trimmed).atZone(BEIJING_ZONE).toInstant()
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("Invalid $fieldName '$value' in board $slug", e)
        }
    }

    private fun parseBoardDate(value: String, slug: String): LocalDate = try {
        LocalDate.parse(value)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("Invalid board date '$value' in board $slug", e)
    }
}

private class PlatformSlot(
    val platform: DiscoveryPlatform,
    val store: DiscoverySnapshotStore,
    val endpointProvider: () -> String,
) {
    val stateMutex = Mutex()
    val refreshControlMutex = Mutex()
    var inFlightRefresh: CompletableDeferred<DiscoveryRefreshOutcome>? = null
    val boardsFlow = MutableStateFlow<List<BookBoard>?>(null)
    var initialized = false
    var hasValidDiskCache = false
}

@Singleton
class DiscoveryRepository internal constructor(
    stores: Map<DiscoveryPlatform, DiscoverySnapshotStore>,
    httpClient: OkHttpClient,
    endpointProviders: Map<DiscoveryPlatform, () -> String>,
    private val preferenceStore: DiscoveryPlatformPreferenceStore? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    internal constructor(
        store: DiscoverySnapshotStore,
        httpClient: OkHttpClient,
        endpointProvider: () -> String,
        clock: () -> Long = System::currentTimeMillis,
    ) : this(
        stores = mapOf(DiscoveryPlatform.QIDIAN to store),
        httpClient = httpClient,
        endpointProviders = mapOf(DiscoveryPlatform.QIDIAN to endpointProvider),
        preferenceStore = null,
        clock = clock,
    )

    @Inject
    constructor(
        @ApplicationContext context: Context,
        httpClient: OkHttpClient,
    ) : this(
        stores = mapOf(
            DiscoveryPlatform.QIDIAN to AtomicFileSnapshotStore(
                context = context,
                cacheFileName = QIDIAN_CACHE_FILE_NAME,
                bundledAssetPath = QIDIAN_BUNDLED_ASSET_PATH,
            ),
            DiscoveryPlatform.JJWXC to AtomicFileSnapshotStore(
                context = context,
                cacheFileName = JJWXC_CACHE_FILE_NAME,
                bundledAssetPath = null,
            ),
        ),
        httpClient = httpClient,
        endpointProviders = mapOf(
            DiscoveryPlatform.QIDIAN to { context.getString(R.string.catalog_endpoint) },
            DiscoveryPlatform.JJWXC to { context.getString(R.string.jjwxc_catalog_endpoint) },
        ),
        preferenceStore = SharedPrefsPlatformPreferenceStore(context),
    )

    private val client: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val slots: Map<DiscoveryPlatform, PlatformSlot> = stores.mapValues { (platform, store) ->
        PlatformSlot(
            platform = platform,
            store = store,
            endpointProvider = endpointProviders[platform] ?: { "" },
        )
    }

    fun isPlatformAvailable(platform: DiscoveryPlatform): Boolean {
        val slot = slots[platform] ?: return false
        if (platform == DiscoveryPlatform.QIDIAN) return true
        return isValidHttpsEndpoint(slot.endpointProvider())
    }

    fun availablePlatforms(): List<DiscoveryPlatform> =
        DiscoveryPlatform.entries.filter(::isPlatformAvailable)

    fun readSavedPlatform(): DiscoveryPlatform {
        val saved = DiscoveryPlatform.fromId(preferenceStore?.readSelectedPlatformId())
        return if (saved != null && isPlatformAvailable(saved)) saved else DiscoveryPlatform.QIDIAN
    }

    fun saveSelectedPlatform(platform: DiscoveryPlatform) {
        if (isPlatformAvailable(platform)) {
            preferenceStore?.writeSelectedPlatformId(platform.id)
        }
    }

    fun observeBoards(platform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN): Flow<List<BookBoard>> = flow {
        val slot = slots[platform] ?: run {
            emit(emptyList())
            return@flow
        }
        loadInitial(slot)
        emitAll(slot.boardsFlow.filterNotNull())
    }.flowOn(Dispatchers.IO)

    suspend fun findRankedBook(compositeOrRawId: String): Pair<BookBoard, RankedBook>? = withContext(Dispatchers.IO) {
        val (platform, rawId) = parseDiscoveryBookKey(compositeOrRawId)
        val slot = slots[platform] ?: return@withContext null
        val boards = loadInitial(slot)
        for (board in boards) {
            val hit = board.books.firstOrNull { it.id == rawId }
            if (hit != null) return@withContext board to hit
        }
        null
    }

    suspend fun refresh(
        force: Boolean = false,
        platform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN,
    ): DiscoveryRefreshOutcome = withContext(Dispatchers.IO) {
        val slot = slots[platform] ?: return@withContext DiscoveryRefreshOutcome.SKIPPED_NO_ENDPOINT
        loadInitial(slot)

        val endpoint = slot.endpointProvider().trim()
        if (!isValidHttpsEndpoint(endpoint)) {
            return@withContext DiscoveryRefreshOutcome.SKIPPED_NO_ENDPOINT
        }

        var leaderDeferred: CompletableDeferred<DiscoveryRefreshOutcome>? = null
        val existingDeferred: CompletableDeferred<DiscoveryRefreshOutcome>? =
            slot.refreshControlMutex.withLock {
                val active = slot.inFlightRefresh
                if (active != null && active.isActive) {
                    active
                } else {
                    val stale = slot.stateMutex.withLock {
                        !slot.hasValidDiskCache || (clock() - slot.store.lastModifiedMillis() >= DISCOVERY_REFRESH_INTERVAL_MS)
                    }
                    if (!force && !stale) {
                        return@withContext DiscoveryRefreshOutcome.SKIPPED_FRESH
                    }
                    CompletableDeferred<DiscoveryRefreshOutcome>().also {
                        slot.inFlightRefresh = it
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
            outcome = executeRefresh(slot, endpoint)
            outcome
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DiscoveryRefreshOutcome.FAILED
        } finally {
            slot.refreshControlMutex.withLock {
                if (slot.inFlightRefresh === deferred) {
                    slot.inFlightRefresh = null
                }
            }
            deferred.complete(outcome)
        }
    }

    private fun todayBeijing(): LocalDate =
        Instant.ofEpochMilli(clock()).atZone(DiscoveryCatalogDecoder.BEIJING_ZONE).toLocalDate()

    private fun isValidHttpsEndpoint(raw: String): Boolean {
        val url = raw.trim().toHttpUrlOrNull() ?: return false
        return url.isHttps
    }

    private suspend fun executeRefresh(slot: PlatformSlot, endpoint: String): DiscoveryRefreshOutcome {
        val raw = fetchBytes(endpoint)
        val fresh = DiscoveryCatalogDecoder.decodeBoards(
            text = raw.decodeToString(),
            todayBeijing = todayBeijing(),
            platform = slot.platform,
        )
        val current = slot.stateMutex.withLock { slot.boardsFlow.value }
        if (current != null && current.isNotEmpty() && DiscoveryCatalogDecoder.hasVersionRegression(current, fresh)) {
            return DiscoveryRefreshOutcome.FAILED
        }

        slot.store.writeCached(raw)
        val changed = slot.stateMutex.withLock {
            val prev = slot.boardsFlow.value
            slot.hasValidDiskCache = true
            slot.boardsFlow.value = fresh
            prev != fresh
        }
        return if (changed) {
            DiscoveryRefreshOutcome.UPDATED
        } else {
            DiscoveryRefreshOutcome.UNCHANGED
        }
    }

    private suspend fun loadInitial(slot: PlatformSlot): List<BookBoard> = slot.stateMutex.withLock {
        if (slot.initialized) {
            return slot.boardsFlow.value.orEmpty()
        }
        val bundled = slot.store.readBundled()?.let { bytes ->
            DiscoveryCatalogDecoder.decodeBoards(
                text = bytes.decodeToString(),
                todayBeijing = null,
                platform = slot.platform,
            )
        }
        val rawCached = runCatching { slot.store.readCached() }.getOrNull()
        val cached = rawCached?.let { bytes ->
            runCatching {
                DiscoveryCatalogDecoder.decodeBoards(
                    text = bytes.decodeToString(),
                    todayBeijing = todayBeijing(),
                    platform = slot.platform,
                )
            }.getOrNull()
        }
        val cachedValid = cached != null &&
            (bundled == null || !DiscoveryCatalogDecoder.hasVersionRegression(bundled, cached))

        val resolved = if (cachedValid) {
            slot.hasValidDiskCache = true
            cached!!
        } else {
            if (rawCached != null) {
                runCatching { slot.store.deleteCached() }
            }
            slot.hasValidDiskCache = false
            bundled.orEmpty()
        }
        slot.initialized = true
        slot.boardsFlow.value = resolved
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

private const val QIDIAN_CACHE_FILE_NAME = "discovery-catalog.json"
private const val QIDIAN_BUNDLED_ASSET_PATH = "qidian/catalog.json"
private const val JJWXC_CACHE_FILE_NAME = "discovery-jjwxc-catalog.json"
internal const val DISCOVERY_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1_000L
private const val MAX_CATALOG_BYTES = 2_000_000
