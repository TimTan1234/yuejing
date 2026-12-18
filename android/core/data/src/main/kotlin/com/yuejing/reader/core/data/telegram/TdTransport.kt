package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class TelegramProblem {
    CONFIGURATION, UNAVAILABLE, TIMEOUT, RATE_LIMIT, INVALID_PHONE, INVALID_CODE, CODE_EXPIRED,
    INVALID_PASSWORD, INVALID_EMAIL, AUTH_REQUIRED, INVALID_CHANNEL, JOIN_FIRST, TOO_MANY_CHANNELS,
    NO_ACCESS, PROTECTED, CHANGED, INVALID_FILE, STORAGE, DOWNLOAD, IMPORT, REQUEST,
    BOT_UNAVAILABLE, BOT_QUERY, BOT_RESPONSE, BOT_TIMEOUT, BOT_DOWNLOAD,
}

/** Never pass raw API errors, exception causes or authentication values to UI or logs. */
class TelegramException(val problem: TelegramProblem) : Exception(problem.name)

internal fun fail(problem: TelegramProblem): Nothing = throw TelegramException(problem)

internal fun TdApi.Error.problem(request: TdApi.Function<*>? = null): TelegramProblem = when {
    code == 429 || message.startsWith("FLOOD_WAIT") -> TelegramProblem.RATE_LIMIT
    code == 502 && request is TdApi.GetCallbackQueryAnswer -> TelegramProblem.BOT_TIMEOUT
    message.startsWith("USERNAME_") && request is TdApi.SearchPublicChat && request.username == SOSD_USERNAME ->
        TelegramProblem.BOT_UNAVAILABLE
    message.startsWith("API_ID_") -> TelegramProblem.CONFIGURATION
    message.startsWith("PHONE_NUMBER_") -> TelegramProblem.INVALID_PHONE
    message == "PHONE_CODE_EXPIRED" -> TelegramProblem.CODE_EXPIRED
    message in setOf("PHONE_CODE_INVALID", "CODE_INVALID", "EMAIL_VERIFY_EXPIRED", "EMAIL_CODE_INVALID") ->
        TelegramProblem.INVALID_CODE
    message == "EMAIL_INVALID" -> TelegramProblem.INVALID_EMAIL
    message == "PASSWORD_HASH_INVALID" -> TelegramProblem.INVALID_PASSWORD
    code == 401 -> TelegramProblem.AUTH_REQUIRED
    code == 403 || message == "CHANNEL_PRIVATE" -> TelegramProblem.NO_ACCESS
    message.startsWith("USERNAME_") || message.startsWith("INVITE_HASH_") -> TelegramProblem.INVALID_CHANNEL
    code == 408 -> TelegramProblem.TIMEOUT
    else -> TelegramProblem.REQUEST
}

internal interface TdTransport {
    val authorization: StateFlow<TdApi.AuthorizationState?>
    val botUpdates: TelegramBotUpdates
    suspend fun <T : TdApi.Object> request(function: TdApi.Function<T>): T
}

/** Loaded only after the user configures this feature. Ignore unrelated chat updates. */
internal class NativeTdTransport : TdTransport {
    override val authorization = MutableStateFlow<TdApi.AuthorizationState?>(null)
    override val botUpdates = TelegramBotUpdates()
    private val client: Client

    init {
        System.loadLibrary("tdjni")
        Client.execute(TdApi.SetLogStream(TdApi.LogStreamEmpty()))
        Client.execute(TdApi.SetLogVerbosityLevel(0))
        client = Client.create({ update ->
            if (update is TdApi.UpdateAuthorizationState) authorization.value = update.authorizationState
            botUpdates.accept(update)
        }, null, null)
    }

    override suspend fun <T : TdApi.Object> request(function: TdApi.Function<T>): T =
        withTimeoutOrNull(25_000) {
            suspendCancellableCoroutine<T> { continuation ->
                client.send(function, { response ->
                    if (!continuation.isActive) return@send
                    if (response is TdApi.Error) {
                        continuation.resumeWithException(TelegramException(response.problem(function)))
                    } else {
                        // TDLib guarantees the result type corresponding to Function<T>.
                        @Suppress("UNCHECKED_CAST")
                        continuation.resume(response as T)
                    }
                }, {
                    continuation.resumeWithException(TelegramException(TelegramProblem.REQUEST))
                })
            }
        } ?: fail(TelegramProblem.TIMEOUT)
}
