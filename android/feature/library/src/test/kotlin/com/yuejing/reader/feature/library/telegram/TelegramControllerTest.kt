package com.yuejing.reader.feature.library.telegram

import com.yuejing.reader.core.data.telegram.TelegramBook
import com.yuejing.reader.core.data.telegram.TelegramBotDetail
import com.yuejing.reader.core.data.telegram.TelegramBotFile
import com.yuejing.reader.core.data.telegram.TelegramBotResult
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
    private val botBook = TelegramBotResult(TelegramBotFile("月海", "明川", "TXT", "120KB"), 100, 5, "fake", 1)
    private var botSearches = 0
    private var botDetails = 0
    private var botDownloads = 0
    private var channelSearches = 0
    private var onBotSearch: suspend () -> Unit = {}
    private var onDetail: suspend () -> Unit = {}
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
            channelSearches++
            onSearch(input)
            return TelegramResults(input, listOf(book), emptyMap(), mapOf(channel.id to 1L), 1)
        }
        override suspend fun searchBot(input: String): List<TelegramBotResult> {
            botSearches++
            onBotSearch()
            return listOf(botBook)
        }
        override suspend fun botDetail(result: TelegramBotResult): TelegramBotDetail {
            botDetails++
            onDetail()
            return TelegramBotDetail(result, result.info, 6, byteArrayOf(1))
        }
        override suspend fun downloadBot(detail: TelegramBotDetail, progress: (TelegramProgress) -> Unit): TelegramImport {
            botDownloads++
            onDownload(progress)
            return TelegramImport("from-bot", false)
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

    @Test fun botIsOffByDefaultAndOnlyReceivesAnExplicitFirstPageSearch() {
        page.edit("月海")
        page.search()
        page.detail(botBook)
        page.downloadBot()
        assertEquals(0, botSearches + botDetails + botDownloads)
        page.setBotEnabled(true)
        assertEquals(0, botSearches)
        page.search()
        assertEquals(botBook, ui.botResults?.single())
        assertEquals(book, ui.results?.books?.single())
        page.search(more = true)
        assertEquals(1, botSearches)
        assertEquals(3, channelSearches)
        assertEquals(botBook, ui.botResults?.single())
        assertEquals(0, botDetails + botDownloads)
    }

    @Test fun noChannelNeededAndDetailAndDownloadRequireSeparateTaps() {
        page.removeChannel(channel.id)
        page.setBotEnabled(true)
        page.edit("月海")
        page.search()
        assertEquals(0, channelSearches)
        assertEquals(botBook, ui.botResults?.single())
        page.downloadBot()
        page.detail(botBook)
        page.detail(botBook)
        assertEquals(1, botDetails)
        assertEquals(0, botDownloads)
        assertEquals(botBook, ui.botDetail?.result)
        page.downloadBot()
        page.downloadBot()
        assertEquals(1, botDownloads)
        assertNull(ui.botDetail)
        assertEquals("from-bot", ui.imported[botBook.key]?.bookId)
    }

    @Test fun eachSourceCanFailWithoutHidingTheOtherSourcesBooks() {
        page.edit("月海")
        page.setBotEnabled(true)
        onBotSearch = { throw TelegramException(TelegramProblem.BOT_TIMEOUT) }
        page.search()
        assertEquals(TelegramProblem.BOT_TIMEOUT, ui.botProblem)
        assertEquals(book, ui.results?.books?.single())
        onBotSearch = {}
        onSearch = { throw TelegramException(TelegramProblem.RATE_LIMIT) }
        page.search()
        assertNull(ui.botProblem)
        assertEquals(TelegramProblem.RATE_LIMIT, ui.problem)
        assertEquals(botBook, ui.botResults?.single())
    }

    @Test fun firstResultIsActionableWhileOtherSourceIsStillPending() {
        page.edit("月海")
        page.setBotEnabled(true)
        onSearch = { awaitCancellation() }
        page.search()
        assertEquals(Operation.SEARCH, ui.operation)
        assertTrue(ui.canPickResult)
        page.detail(ui.botResults!!.single())
        assertEquals(botBook, ui.botDetail?.result)
        page.closeDetail()
        onSearch = {}
        onBotSearch = { awaitCancellation() }
        page.search()
        assertEquals(Operation.SEARCH, ui.operation)
        page.download(ui.results!!.books.single())
        assertEquals("existing", ui.imported[book.key]?.bookId)
        assertFalse(ui.busy)
    }

    @Test fun deselectingSourcesOrEditingClearsResultsAndCannotTriggerOldLinks() {
        page.edit("月海")
        page.setBotEnabled(true)
        page.toggleChannels()
        page.search()
        assertEquals(0, channelSearches)
        page.edit("新书")
        page.detail(botBook)
        assertEquals(0, botDetails)
        page.setBotEnabled(false)
        page.search()
        assertEquals(1, botSearches)
        assertFalse(ui.canSearch)
    }

    @Test fun leavingClearsConsentAndIgnoresLateDetail() {
        val late = CompletableDeferred<Unit>()
        onDetail = { withContext(NonCancellable) { late.await() } }
        page.edit("月海")
        page.setBotEnabled(true)
        page.search()
        page.detail(botBook)
        assertEquals(Operation.DETAIL, ui.operation)
        page.leave()
        late.complete(Unit)
        assertEquals(TelegramUiState(connected.value), ui)
        page.downloadBot()
        assertEquals(0, botDownloads)
    }

    @Test fun cancelledBotTransferCanRetryWithoutOpeningAnotherDetail() {
        page.edit("月海")
        page.setBotEnabled(true)
        page.search()
        page.detail(botBook)
        onDownload = { it(TelegramProgress(100, total = 500)); awaitCancellation() }
        page.downloadBot()
        assertEquals(500L, ui.progress?.total)
        page.cancel()
        assertFalse(ui.busy)
        assertNull(ui.progress)
        assertTrue(ui.imported.isEmpty())
        onDownload = {}
        page.downloadBot()
        assertEquals(1, botDetails)
        assertEquals("from-bot", ui.imported[botBook.key]?.bookId)
    }
}
