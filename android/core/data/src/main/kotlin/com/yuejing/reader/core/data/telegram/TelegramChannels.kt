package com.yuejing.reader.core.data.telegram

import org.drinkless.tdlib.TdApi

private val publicName = Regex("""[a-zA-Z][a-zA-Z0-9_]{3,31}""")
private val publicLink = Regex("""(?i)(?:https://)?t\.me/(?:s/)?([a-z][a-z0-9_]{3,31})(?:/\d+)?/?""")
private val inviteLink = Regex("""(?i)(?:https://)?t\.me/(?:\+|joinchat/)([a-z0-9_-]{8,128})/?""")

/** Accept only exact Telegram paths. Never follow arbitrary URLs or pass them to an external browser. */
internal suspend fun TdTransport.resolveChannel(input: String): TelegramChannel {
    val value = input.trim()
    val invite = inviteLink.matchEntire(value)?.groupValues?.get(1)
    val chat = if (invite != null) {
        // t.me/+<phone number> is a contact link, not an invitation.
        if (invite.all(Char::isDigit)) fail(TelegramProblem.INVALID_CHANNEL)
        val info = request(TdApi.CheckChatInviteLink("https://t.me/+$invite"))
        if (info.chatId == 0L || info.accessibleFor != 0) fail(TelegramProblem.JOIN_FIRST)
        request(TdApi.GetChat(info.chatId))
    } else {
        val username = publicLink.matchEntire(value)?.groupValues?.get(1)
            ?: value.removePrefix("@").takeIf { publicName.matches(it) }
            ?: fail(TelegramProblem.INVALID_CHANNEL)
        request(TdApi.SearchPublicChat(username))
    }
    return checkedChannel(chat, invite != null)
}

internal suspend fun TdTransport.checkMembership(channel: TelegramChannel) {
    if (channel.requiresMembership) {
        checkedChannel(request(TdApi.GetChat(channel.id)), true)
    }
}

private suspend fun TdTransport.checkedChannel(chat: TdApi.Chat, requiresMembership: Boolean): TelegramChannel {
    val type = chat.type as? TdApi.ChatTypeSupergroup ?: fail(TelegramProblem.INVALID_CHANNEL)
    if (!type.isChannel || chat.id == 0L) fail(TelegramProblem.INVALID_CHANNEL)
    if (requiresMembership && !request(TdApi.GetSupergroup(type.supergroupId)).status.isMember()) {
        fail(TelegramProblem.JOIN_FIRST)
    }
    if (chat.hasProtectedContent) fail(TelegramProblem.PROTECTED)
    return TelegramChannel(chat.id, chat.title, requiresMembership)
}

private fun TdApi.ChatMemberStatus.isMember(): Boolean = when (this) {
    is TdApi.ChatMemberStatusMember, is TdApi.ChatMemberStatusAdministrator -> true
    is TdApi.ChatMemberStatusCreator -> isMember
    is TdApi.ChatMemberStatusRestricted -> isMember
    else -> false
}

internal fun List<TelegramChannel>.adding(channel: TelegramChannel): List<TelegramChannel> {
    val others = filterNot { it.id == channel.id }
    if (others.size >= 8) fail(TelegramProblem.TOO_MANY_CHANNELS)
    return others + channel
}
