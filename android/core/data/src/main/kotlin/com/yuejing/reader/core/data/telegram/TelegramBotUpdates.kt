package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicReference

/** A short-lived inbox for a single verified bot. Never buffer updates from other chats. */
internal class TelegramBotUpdates(private val timeoutMs: Long = 25_000) {
    private class Inbox(val chatId: Long, val updates: Channel<TdApi.Update> = Channel(32))
    private val active = AtomicReference<Inbox?>()

    fun accept(update: TdApi.Object) {
        val inbox = active.get() ?: return
        if (update !is TdApi.Update) return
        val chat = when (update) {
            is TdApi.UpdateNewMessage -> update.message.chatId
            is TdApi.UpdateMessageSendSucceeded -> update.message.chatId
            is TdApi.UpdateMessageSendFailed -> update.message.chatId
            is TdApi.UpdateMessageContent -> update.chatId
            is TdApi.UpdateMessageEdited -> update.chatId
            is TdApi.UpdateAuthorizationState -> {
                if (update.authorizationState !is TdApi.AuthorizationStateReady) {
                    inbox.updates.close(TelegramException(TelegramProblem.AUTH_REQUIRED))
                }
                return
            }
            else -> return
        }
        if (chat == inbox.chatId && inbox.updates.trySend(update).isFailure) {
            inbox.updates.close(TelegramException(TelegramProblem.BOT_RESPONSE))
        }
    }

    // Subscribe before sending, since the reply can arrive before TDLib completes a request.
    suspend fun <T : Any> watch(bot: SosdBot, action: suspend BotReplies.() -> T): T {
        val inbox = Inbox(bot.id)
        if (!active.compareAndSet(null, inbox)) fail(TelegramProblem.REQUEST)
        try {
            return withTimeoutOrNull(timeoutMs) { BotReplies(bot, inbox.updates).action() }
                ?: fail(TelegramProblem.BOT_TIMEOUT)
        } finally {
            active.compareAndSet(inbox, null)
            inbox.updates.cancel()
        }
    }
}

internal class BotReplies(private val bot: SosdBot, private val updates: Channel<TdApi.Update>) {
    private val chatId get() = bot.id
    private val early = ArrayDeque<TdApi.Update>()

    suspend fun sentId(sent: TdApi.Message): Long {
        if (sent.chatId != chatId || !sent.isOutgoing) fail(TelegramProblem.BOT_RESPONSE)
        when (val state = sent.sendingState) {
            null -> return sent.id.takeIf { it > 0 } ?: fail(TelegramProblem.REQUEST)
            is TdApi.MessageSendingStateFailed -> fail(state.error.problem())
        }
        while (early.size < 32) {
            currentCoroutineContext().ensureActive()
            when (val update = updates.receive()) {
                is TdApi.UpdateMessageSendSucceeded -> if (update.oldMessageId == sent.id) {
                    return update.message.id.takeIf { it > 0 } ?: fail(TelegramProblem.REQUEST)
                }
                is TdApi.UpdateMessageSendFailed -> if (update.oldMessageId == sent.id) fail(update.error.problem())
                else -> early.addLast(update)
            }
        }
        fail(TelegramProblem.BOT_RESPONSE)
    }

    suspend fun <T : Any> awaitReply(
        td: TdTransport,
        after: Long,
        replyTo: Set<Long>,
        editableId: Long? = null,
        match: (TdApi.Message) -> T?,
    ): T {
        val observed = mutableSetOf<Long>()
        if (editableId != null) observed.add(editableId)
        while (true) {
            currentCoroutineContext().ensureActive()
            val update = early.removeFirstOrNull() ?: updates.receive()
            val message = if (update is TdApi.UpdateNewMessage) {
                update.message.takeIf { it.id > after } ?: continue
            } else {
                val id = when (update) {
                    is TdApi.UpdateMessageContent -> update.messageId
                    is TdApi.UpdateMessageEdited -> update.messageId
                    else -> continue
                }
                if (id !in observed) continue
                td.request(TdApi.GetMessage(chatId, id)).takeIf { it.id == id } ?: continue
            }
            if (!message.isBotReply(bot)) continue
            val reply = message.replyTo
            if (reply != null && (reply !is TdApi.MessageReplyToMessage ||
                    reply.chatId != chatId || reply.messageId !in replyTo)) continue
            observed.add(message.id)
            match(message)?.let { return it }
        }
    }
}
