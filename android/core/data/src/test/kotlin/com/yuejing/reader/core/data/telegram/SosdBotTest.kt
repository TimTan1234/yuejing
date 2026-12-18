package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal fun botChat() = TdApi.Chat().apply {
    id = testBot
    type = TdApi.ChatTypePrivate(testBot)
}

internal fun botUser() = TdApi.User().apply {
    id = testBot
    type = TdApi.UserTypeBot()
    usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("SosdBot") }
}

internal fun TdApi.Message.replyTo(id: Long) = apply {
    replyTo = TdApi.MessageReplyToMessage().apply {
        chatId = testBot
        messageId = id
    }
}

internal fun sent(id: Long) = TdApi.Message().apply {
    chatId = testBot
    this.id = id
    isOutgoing = true
}

internal fun botClient(
    chat: TdApi.Chat = botChat(),
    user: TdApi.User = botUser(),
    timeout: Long = 1_000,
    respond: suspend TelegramBotUpdates.(TdApi.Function<*>) -> TdApi.Object,
): FakeTdTransport {
    val inbox = TelegramBotUpdates(timeout)
    return FakeTdTransport(botUpdates = inbox) {
        when (it) {
            is TdApi.SearchPublicChat -> {
                assertEquals("sosdbot", it.username)
                chat
            }
            is TdApi.GetChat -> {
                assertEquals(testBot, it.chatId)
                chat
            }
            is TdApi.GetUser -> {
                assertEquals(testBot, it.userId)
                user
            }
            else -> inbox.respond(it)
        }
    }
}

class SosdBotTest {
    private val result = SosdParser.results(botText(), "月海")!!.single()

    @Test fun sendsPlainBookNameAndHandlesReplyBeforeSendConfirmation() = runBlocking {
        val td = botClient { req ->
            val request = assertIs<TdApi.SendMessage>(req)
            assertEquals(testBot, request.chatId)
            val body = assertIs<TdApi.InputMessageText>(request.inputMessageContent)
            assertEquals("月海", body.text.text)
            assertFalse(body.clearDraft)
            assertTrue(body.linkPreviewOptions?.isDisabled == true)
            accept(TdApi.UpdateNewMessage(botText().replyTo(101)))
            accept(TdApi.UpdateMessageSendSucceeded(sent(101), -8))
            sent(-8).apply { sendingState = TdApi.MessageSendingStatePending() }
        }
        assertEquals(result.info, td.searchBot("  月海  ").single().info)
        assertEquals(3, td.requests.size)
    }

    @Test fun unsolicitedAndStaleRepliesCannotBecomeResults() = runBlocking {
        val td = botClient {
            for (message in listOf(
                botText(id = 200).apply { chatId++ }, botText(id = 201).apply { senderId = TdApi.MessageSenderUser(1) },
                botText(id = 202).apply { isOutgoing = true }, botText(id = 203).replyTo(90),
                botText(id = 90), botText(id = 204).apply { viaBotUserId = 1 },
                botText(text = testList.replace("月海", "云山"), id = 205),
            )) accept(TdApi.UpdateNewMessage(message))
            accept(TdApi.UpdateNewMessage(botText().replyTo(101)))
            sent(101)
        }
        assertEquals(102L, td.searchBot("月海").single().messageId)
    }

    @Test fun readsEditsOnlyOfRepliesObservedInThisRequest() = runBlocking {
        val td = botClient { request ->
            when (request) {
                is TdApi.SendMessage -> {
                    accept(TdApi.UpdateMessageContent(testBot, 66, TdApi.MessageText()))
                    accept(TdApi.UpdateNewMessage(botText("等待中", emptyList())))
                    accept(TdApi.UpdateMessageEdited(testBot, 102, 100, null))
                    sent(101)
                }
                is TdApi.GetMessage -> {
                    assertEquals(102L, request.messageId)
                    botText()
                }
                else -> error("unexpected action")
            }
        }
        assertEquals(result.info, td.searchBot("月海").single().info)
    }

    @Test fun rejectsCommandsLinksAndMultilineBeforeNetwork() = runBlocking {
        val td = botClient { error("unexpected action") }
        for (input in listOf(" ", "a".repeat(101), "/start test", "月海\n/start", "@somebot", testLink, "t.me/other")) {
            expectProblem(TelegramProblem.BOT_QUERY) { td.searchBot(input) }
        }
        assertTrue(td.requests.isEmpty())
    }

