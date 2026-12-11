package com.yuejing.reader.core.data

import android.content.Context
import android.util.AtomicFile
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

internal interface DiscoverySnapshotStore {
    fun readCached(): ByteArray?
    fun lastModifiedMillis(): Long
    fun writeCached(bytes: ByteArray)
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
    private val EXPECTED_BOARD_SLUGS = setOf(
        "hotsales",
        "yuepiao",
        "pubnewbook",
        "female-hotsales",
        "female-yuepiao",
        "female-newsign",
    )

    fun decodeBoards(text: String): List<BookBoard> {
        val snapshot = json.decodeFromString<CatalogSnapshotDto>(text)
        require(snapshot.version == SUPPORTED_VERSION) {
            "Unsupported discovery catalog version: ${snapshot.version}"
        }
        val boards = snapshot.boards.map { board ->
            require(board.books.isNotEmpty()) { "Board ${board.slug} has no books" }
            val books = board.books.map { book ->
                require(book.id.isNotEmpty() && book.id.all { it in '0'..'9' }) {
                    "Invalid book id '${book.id}' in board ${board.slug}"
                }
                RankedBook(
                    id = book.id,
                    title = book.title,
                    author = book.author,
                    category = book.category,
                    intro = book.intro,
                    cover = book.cover.takeIf { it.startsWith("https://") }.orEmpty(),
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
            )
        }
        require(
            boards.size == EXPECTED_BOARD_SLUGS.size &&
                boards.map(BookBoard::slug).toSet() == EXPECTED_BOARD_SLUGS,
        ) {
            "Missing or unexpected discovery boards"
        }
        return boards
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
    private val refreshMutex = Mutex()
    private val _boards = MutableStateFlow<List<BookBoard>?>(null)
    private var hasValidDiskCache = false

    fun observeBoards(): Flow<List<BookBoard>> = flow {
        val initial = loadInitial()
        emit(initial)
        val refreshed = refreshIfNeeded()
        if (refreshed != null && refreshed != initial) {
            emit(refreshed)
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun loadInitial(): List<BookBoard> = stateMutex.withLock {
        _boards.value?.let { return it }
        val cached = runCatching {
            store.readCached()?.let { DiscoveryCatalogDecoder.decodeBoards(it.decodeToString()) }
        }.getOrNull()
        val resolved = if (cached != null) {
            hasValidDiskCache = true
            cached
        } else {
            DiscoveryCatalogDecoder.decodeBoards(store.readBundled().decodeToString())
        }
        _boards.value = resolved
        resolved
    }

    private suspend fun refreshIfNeeded(): List<BookBoard>? = refreshMutex.withLock {
        val endpoint = endpointProvider()
        if (!endpoint.startsWith("https://")) return@withLock null
        val stale = stateMutex.withLock {
            !hasValidDiskCache || (clock() - store.lastModifiedMillis() >= DISCOVERY_REFRESH_INTERVAL_MS)
        }
        if (!stale) return@withLock null

        return@withLock try {
            val raw = fetchBytes(endpoint)
            val fresh = DiscoveryCatalogDecoder.decodeBoards(raw.decodeToString())
            store.writeCached(raw)
            stateMutex.withLock {
                hasValidDiskCache = true
                _boards.value = fresh
            }
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Retain the previous valid snapshot when network or validation fails.
            null
        }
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
internal const val DISCOVERY_REFRESH_INTERVAL_MS = 86_400_000L
private const val MAX_CATALOG_BYTES = 2_000_000
