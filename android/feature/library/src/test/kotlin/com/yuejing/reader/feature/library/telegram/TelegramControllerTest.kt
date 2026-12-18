package com.yuejing.reader.feature.library.telegram

import com.yuejing.reader.core.data.telegram.TelegramBook
import com.yuejing.reader.core.data.telegram.TelegramChannel
import com.yuejing.reader.core.data.telegram.TelegramConnection
import com.yuejing.reader.core.data.telegram.TelegramException
import com.yuejing.reader.core.data.telegram.TelegramImport
import com.yuejing.reader.core.data.telegram.TelegramLibrary
import com.yuejing.reader.core.data.telegram.TelegramProblem
import com.yuejing.reader.core.data.telegram.TelegramProgress
import com.yuejing.reader.core.data.telegram.TelegramResults
import com.yuejing.reader.core.data.telegram.TelegramStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramControllerTest {
    private val channel = TelegramChannel(-1, "频道")
    private val book = TelegramBook(channel, 42, "示例.txt", 300, 4, "file")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val connected = MutableStateFlow(TelegramConnection(TelegramStep.READY, listOf(channel)))
    private var onSearch: suspend (String) -> Unit = {}
    private var onDownload: suspend ((TelegramProgress) -> Unit) -> Unit = {}
    private val fake = object : TelegramLibrary {
        override val connection = connected
        override suspend fun open() = Unit
        override suspend fun configure(id: String, hash: String) = Unit
        override suspend fun authenticate(step: TelegramStep, input: String) = Unit
        override suspend fun addChannel(input: String) = Unit
        override suspend fun removeChannel(channelId: Long) {
            connected.value = TelegramConnection(TelegramStep.READY)
        }
        override suspend fun logout() {
            connected.value = TelegramConnection(TelegramStep.SETUP)
        }
        override suspend fun postLink(book: TelegramBook) = "https://t.me/example/1"
        override suspend fun search(input: String, previous: TelegramResults?): TelegramResults {
            onSearch(input)
            return TelegramResults(input, listOf(book), emptyMap(), emptyMap(), 1)
        }
        override suspend fun download(book: TelegramBook, progress: (TelegramProgress) -> Unit): TelegramImport {
            onDownload(progress)
            return TelegramImport("existing", true)
        }
    }
    private val page = TelegramController(fake, scope)
    private val ui get() = page.state.value

    @After fun after() = scope.cancel()

    @Test fun editingDuringSearchDropsLateOldCompletion() {
        val late = CompletableDeferred<Unit>()
        val next = CompletableDeferred<Unit>()
        onSearch = { query ->
            if (query == "first") withContext(NonCancellable) { late.await() } else next.await()
        }
        page.edit("first")
        page.search()
        page.edit("second")
        page.search()
        late.complete(Unit)
        assertNull(ui.results)
        assertEquals(Operation.SEARCH, ui.operation)
        next.complete(Unit)
        assertEquals("second", ui.results?.query)
        assertFalse(ui.busy)
    }

    @Test fun blankSearchNoChannelAndRepeatedTapCannotStartRequests() {
        var calls = 0
        onSearch = { calls++; awaitCancellation() }
        page.search()
        assertEquals(0, calls)
        page.edit("山")
        page.search()
        page.search()
        assertEquals(1, calls)
        page.cancel()
        page.removeChannel(channel.id)
        page.search()
        assertEquals(1, calls)
    }

    @Test fun cancellingADownloadStopsFutureProgressAndDoesNotShowAsImported() {
        lateinit var late: (TelegramProgress) -> Unit
        onDownload = {
            late = it
            it(TelegramProgress(20))
            awaitCancellation()
        }
        page.download(book)
        assertEquals(20L, ui.progress?.bytes)
        page.leave()
        late(TelegramProgress(100))
        assertNull(ui.progress)
        assertFalse(ui.busy)
        assertTrue(ui.imported.isEmpty())
    }

    @Test fun failureCanRetryAndReusedBookKeepsOriginalId() {
        onDownload = { throw TelegramException(TelegramProblem.TIMEOUT) }
        page.download(book)
        assertEquals(TelegramProblem.TIMEOUT, ui.problem)
        assertFalse(ui.busy)
        onDownload = { it(TelegramProgress(300, importing = true)) }
        page.download(book)
        assertNull(ui.problem)
        assertEquals(TelegramImport("existing", true), ui.imported[book.key])
    }

    @Test fun changingChannelsInvalidatesResults() {
        page.edit("示例")
        page.search()
        assertEquals(book, ui.results?.books?.single())
        page.removeChannel(channel.id)
        assertNull(ui.results)
        assertTrue(ui.connection.channels.isEmpty())
    }

    @Test fun logoutPurgesQueryResultsAndIdentifiers() {
        page.edit("示例")
        page.search()
        page.download(book)
        page.post(book)
        page.logout()
        assertEquals(TelegramUiState(TelegramConnection(TelegramStep.SETUP)), ui)
    }

    @Test fun authLossDuringTransferCancelsIt() {
        var cancelled = false
        onDownload = {
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        page.download(book)
        connected.value = TelegramConnection(TelegramStep.CLOSING)
        assertTrue(cancelled)
        assertEquals(TelegramUiState(TelegramConnection(TelegramStep.CLOSING)), ui)
    }
}