    @Test fun noMessagesToOtherUsersGroupsFlaggedPaidOrBlockedBots() = runBlocking {
        for (user in listOf(
            botUser().apply { type = TdApi.UserTypeRegular() },
            botUser().apply { usernames = TdApi.Usernames().apply { activeUsernames = arrayOf("otherbot") } },
            botUser().apply { paidMessageStarCount = 1 },
            botUser().apply { verificationStatus = TdApi.VerificationStatus(true, true, false, 0) },
        )) {
            val td = botClient(user = user) { error("unexpected action") }
            expectProblem(TelegramProblem.BOT_UNAVAILABLE) { td.searchBot("月海") }
        }
        for (chat in listOf(
            botChat().apply { type = TdApi.ChatTypeSupergroup(1, true) },
            botChat().apply { blockList = TdApi.BlockListMain() },
        )) {
            val td = botClient(chat = chat) { error("unexpected action") }
            expectProblem(TelegramProblem.BOT_UNAVAILABLE) { td.searchBot("月海") }
        }
        val td = botClient(chat = botChat().apply { hasProtectedContent = true }) { error("unexpected action") }
        expectProblem(TelegramProblem.PROTECTED) { td.searchBot("月海") }
    }

    @Test fun failedSendForThisTemporaryIdSurfacesRateLimitWithoutResend() = runBlocking {
        val td = botClient {
            accept(TdApi.UpdateMessageSendFailed(sent(0), -99, TdApi.Error(401, "unrelated")))
            accept(TdApi.UpdateMessageSendFailed(sent(0), -1, TdApi.Error(429, "sensitive")))
            sent(-1).apply { sendingState = TdApi.MessageSendingStatePending() }
        }
        expectProblem(TelegramProblem.RATE_LIMIT) { td.searchBot("月海") }
        assertEquals(1, td.requests.count { it is TdApi.SendMessage })
    }

    @Test fun cancellationReleasesInboxAndDoesNotReplayLateReplies() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val td = botClient(timeout = 100) {
            started.complete(Unit)
            sent(101)
        }
        val first = launch { td.searchBot("月海") }
        started.await()
        first.cancelAndJoin()
        td.botUpdates.accept(TdApi.UpdateNewMessage(botText()))
        expectProblem(TelegramProblem.BOT_TIMEOUT) { td.searchBot("月海") }
        expectProblem(TelegramProblem.BOT_TIMEOUT) { td.searchBot("月海") }
    }

    @Test fun detailCanReplyToTheOriginalResultAndDoesNotDownload() = runBlocking {
        val td = botClient { request ->
            when (request) {
                is TdApi.GetMessage -> botText()
                is TdApi.SendBotStartMessage -> {
                    assertEquals(testBot, request.botUserId)
                    assertEquals(testBot, request.chatId)
                    assertEquals(result.parameter, request.parameter)
                    accept(TdApi.UpdateNewMessage(botDetails().replyTo(102)))
                    sent(103)
                }
                else -> error("unexpected action")
            }
        }
        val detail = td.botDetail(result)
        assertEquals(testInfo, detail.info)
        assertTrue(detail.canDownload)
        assertEquals(1, td.requests.count { it is TdApi.SendBotStartMessage })
    }

    @Test fun editedLinkCannotTriggerStart() = runBlocking {
        val td = botClient { request ->
            assertIs<TdApi.GetMessage>(request)
            botText(links = listOf("TXT" to testLink + "edited"))
        }
        expectProblem(TelegramProblem.CHANGED) { td.botDetail(result) }
    }

    @Test fun differentAuthorOrVersionIsRejected() = runBlocking {
        for (different in listOf("明川", "月海", "967KB", "TXT", "27.2万字")) {
            val td = botClient { request ->
                when (request) {
                    is TdApi.GetMessage -> botText()
                    is TdApi.SendBotStartMessage -> {
                        val replace = when (different) {
                            "967KB" -> "3MB"
                            "TXT" -> "EPUB"
                            "27.2万字" -> "1万字"
                            else -> "另一"
                        }
                        accept(TdApi.UpdateNewMessage(botText(testDetails.replace(different, replace), emptyList(), 104)))
                        sent(103)
                    }
                    else -> error("unexpected action")
                }
            }
            expectProblem(TelegramProblem.CHANGED) { td.botDetail(result) }
        }
    }
}
