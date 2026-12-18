package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.drinkless.tdlib.TdApi
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal val testChannel = TelegramChannel(-11, "书库")

internal fun documentMessage(
    name: String = "书名.txt",
    channel: TelegramChannel = testChannel,
    messageId: Long = 100,
    fileId: Int = 1,
    unique: String = "remote-$fileId",
    bytes: Long = 1234,
): TdApi.Message = TdApi.Message().apply {
    id = messageId
    chatId = channel.id
    isChannelPost = true
    canBeSaved = true
    val file = TdApi.File().apply {
        id = fileId
        size = bytes
        local = TdApi.LocalFile().apply { canBeDownloaded = true }
        remote = TdApi.RemoteFile().apply { uniqueId = unique }
    }
    content = TdApi.MessageDocument(TdApi.Document(name, "", null, null, file), null)
}

class TelegramSearchTest {
    private val channels = listOf(testChannel, TelegramChannel(-22, "书库二"), TelegramChannel(-33, "书库三"))
    private fun chat() = TdApi.Chat().apply {
        id = testChannel.id
        type = TdApi.ChatTypeSupergroup(42, true)
        title = testChannel.title
    }

    @Test fun publicLinksAndUsernameUseOnlySearchPublicChat() = runBlocking {
        val td = FakeTdTransport {
            assertEquals("books", assertIs<TdApi.SearchPublicChat>(it).username)
            chat()
        }
        for (link in listOf("@books", "books", "https://t.me/books", "t.me/s/books/123", "t.me/books/")) {
            assertEquals(testChannel, td.resolveChannel(link))
        }
        assertEquals(5, td.requests.size)
    }

    @Test fun rejectsForeignHostsBotCommandsAndPhoneLinksBeforeNetwork() = runBlocking {
        val td = FakeTdTransport { error("network") }
        for (link in listOf("http://t.me/books", "https://t.me.evil/books", "https://t.me@evil/books",
            "https://t.me/books?start=payload", "t.me/+123456789", "t.me/%2fbooks", "t.me/c/123/456")) {
            expectProblem(TelegramProblem.INVALID_CHANNEL) { td.resolveChannel(link) }
        }
    }

    @Test fun refusesBotGroupAndProtectedChannel() = runBlocking {
        expectProblem(TelegramProblem.INVALID_CHANNEL) {
            FakeTdTransport { chat().apply { type = TdApi.ChatTypePrivate() } }.resolveChannel("books")
        }
        expectProblem(TelegramProblem.INVALID_CHANNEL) {
            FakeTdTransport { chat().apply { type = TdApi.ChatTypeSupergroup(42, false) } }.resolveChannel("books")
        }
        expectProblem(TelegramProblem.PROTECTED) {
            FakeTdTransport { chat().apply { hasProtectedContent = true } }.resolveChannel("books")
        }
    }

    @Test fun privateRequiresRealMembershipNoJoinAndNoTokenInChannel() = runBlocking {
        var access = 5
        var member = false
        val td = FakeTdTransport { request ->
            when (request) {
                is TdApi.CheckChatInviteLink -> TdApi.ChatInviteLinkInfo().apply {
                    chatId = testChannel.id
                    accessibleFor = access
                }
                is TdApi.GetChat -> chat()
                is TdApi.GetSupergroup -> TdApi.Supergroup().apply {
                    status = if (member) TdApi.ChatMemberStatusMember() else TdApi.ChatMemberStatusLeft()
                }
                else -> error("unexpected operation")
            }
        }
        val invite = "https://t.me/+example_FAKE"
        expectProblem(TelegramProblem.JOIN_FIRST) { td.resolveChannel(invite) }
        access = 0
        expectProblem(TelegramProblem.JOIN_FIRST) { td.resolveChannel(invite) }
        member = true
        val saved = td.resolveChannel(invite)
        assertEquals(testChannel.copy(requiresMembership = true), saved)
        member = false
        expectProblem(TelegramProblem.JOIN_FIRST) { td.searchBooks(listOf(saved), "书名") }
    }

