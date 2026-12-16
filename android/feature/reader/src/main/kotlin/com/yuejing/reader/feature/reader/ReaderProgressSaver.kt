package com.yuejing.reader.feature.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ProgressSnapshot(
    val chapterIndex: Int,
    val charOffset: Int,
    val progressPercent: Float,
    val finished: Boolean,
)

/** Main-thread confined. Keep the last displayed position even while pagination has no pages. */
internal class ReaderProgressSaver(
    private val scope: CoroutineScope,
    private val write: suspend (ProgressSnapshot) -> Unit,
) {
    private val writes = Mutex()
    private var pending: ProgressSnapshot? = null
    private var debounce: Job? = null

    fun schedule(snapshot: ProgressSnapshot) {
        pending = snapshot
        debounce?.cancel()
        debounce = scope.launch {
            delay(500L)
            persist(snapshot)
        }
    }

    fun flush(): Job? {
        val snapshot = pending ?: return null
        debounce?.cancel()
        // A navigation pop can clear the ViewModel before Room finishes the transaction.
        return scope.launch(NonCancellable) { persist(snapshot) }
    }

    fun reset() {
        debounce?.cancel()
        pending = null
    }

    private suspend fun persist(snapshot: ProgressSnapshot) = writes.withLock {
        if (pending !== snapshot) return@withLock
        try {
            write(snapshot)
            if (pending === snapshot) pending = null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Keep the pending position for the next lifecycle flush.
        }
    }
}
