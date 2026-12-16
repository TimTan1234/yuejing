package com.yuejing.reader.feature.reader

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderProgressSaverTest {
    private val first = ProgressSnapshot(0, 597, 2.1f, false)
    private val next = ProgressSnapshot(0, 916, 3.2f, false)

    @Test fun pauseDuringRelayoutFlushesLastPageOnce() = runBlocking {
        val saved = mutableListOf<ProgressSnapshot>()
        val saver = ReaderProgressSaver(this) { saved.add(it) }
        saver.schedule(first)
        saver.schedule(next)
        // The layout cache is empty and no new viewport has settled.
        val paused = saver.flush()!!
        saver.flush()?.join()
        paused.join()
        assertEquals(listOf(next), saved)
        assertNull(saver.flush())
    }

    @Test fun interruptedFlingReportsOnceBeforePauseFlush() = runBlocking {
        val saved = mutableListOf<ProgressSnapshot>()
        val saver = ReaderProgressSaver(this) { saved.add(it) }
        val motion = ReaderScrollMotion()
        saver.schedule(first)
        motion.record(0f, 68f)
        motion.record(68f, 130f)
        if (motion.shouldReport(restoredProgrammatically = false)) saver.schedule(next)
        saver.flush()!!.join()
        assertEquals(false, motion.shouldReport(restoredProgrammatically = false))
        assertEquals(listOf(next), saved)
    }

    @Test fun olderWriteCannotFinishAfterNewerPosition() = runBlocking {
        val saved = mutableListOf<ProgressSnapshot>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val saver = ReaderProgressSaver(this) {
            if (it == first) {
                started.complete(Unit)
                release.await()
            }
            saved.add(it)
        }
        saver.schedule(first)
        val previous = saver.flush()!!
        started.await()
        saver.schedule(next)
        val latest = saver.flush()!!
        yield()
        assertEquals(emptyList<ProgressSnapshot>(), saved)
        release.complete(Unit)
        previous.join()
        latest.join()
        assertEquals(listOf(first, next), saved)
    }

    @Test fun failedPauseWriteIsRetriedOnStop() = runBlocking {
        var attempts = 0
        val saver = ReaderProgressSaver(this) {
            if (++attempts == 1) throw IOException()
        }
        saver.schedule(first)
        saver.flush()!!.join()
        saver.flush()!!.join()
        assertEquals(2, attempts)
        assertNull(saver.flush())
    }

    @Test fun resetDropsUnwrittenPositionFromPreviousSource() = runBlocking {
        val saved = mutableListOf<ProgressSnapshot>()
        val saver = ReaderProgressSaver(this) { saved.add(it) }
        saver.schedule(first)
        saver.reset()
        assertNull(saver.flush())
        assertEquals(emptyList<ProgressSnapshot>(), saved)
    }
}
