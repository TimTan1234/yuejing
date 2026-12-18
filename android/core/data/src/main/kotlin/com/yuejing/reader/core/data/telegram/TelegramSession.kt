package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.util.Locale

enum class TelegramStep {
    SETUP, CONNECTING, PHONE, CODE, EMAIL, EMAIL_CODE, PASSWORD, READY, CLOSING, UNSUPPORTED, FAILED,
}

data class TelegramConnection(
    val step: TelegramStep,
    val channels: List<TelegramChannel> = emptyList(),
    val problem: TelegramProblem? = null,
)

internal fun loginRequest(step: TelegramStep, input: String): TdApi.Function<TdApi.Ok> {
    val value = input.trim()
    return when (step) {
        TelegramStep.PHONE -> {
            val number = value.replace(Regex("""[\s()-]"""), "")
            if (!Regex("""\+[1-9]\d{5,14}""").matches(number)) fail(TelegramProblem.INVALID_PHONE)
            TdApi.SetAuthenticationPhoneNumber(number, null)
        }
        TelegramStep.CODE -> TdApi.CheckAuthenticationCode(value)
        TelegramStep.EMAIL -> TdApi.SetAuthenticationEmailAddress(value)
        TelegramStep.EMAIL_CODE -> TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(value))
        TelegramStep.PASSWORD -> TdApi.CheckAuthenticationPassword(input)
        else -> fail(TelegramProblem.AUTH_REQUIRED)
    }
}

/** Only this class creates/tears down TDLib. Never reuse the database until the native client is closed. */
internal class TelegramSession(
    private val store: TelegramStore,
    private val scope: CoroutineScope,
    private val createClient: () -> TdTransport,
    private val deviceModel: String,
    private val systemVersion: String,
    private val appVersion: String,
) {
    private val lock = Mutex()
    private val mutable = MutableStateFlow(TelegramConnection(TelegramStep.CONNECTING))
    val state = mutable.asStateFlow()
    private var client: TdTransport? = null
    private var owner = 0L

    suspend fun start(config: TelegramConfig? = null) = lock.withLock {
        if (client != null && state.value.step != TelegramStep.FAILED) return@withLock
        mutable.value = TelegramConnection(TelegramStep.CONNECTING)
        try {
            if (config != null) store.save(config)
            if (store.load() == null) {
                mutable.value = TelegramConnection(TelegramStep.SETUP)
                return@withLock
            }
            val current = client
            if (current == null) {
                store.prepare()
                val td = createClient()
                client = td
                scope.launch { observe(td) }
            } else {
                handle(current, current.authorization.value ?: fail(TelegramProblem.TIMEOUT))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: LinkageError) {
            failed(TelegramProblem.UNAVAILABLE)
        } catch (e: Exception) {
            failed((e as? TelegramException)?.problem ?: TelegramProblem.STORAGE)
        }
    }

    private fun failed(problem: TelegramProblem) {
        mutable.value = TelegramConnection(TelegramStep.FAILED, problem = problem)
    }

    private suspend fun observe(td: TdTransport) {
        if (withTimeoutOrNull(25_000) { td.authorization.filterNotNull().first() } == null) {
            lock.withLock { if (client === td) failed(TelegramProblem.TIMEOUT) }
        }
        td.authorization.filterNotNull().first { auth ->
            lock.withLock {
                if (client !== td) return@withLock
                try {
                    handle(td, auth)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed((e as? TelegramException)?.problem ?: TelegramProblem.STORAGE)
                }
            }
            auth is TdApi.AuthorizationStateClosed
        }
    }

    private suspend fun handle(td: TdTransport, auth: TdApi.AuthorizationState) {
        val step = when (auth) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val config = store.load() ?: fail(TelegramProblem.CONFIGURATION)
                td.request(TdApi.SetTdlibParameters().apply {
                    apiId = config.apiId
                    apiHash = config.apiHash
                    databaseDirectory = store.database.absolutePath
                    filesDirectory = store.downloads.absolutePath
                    databaseEncryptionKey = config.key
                    useFileDatabase = true
                    useChatInfoDatabase = true
                    useMessageDatabase = true // required by searchChatMessages
                    systemLanguageCode = Locale.getDefault().toLanguageTag()
                    deviceModel = this@TelegramSession.deviceModel
                    systemVersion = this@TelegramSession.systemVersion
                    applicationVersion = appVersion
                })
                TelegramStep.CONNECTING
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> TelegramStep.PHONE
            is TdApi.AuthorizationStateWaitCode -> TelegramStep.CODE
            is TdApi.AuthorizationStateWaitEmailAddress -> TelegramStep.EMAIL
            is TdApi.AuthorizationStateWaitEmailCode -> TelegramStep.EMAIL_CODE
            is TdApi.AuthorizationStateWaitPassword -> TelegramStep.PASSWORD
            is TdApi.AuthorizationStateReady -> {
                val config = store.load() ?: fail(TelegramProblem.CONFIGURATION)
                owner = td.request(TdApi.GetMe()).id.takeIf { it > 0 } ?: fail(TelegramProblem.AUTH_REQUIRED)
                if (owner != config.owner) store.saveChannels(owner, emptyList())
                val channels = if (owner == config.owner) config.channels else emptyList()
                mutable.value = TelegramConnection(TelegramStep.READY, channels)
                return
            }
            is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing -> TelegramStep.CLOSING
            is TdApi.AuthorizationStateClosed -> {
                client = null
                owner = 0
                store.clear()
                TelegramStep.SETUP
            }
            else -> TelegramStep.UNSUPPORTED
        }
        mutable.value = TelegramConnection(step)
    }

    suspend fun submit(step: TelegramStep, input: String) {
        val td = lock.withLock {
            client?.takeIf { state.value.step == step } ?: fail(TelegramProblem.AUTH_REQUIRED)
        }
        td.request(loginRequest(step, input))
    }

    suspend fun logout() {
        val td = lock.withLock {
            client ?: run {
                store.clear()
                mutable.value = TelegramConnection(TelegramStep.SETUP)
                return
            }
        }
        if (td.authorization.value is TdApi.AuthorizationStateReady) {
            td.request(TdApi.LogOut())
        } else {
            // Abort an incomplete login, where no user session is available to log out.
            td.request(TdApi.Destroy())
        }
    }

    suspend fun connected(): TdTransport = lock.withLock {
        client?.takeIf { it.authorization.value is TdApi.AuthorizationStateReady && state.value.step == TelegramStep.READY }
            ?: fail(TelegramProblem.AUTH_REQUIRED)
    }

    suspend fun updateChannels(td: TdTransport, change: (List<TelegramChannel>) -> List<TelegramChannel>) {
        lock.withLock {
            if (td !== client || state.value.step != TelegramStep.READY) fail(TelegramProblem.AUTH_REQUIRED)
            val updated = change(state.value.channels)
            store.saveChannels(owner, updated)
            mutable.value = state.value.copy(channels = updated)
        }
    }
}
