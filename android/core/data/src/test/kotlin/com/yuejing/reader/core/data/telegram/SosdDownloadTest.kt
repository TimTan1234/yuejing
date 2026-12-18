package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun botAttachment(
    name: String = "月海 作者：明川.txt",
    bytes: Long = 989_900,
    caption: String = testDetails,
    id: Long = 105,
): TdApi.Message = documentMessage(name, messageId = id, bytes = bytes).apply {
    chatId = testBot
    isChannelPost = false
    senderId = TdApi.MessageSenderUser(testBot)
    (content as TdApi.MessageDocument).caption = TdApi.FormattedText(caption, emptyArray())
}.replyTo(102)

class SosdDownloadTest {
    private val result = SosdParser.results(botText(), "月海")!!.single()
    private val detail = TelegramBotDetail(result, testInfo, 104, byteArrayOf(1, 2))

    private fun client(
        message: TdApi.Message = botAttachment(),
        original: TdApi.Message = botDetails(),
        answer: TdApi.CallbackQueryAnswer = TdApi.CallbackQueryAnswer("", false, ""),
    ) = botClient { req ->
        when (req) {
            is TdApi.GetMessage -> original
            is TdApi.GetCallbackQueryAnswer -> {
                assertEquals(testBot, req.chatId)
                assertEquals(detail.messageId, req.messageId)
                assertContentEquals(byteArrayOf(1, 2), assertIs<TdApi.CallbackQueryPayloadData>(req.payload).data)
                accept(TdApi.UpdateNewMessage(message))
                answer
            }
            else -> error("unexpected action")
        }
    }

    @Test fun acceptsTheSelectedDocumentWithRoundedSizeAndOriginalListReply() = runBlocking {
        val td = client()
        val book = td.botDocument(detail)
        assertEquals("月海 作者：明川.txt", book.name)
        assertEquals(989_900L, book.bytes)
        assertEquals(1, td.requests.count { it is TdApi.GetCallbackQueryAnswer })
        assertNull(botAttachment().asBook(TelegramChannel(testBot, "同名")))
        assertNull(documentMessage().asBook(SosdBot(testChannel.id, testBot)))
    }

    @Test fun editedDescriptionCanBecomeAnAttachmentBeforeCallbackReturns() = runBlocking {
        val document = botAttachment(id = detail.messageId)
        var edited = false
        val td = botClient { req ->
            when (req) {
                is TdApi.GetMessage -> if (edited) document else botDetails()
                is TdApi.GetCallbackQueryAnswer -> {
                    edited = true
                    accept(TdApi.UpdateMessageContent(testBot, detail.messageId, document.content))
                    TdApi.CallbackQueryAnswer("", false, "")
                }
                else -> error("unexpected action")
            }
        }
        val book = td.botDocument(detail)
        assertEquals(detail.messageId, book.messageId)
        assertEquals(book, td.botDocument(detail))
        assertEquals(1, td.requests.count { it is TdApi.GetCallbackQueryAnswer })
    }

    @Test fun changedOrMissingDownloadButtonNeverGetsClicked() = runBlocking {
        val changed = client(original = botDetails().keyboard(
            button("下载", TdApi.InlineKeyboardButtonTypeCallback(byteArrayOf(9))),
        ))
        expectProblem(TelegramProblem.CHANGED) { changed.botDocument(detail) }
        val external = client(original = botDetails().keyboard(button("下载", TdApi.InlineKeyboardButtonTypeUrl(testLink))))
        expectProblem(TelegramProblem.BOT_DOWNLOAD) { external.botDocument(detail) }
        assertTrue((changed.requests + external.requests).none { it is TdApi.GetCallbackQueryAnswer })
    }

    @Test fun answersWithLinksOrAlertsNeverContinueToFileDownload() = runBlocking {
        for (answer in listOf(TdApi.CallbackQueryAnswer("需确认", true, ""),
            TdApi.CallbackQueryAnswer("", false, "https://example.org"))) {
            expectProblem(TelegramProblem.BOT_DOWNLOAD) { client(answer = answer).botDocument(detail) }
        }
    }

    @Test fun missingCallbackAcknowledgementDoesNotDiscardAnAlreadyDeliveredDocument() = runBlocking {
        for (code in listOf(502, 429, 403)) {
            val td = botClient { req ->
                when (req) {
                    is TdApi.GetMessage -> botDetails()
                    is TdApi.GetCallbackQueryAnswer -> {
                        accept(TdApi.UpdateNewMessage(botAttachment()))
                        TdApi.Error(code, "untrusted")
                    }
                    else -> error("unexpected action")
                }
            }
            when (code) {
                502 -> assertEquals(105L, td.botDocument(detail).messageId)
                429 -> expectProblem(TelegramProblem.RATE_LIMIT) { td.botDocument(detail) }
                403 -> expectProblem(TelegramProblem.NO_ACCESS) { td.botDocument(detail) }
            }
            assertEquals(1, td.requests.count { it is TdApi.GetCallbackQueryAnswer })
        }
    }

    @Test fun wrongFilenameAuthorSizeFormatOrCaptionCannotSubstituteAnotherBook() = runBlocking {
        for (message in listOf(
            botAttachment("别的书.txt"), botAttachment("月海 作者：另一人.txt"), botAttachment("月海.epub"),
            botAttachment(bytes = 42), botAttachment(caption = ""), botAttachment(caption = testDetails.replace("111", "112")),
        )) {
            expectProblem(TelegramProblem.CHANGED) { client(message).botDocument(detail) }
        }
    }

    @Test fun rejectsUnsaveableOrUnsupportedAttachments() = runBlocking {
        expectProblem(TelegramProblem.PROTECTED) {
            client(botAttachment().apply { canBeSaved = false }).botDocument(detail)
        }
        for (bad in listOf(botAttachment("月海.pdf"), botAttachment(bytes = MAX_BOOK_BYTES + 1), botAttachment("../月海.txt"))) {
            expectProblem(TelegramProblem.INVALID_FILE) { client(bad).botDocument(detail) }
        }
    }

    @Test fun wrongChatReplyTargetOrSenderCannotTriggerImport() = runBlocking {
        val td = botClient(timeout = 100) { req ->
            when (req) {
                is TdApi.GetMessage -> botDetails()
                is TdApi.GetCallbackQueryAnswer -> {
                    accept(TdApi.UpdateNewMessage(botAttachment().replyTo(500)))
                    accept(TdApi.UpdateNewMessage(botAttachment().apply { replyTo = null }))
                    accept(TdApi.UpdateNewMessage(botAttachment().apply { chatId++ }))
                    accept(TdApi.UpdateNewMessage(botAttachment().apply { senderId = TdApi.MessageSenderUser(99) }))
                    accept(TdApi.UpdateNewMessage(botAttachment(id = 99)))
                    TdApi.CallbackQueryAnswer("", false, "")
                }
                else -> error("unexpected action")
            }
        }
        expectProblem(TelegramProblem.BOT_TIMEOUT) { td.botDocument(detail) }
    }
}
