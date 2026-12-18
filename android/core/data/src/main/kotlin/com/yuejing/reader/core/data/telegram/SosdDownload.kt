package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.drinkless.tdlib.TdApi
import kotlin.math.abs
import kotlin.math.pow

internal suspend fun TdTransport.botDocument(detail: TelegramBotDetail): TelegramBook {
    if (!detail.canDownload) fail(TelegramProblem.BOT_DOWNLOAD)
    val bot = resolveBot(detail.result.chatId)
    val original = request(TdApi.GetMessage(bot.id, detail.messageId))
    if (!original.isBotReply(bot) || original.id != detail.messageId) fail(TelegramProblem.CHANGED)
    // A previous attempt may already have turned the description into a document.
    if (original.content is TdApi.MessageDocument) return original.checkedBook(bot, detail.info)
    val text = (original.content as? TdApi.MessageText)?.text?.text ?: fail(TelegramProblem.CHANGED)
    val data = SosdParser.download(original) ?: fail(TelegramProblem.BOT_DOWNLOAD)
    if (!data.contentEquals(detail.callback) || SosdParser.details(text) != detail.info) fail(TelegramProblem.CHANGED)
    return botUpdates.watch(bot) {
        currentCoroutineContext().ensureActive()
        try {
            val answer = request(TdApi.GetCallbackQueryAnswer(bot.id, original.id, TdApi.CallbackQueryPayloadData(data)))
            if (answer.showAlert || !answer.url.isNullOrBlank()) fail(TelegramProblem.BOT_DOWNLOAD)
        } catch (error: TelegramException) {
            // TDLib's 502 only means the bot didn't acknowledge the button. It may have already
            // posted the file. Keep the same bounded wait and never press the button twice.
            if (error.problem != TelegramProblem.BOT_TIMEOUT) throw error
        }
        // The bot can post a new document replying to the list, or edit this exact description.
        val parents = setOf(detail.result.messageId, detail.startId, original.id) - 0L
        awaitReply(this@botDocument, original.id, parents, original.id) { message ->
            if (message.content !is TdApi.MessageDocument) return@awaitReply null
            if (message.id != original.id && message.replyTo == null) return@awaitReply null
            message.checkedBook(bot, detail.info)
        }
    }
}

private fun TdApi.Message.checkedBook(bot: SosdBot, expected: TelegramBotFile): TelegramBook {
    if (!canBeSaved) fail(TelegramProblem.PROTECTED)
    val book = asBook(bot) ?: fail(TelegramProblem.INVALID_FILE)
    val caption = (content as TdApi.MessageDocument).caption?.text.orEmpty()
    val name = book.name.substringBeforeLast('.')
    val parts = name.split(Regex("""\s*作者\s*[:：]\s*"""), limit = 2)
    if (parts.first().trim().removeSurrounding("《", "》") != expected.title ||
        (parts.size == 2 && parts.last().trim() != expected.author) ||
        book.format != expected.format || !expected.matchesSize(book.bytes) ||
        SosdParser.details(caption) != expected
    ) fail(TelegramProblem.CHANGED)
    return book
}

// The bot rounds its label, e.g. a 966.7 KiB document may be listed as 967KB.
// The actual transfer and import always use TDLib's exact byte count and 64 MiB cap.
private fun TelegramBotFile.matchesSize(bytes: Long): Boolean {
    val number = size.takeWhile { it.isDigit() || it == '.' }
    val amount = number.toDoubleOrNull() ?: return false
    val exponent = when (size.drop(number.length)) {
        "B" -> 0
        "KB" -> 1
        "MB" -> 2
        else -> return false
    }
    val rounding = 0.5 * 0.1.pow(number.substringAfter('.', "").length)
    return listOf(1000.0, 1024.0).any { abs(bytes / it.pow(exponent) - amount) <= rounding }
}
