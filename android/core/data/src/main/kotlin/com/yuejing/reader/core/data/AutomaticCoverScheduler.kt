package com.yuejing.reader.core.data

import android.content.Context
import com.yuejing.reader.core.database.BookDao
import com.yuejing.reader.core.database.BookFileDao
import com.yuejing.reader.core.database.OnlineBookDao
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Best-effort, process-lifetime cover backfill. Import and reading never wait for this worker. */
class AutomaticCoverScheduler @Inject constructor(
    @ApplicationContext context: Context,
    private val books: BookDao,
    private val files: BookFileDao,
    private val online: OnlineBookDao,
    private val covers: BookshelfCoverRepository,
) {
    private val preferences = context.getSharedPreferences("automatic_cover_attempts_v2", Context.MODE_PRIVATE)
    private val lookupEndpoint = context.getString(R.string.qidian_cover_lookup_endpoint)

    suspend fun run() = coroutineScope {
        val updates = Channel<List<Candidate>>(Channel.CONFLATED)
        launch {
            combine(books.observeBookshelf(), files.observeAll(), online.observeAll()) { shelf, fileRows, onlineRows ->
                val fileById = fileRows.associateBy { it.bookId }
                val onlineById = onlineRows.associateBy { it.bookId }
                shelf.mapNotNull { book ->
                    val file = fileById[book.id]
                    val remote = onlineById[book.id]
                    if (file == null && remote == null) return@mapNotNull null
                    if ((remote?.coverPath ?: file?.coverPath).hasCoverFile()) return@mapNotNull null
                    Candidate(
                        book.id,
                        fingerprint(book.title, book.author, remote?.bookUrl.orEmpty(), remote?.coverUrl.orEmpty(), lookupEndpoint),
                    )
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
                    covers.scrape(due.id, automatic = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ShelfCoverResult.DOWNLOAD_FAILED
                }
                when (result) {
                    ShelfCoverResult.SAVED, ShelfCoverResult.SKIPPED_EXISTING -> {
                        preferences.edit().remove(due.id).apply()
                        // Wait for a fresh shelf snapshot before reconsidering this book.
                        candidates = candidates.filterNot { it.id == due.id }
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

    private fun state(candidate: Candidate): Attempt {
        val parts = preferences.getString(candidate.id, null)?.split(':')
        if (parts?.size != 3 || parts[0] != candidate.fingerprint) return Attempt(0, 0)
        return Attempt(parts[1].toIntOrNull() ?: 0, parts[2].toLongOrNull() ?: 0)
    }

    private fun saveState(candidate: Candidate, attempt: Int, next: Long) {
        preferences.edit().putString(candidate.id, "${candidate.fingerprint}:$attempt:$next").apply()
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

    private data class Candidate(val id: String, val fingerprint: String)
    private data class Attempt(val attempt: Int, val nextAttempt: Long)
}

private const val MISS_RECHECK_MS = 7L * 24 * 60 * 60 * 1000
