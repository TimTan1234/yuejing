package com.yuejing.reader.core.data

import android.content.Context
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.OnlineBookDao
import com.yuejing.reader.core.model.isLocalFile
import com.yuejing.reader.core.model.sourceKindLabels
import com.yuejing.reader.core.model.sourceStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Best-effort, process-lifetime cover and metadata backfill. Import and reading never wait for this worker. */
class AutomaticCoverScheduler @Inject constructor(
    @ApplicationContext context: Context,
    private val books: BookDao,
    private val files: BookFileDao,
    private val online: OnlineBookDao,
    private val insights: DiscoveryInsights,
    private val shelf: BookshelfRepository,
    private val discovery: DiscoveryRepository,
    private val covers: BookshelfCoverRepository,
) {
    private val preferences = context.getSharedPreferences("automatic_cover_attempts_v2", Context.MODE_PRIVATE)
    private val lookupEndpoint = context.getString(R.string.qidian_cover_lookup_endpoint)

    suspend fun run() = coroutineScope {
        launch { trackUpdates() }
        val updates = Channel<List<Candidate>>(Channel.CONFLATED)
        launch {
            combine(
                books.observeBookshelf(), files.observeAll(), online.observeAll(), books.observeMetadataKeys(),
            ) { shelf, fileRows, onlineRows, metadataKeys ->
                val fileById = fileRows.associateBy { it.bookId }
                val onlineById = onlineRows.associateBy { it.bookId }
                val populated = metadataKeys.associateBy { it.bookId }
                buildList {
                    for (book in shelf) {
                        val file = fileById[book.id]
                        val remote = onlineById[book.id]
                        if (file == null && remote == null) continue
                        val url = remote?.bookUrl.orEmpty()
                        if (!(remote?.coverPath ?: file?.coverPath).hasCoverFile()) {
                            // A verified off-board match can arrive after a cover miss. Only that new
                            // information should bypass the cover retry delay for the same title.
                            val matched = populated[book.id]?.takeIf { book.sourceType.isLocalFile }?.let {
                                matchedMobileCover(it.platform, it.platformBookId, it.provider)
                            }
                            val key = fingerprint(book.title, book.author, url, remote?.coverUrl.orEmpty(), lookupEndpoint)
                            add(Candidate(book.id, if (matched == null) key else fingerprint(key, matched.id)))
                        }
                        if (book.id in populated) continue
                        val labels = sourceKindLabels(remote?.kind)
                        if (remote?.intro.isNullOrBlank() || labels.none(::sourceStatus) || labels.all(::sourceStatus)) {
                            add(Candidate(book.id, fingerprint(book.title, book.author, url), metadata = true))
                        }
                    }
                }
            }.distinctUntilChanged().collect { updates.send(it) }
        }
        var candidates = updates.receive()
        while (true) {
            // Drain shelf changes before selecting another book.
            while (true) candidates = updates.tryReceive().getOrNull() ?: break
            val now = System.currentTimeMillis()
            val due = candidates.firstOrNull { state(it).nextAttempt <= now }
            if (due != null) {
                val previous = state(due)
                val result = try {
                    if (due.metadata) covers.fetchMetadata(due.id)
                    else covers.scrape(due.id, automatic = true)
                } catch (e: CancellationException) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    ShelfCoverResult.DOWNLOAD_FAILED
                } catch (_: Exception) {
                    ShelfCoverResult.DOWNLOAD_FAILED
                }
                when (result) {
                    ShelfCoverResult.SAVED, ShelfCoverResult.SKIPPED_EXISTING -> {
                        preferences.edit().remove(due.key).apply()
                        // Wait for a fresh shelf snapshot before reconsidering this book.
                        candidates = candidates.filterNot { it == due }
                    }
                    ShelfCoverResult.NOT_FOUND, ShelfCoverResult.INVALID_LINK ->
                        saveState(due, 0, System.currentTimeMillis() + MISS_RECHECK_MS)
                    ShelfCoverResult.DOWNLOAD_FAILED, ShelfCoverResult.BOOK_UNAVAILABLE -> {
                        val attempt = (previous.attempt + 1).coerceAtMost(7)
                        val wait = (15L * 60 * 1000 * (1L shl (attempt - 1))).coerceAtMost(24L * 60 * 60 * 1000)
                        saveState(due, attempt, System.currentTimeMillis() + wait)
                    }
                }
                delay(300)
                continue
            }
            val next = candidates.minOfOrNull { state(it).nextAttempt } ?: Long.MAX_VALUE
            val wait = if (next == Long.MAX_VALUE) null else (next - now).coerceAtLeast(1)
            val update = if (wait == null) updates.receive() else withTimeoutOrNull(wait) { updates.receive() }
            if (update != null) candidates = update
        }
    }

    private suspend fun trackUpdates() {
        val days = kotlinx.coroutines.flow.flow {
            while (true) {
                val now = System.currentTimeMillis()
                emit(now / DAY_MS)
                delay(DAY_MS - now % DAY_MS)
            }
        }
        val active = shelf.platformKeys(discovery, ongoingOnly = true)
        combine(active, days, insights.sessionRevision) { keys, day, _ ->
            (if (insights.connected) keys.values.toSet() else emptySet()) to day
        }.distinctUntilChanged().collect { (keys, day) ->
            try {
                insights.track(keys, day)
            } catch (e: CancellationException) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
            } catch (_: Exception) {
                // Daily estimates are optional. Never interrupt cover or metadata retries.
            }
        }
    }

    private fun state(candidate: Candidate): Attempt {
        val parts = preferences.getString(candidate.key, null)?.split(':')
        if (parts?.size != 3 || parts[0] != candidate.fingerprint) return Attempt(0, 0)
        return Attempt(parts[1].toIntOrNull() ?: 0, parts[2].toLongOrNull() ?: 0)
    }

    private fun saveState(candidate: Candidate, attempt: Int, next: Long) {
        preferences.edit().putString(candidate.key, "${candidate.fingerprint}:$attempt:$next").apply()
    }

    private fun fingerprint(vararg values: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        values.forEach { value ->
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update(
                byteArrayOf(
                    (bytes.size ushr 24).toByte(),
                    (bytes.size ushr 16).toByte(),
                    (bytes.size ushr 8).toByte(),
                    bytes.size.toByte(),
                ),
            )
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private data class Candidate(val id: String, val fingerprint: String, val metadata: Boolean = false) {
        val key = if (metadata) "metadata:$id" else id
    }
    private data class Attempt(val attempt: Int, val nextAttempt: Long)
}

private const val MISS_RECHECK_MS = 7L * 24 * 60 * 60 * 1000

private const val DAY_MS = 86_400_000L
internal fun completedStatus(status: String?) =
    sourceKindLabels(status).any { it in setOf("完结", "已完结", "完本", "已完本", "已完成") }