    @Test fun channelsAreUniqueAndBounded() = runBlocking {
        val list = (1L..8L).map { TelegramChannel(-it, "name") }
        assertEquals(8, list.adding(list.first().copy(title = "new")).size)
        expectProblem(TelegramProblem.TOO_MANY_CHANNELS) { list.adding(testChannel) }
    }

    @Test fun dropsUnsupportedAndUnsaveableDocuments() {
        for (name in listOf("a.pdf", "a.txt.exe", "../a.txt", "a\\b.epub", "a\u202Etxt.txt", ".epub")) {
            assertNull(documentMessage(name).asBook(testChannel))
        }
        assertNull(documentMessage(bytes = 0).asBook(testChannel))
        assertNull(documentMessage(bytes = MAX_BOOK_BYTES + 1).asBook(testChannel))
        assertNull(documentMessage().apply { canBeSaved = false }.asBook(testChannel))
        assertNull(documentMessage().apply { autoDeleteIn = 2.0 }.asBook(testChannel))
        assertNull(documentMessage().apply { content = TdApi.MessageText() }.asBook(testChannel))
        assertNull(documentMessage().asBook(channels[1]))
        assertEquals("EPUB", documentMessage("书名.EPub").asBook(testChannel)?.format)
    }

    @Test fun ranksExactTitleAndDeduplicatesOnlySameFileAcrossChannels() = runBlocking {
        val td = FakeTdTransport { request ->
            val search = assertIs<TdApi.SearchChatMessages>(request)
            assertIs<TdApi.SearchMessagesFilterDocument>(search.filter)
            assertEquals("书名", search.query)
            val messages = if (search.chatId == testChannel.id) {
                arrayOf(documentMessage("合集.txt"), documentMessage("《书名》作者甲.txt", fileId = 2))
            } else {
                arrayOf(documentMessage("书名.epub", channels[1], fileId = 3),
                    documentMessage("合集.txt", channels[1], fileId = 4, unique = "remote-1"),
                    documentMessage("书名.epub", channels[1], fileId = 5))
            }
            TdApi.FoundChatMessages(messages.size, messages, 0)
        }
        val results = td.searchBooks(channels.take(2), " 书名 ")
        assertEquals(listOf(3, 5, 2, 1), results.books.map { it.fileId })
        assertFalse(results.hasMore)
    }

    @Test fun paginationUsesPerChannelCursorAndStopsRepeatedCursor() = runBlocking {
        val td = FakeTdTransport {
            val search = assertIs<TdApi.SearchChatMessages>(it)
            when {
                search.chatId == channels[1].id -> TdApi.Error(403, "unavailable")
                search.fromMessageId == 0L -> TdApi.FoundChatMessages(2, emptyArray(), 55)
                else -> {
                    assertEquals(55L, search.fromMessageId)
                    TdApi.FoundChatMessages(2, arrayOf(documentMessage()), 55)
                }
            }
        }
        val first = td.searchBooks(channels.take(2), "书名")
        assertTrue(first.hasMore)
        assertEquals(TelegramProblem.NO_ACCESS, first.failures[channels[1].id])
        val second = td.searchBooks(channels.take(2), "书名", first)
        assertFalse(second.hasMore)
        assertEquals(3, td.requests.size)
        assertEquals(1, second.books.size)
        expectProblem(TelegramProblem.REQUEST) { td.searchBooks(channels.take(2), "其他", first) }
    }

    @Test fun failedSearchIsNotAnEmptySuccessAndRateLimitStopsLaterChannels() = runBlocking {
        val td = FakeTdTransport { TdApi.Error(429, "wait") }
        expectProblem(TelegramProblem.RATE_LIMIT) { td.searchBooks(channels, "书名") }
        assertEquals(2, td.requests.size)
        val empty = FakeTdTransport { TdApi.FoundChatMessages(0, emptyArray(), 0) }
        assertTrue(empty.searchBooks(channels, "书名").books.isEmpty())
    }

    @Test fun cancellationStopsTheNextBatch() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val td = FakeTdTransport {
            ready.complete(Unit)
            awaitCancellation()
        }
        val job = launch { td.searchBooks(channels, "书名") }
        ready.await()
        yield()
        job.cancelAndJoin()
        assertTrue(td.requests.size in 1..2)
    }
}
