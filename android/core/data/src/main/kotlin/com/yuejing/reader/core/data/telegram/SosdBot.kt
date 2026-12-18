package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.drinkless.tdlib.TdApi

internal const val SOSD_USERNAME = "sosdbot"
private val invalidQuery = Regex("""(?i)[\p{Cc}\p{Cf}]|://|(?:^|\s)(?:www\.|t\.me/|telegram\.me/|/|@)""")

internal data class SosdBot(override val id: Long, val userId: Long) : TelegramSource {
    override val title = "@$SOSD_USERNAME"
}

class TelegramBotDetail(
    val result: TelegramBotResult,
    val info: TelegramBotFile,
    internal val messageId: Long,
    internal val callback: ByteArray?,
    internal val startId: Long = 0L,
) {
    val canDownload get() = callback != null
}

internal suspend fun TdTransport.resolveBot(expectedChat: Long? = null): SosdBot {
    if (authorization.value !is TdApi.AuthorizationStateReady) fail(TelegramProblem.AUTH_REQUIRED)
    val chat = if (expectedChat == null) request(TdApi.SearchPublicChat(SOSD_USERNAME)) else request(TdApi.GetChat(expectedChat))
    val type = chat.type as? TdApi.ChatTypePrivate ?: fail(TelegramProblem.BOT_UNAVAILABLE)
    if (chat.id == 0L || type.userId <= 0L || chat.blockList != null ||
        (expectedChat != null && expectedChat != chat.id)
    ) fail(TelegramProblem.BOT_UNAVAILABLE)
    if (chat.hasProtectedContent) fail(TelegramProblem.PROTECTED)
    val user = request(TdApi.GetUser(type.userId))
    if (user.id != type.userId || user.type !is TdApi.UserTypeBot ||
        user.usernames?.activeUsernames.orEmpty().none { it.equals(SOSD_USERNAME, ignoreCase = true) } ||
        user.paidMessageStarCount > 0 || user.restrictionInfo != null ||
        user.verificationStatus?.isScam == true || user.verificationStatus?.isFake == true
    ) fail(TelegramProblem.BOT_UNAVAILABLE)
    return SosdBot(chat.id, type.userId)
}

internal fun TdApi.Message.isBotReply(bot: SosdBot): Boolean =
    chatId == bot.id && id > 0 && !isChannelPost && !isOutgoing &&
        (senderId as? TdApi.MessageSenderUser)?.userId == bot.userId &&
        viaBotUserId == 0L && forwardInfo == null && schedulingState == null && sendingState == null &&
        selfDestructType == null && autoDeleteIn <= 0 && restrictionInfo == null

internal suspend fun TdTransport.searchBot(input: String): List<TelegramBotResult> {
    val query = input.trim()
    if (query.length !in 1..100 || invalidQuery.containsMatchIn(query)) fail(TelegramProblem.BOT_QUERY)
    val bot = resolveBot()
    return botUpdates.watch(bot) {
        val text = TdApi.InputMessageText(
            TdApi.FormattedText(query, emptyArray()), TdApi.LinkPreviewOptions(true, "", false, false, false), false,
        )
        currentCoroutineContext().ensureActive()
        val sent = sentId(request(TdApi.SendMessage(bot.id, null, null, null, null, text)))
        awaitReply(this@searchBot, sent, setOf(sent)) { SosdParser.results(it, query) }
    }
}

internal suspend fun TdTransport.botDetail(result: TelegramBotResult): TelegramBotDetail {
    val bot = resolveBot(result.chatId)
    // Re-read the actual entity rather than accepting an arbitrary parameter supplied by the UI.
    val original = request(TdApi.GetMessage(bot.id, result.messageId))
    if (!original.isBotReply(bot) || original.id != result.messageId ||
        SosdParser.results(original).orEmpty().none { it.info == result.info && it.parameter == result.parameter }
    ) fail(TelegramProblem.CHANGED)
    return botUpdates.watch(bot) {
        currentCoroutineContext().ensureActive()
        val start = sentId(request(TdApi.SendBotStartMessage(bot.userId, bot.id, result.parameter)))
        awaitReply(this@botDetail, start, setOf(start, result.messageId)) { message ->
            val text = (message.content as? TdApi.MessageText)?.text?.text ?: return@awaitReply null
            val info = SosdParser.details(text) ?: return@awaitReply null
            val selected = result.info
            if (info.title != selected.title || (selected.author.isNotEmpty() && info.author != selected.author) ||
                info.format != selected.format || info.size != selected.size ||
                (selected.words.isNotEmpty() && selected.words != info.words)
            ) fail(TelegramProblem.CHANGED)
            TelegramBotDetail(result, info, message.id, SosdParser.download(message), start)
        }
    }
}
