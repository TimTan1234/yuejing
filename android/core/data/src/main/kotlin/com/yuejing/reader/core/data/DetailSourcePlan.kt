package com.yuejing.reader.core.data

import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One gate per detail search. Cancelling its collector also cancels the paused search. */
class DetailSearchGate {
    private val resume = Channel<Unit>(Channel.CONFLATED)
    /** Set while another name is searched: the first search waits, so "continue" belongs to this one. */
    @Volatile internal var inner: DetailSearchGate? = null
    fun continueAll() { (inner ?: this).resume.trySend(Unit) }
    internal suspend fun awaitContinuation() = resume.receive()
}

internal fun searchStages(count: Int, proven: Int): List<IntRange> {
    val first = proven.coerceIn(0, minOf(4, count))
    return listOf(0, first, first + 10, first + 40, count).map { minOf(count, it) }
        .distinct().zipWithNext { a, b -> a until b }
}

@Serializable
internal data class SourceHistory(
    val searches: Int = 0, val hits: Int = 0, val latency: Long = 0,
    val catalogs: Int = 0, val validCatalogs: Int = 0,
    val chapters: Int = 0, val validChapters: Int = 0,
    val failures: Int = 0, val lastSuccess: Long = 0, val selections: Int = 0,
) {
    fun rank(now: Long): Int {
        val recent = lastSuccess > 0 && now - lastSuccess in 0..30L * 86_400_000
        return (if (recent) 20 else 0) + minOf(selections, 3) * 10 +
            25 * hits / maxOf(1, searches) + 25 * validCatalogs / maxOf(1, catalogs) +
            30 * validChapters / maxOf(1, chapters) - 25 * failures.coerceAtMost(6) -
            (latency / 500).coerceAtMost(20).toInt()
    }
}

internal class SourceHistoryStore(private val prefs: SharedPreferences?) {
    fun read(id: String): SourceHistory = prefs?.getString(id, null)?.let {
        runCatching { Json.decodeFromString<SourceHistory>(it) }.getOrNull()
    } ?: SourceHistory()

    @Synchronized
    fun searches(samples: Map<String, Pair<Boolean?, Long>>) {
        val edit = prefs?.edit() ?: return
        samples.forEach { (id, sample) ->
            val (hit, elapsed) = sample
            val old = read(id)
            val next = old.copy(searches = old.searches + 1, hits = old.hits + if (hit == true) 1 else 0,
                latency = if (old.searches == 0) elapsed else (old.latency * 3 + elapsed) / 4,
                // No matching novel doesn't mean the source is broken.
                failures = when (hit) { null -> old.failures + 1; true -> 0; false -> old.failures },
                lastSuccess = if (hit == true) System.currentTimeMillis() else old.lastSuccess)
            edit.putString(id, Json.encodeToString(next))
        }
        edit.apply()
    }

    @Synchronized
    private fun record(id: String, chapter: Boolean, success: Boolean, selected: Boolean) {
        if (prefs == null) return
        val old = read(id)
        val delta = if (success) 1 else 0
        val next = old.copy(
            catalogs = old.catalogs + if (chapter) 0 else 1,
            validCatalogs = old.validCatalogs + if (chapter) 0 else delta,
            chapters = old.chapters + if (chapter) 1 else 0,
            validChapters = old.validChapters + if (chapter) delta else 0,
            selections = old.selections + if (selected) delta else 0,
            failures = if (success) 0 else old.failures + 1,
            lastSuccess = if (success) System.currentTimeMillis() else old.lastSuccess,
        )
        prefs.edit().putString(id, Json.encodeToString(next)).apply()
    }

    suspend fun <T> track(id: String, chapter: Boolean = false, selected: Boolean = false, call: suspend () -> T): T {
        val result = try { call() } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            record(id, chapter, false, selected)
            throw error
        }
        record(id, chapter, true, selected)
        return result
    }
}
