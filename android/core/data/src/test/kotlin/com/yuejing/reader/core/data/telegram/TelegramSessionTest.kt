package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TelegramSessionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val root by lazy { tmp.newFolder("telegram") }
    private val store by lazy { TelegramStore(root, { it.reversed() }, { it.reversed() }) }
    private fun config() = TelegramConfig.create("123", "abc1".repeat(8))
    private fun session(td: TdTransport) = TelegramSession(store, scope, { td }, "device", "Android", "1")

    @After fun shutdown() = scope.cancel()

    @Test fun unconfiguredDoesNotStartTdlib() = runBlocking {
        val session = TelegramSession(store, scope, { error("unexpected client") }, "", "", "")
        session.start()
        assertEquals(TelegramStep.SETUP, session.state.value.step)
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test fun invalidConfigurationRejectedBeforeWriting() = runBlocking {
        expectProblem(TelegramProblem.CONFIGURATION) { TelegramConfig.create("-1", "0".repeat(32)) }
        expectProblem(TelegramProblem.CONFIGURATION) { TelegramConfig.create("1", "bad") }
        assertFalse(config().key.contentEquals(config().key))
    }

    @Test fun startupProvidesDatabaseKeyAndRestoresOnlySameOwner() = runBlocking {
        val c = config()
        val channel = TelegramChannel(-42, "书库")
        store.save(c)
        store.saveChannels(1234, listOf(channel))
        assertFalse(root.resolve("connection").readText().contains(c.apiHash))
        val td = FakeTdTransport(TdApi.AuthorizationStateWaitTdlibParameters()) {
            if (it is TdApi.GetMe) TdApi.User().apply { id = 1234 } else TdApi.Ok()
        }
        val session = session(td)
        session.start()
        val params = assertIs<TdApi.SetTdlibParameters>(td.requests.single())
        assertContentEquals(c.key, params.databaseEncryptionKey)
        assertTrue(params.useMessageDatabase)
        assertFalse(params.useSecretChats)
        assertNotEquals(params.databaseDirectory, params.filesDirectory)
        td.authorization.value = TdApi.AuthorizationStateReady()
        assertEquals(listOf(channel), session.state.value.channels)
        session.start()
        assertEquals(2, td.requests.size)
    }

    @Test fun anotherAccountCannotSeeOldChannels() = runBlocking {
        store.save(config())
        store.saveChannels(44, listOf(TelegramChannel(-42, "旧频道")))
        val td = FakeTdTransport { TdApi.User().apply { id = 55 } }
        val session = session(td)
        session.start()
        assertEquals(TelegramStep.READY, session.state.value.step)
        assertTrue(session.state.value.channels.isEmpty())
        assertTrue(store.load()!!.channels.isEmpty())
        assertEquals(55L, store.load()!!.owner)
    }

    @Test fun loginUsesOnlyCurrentStageAndPreservesPasswordWhitespace() = runBlocking {
        val td = FakeTdTransport(TdApi.AuthorizationStateWaitPhoneNumber()) { TdApi.Ok() }
        val session = session(td)
        session.start(config())
        expectProblem(TelegramProblem.INVALID_PHONE) { session.submit(TelegramStep.PHONE, "123") }
        session.submit(TelegramStep.PHONE, "+1 (234) 567-8901")
        assertEquals("+12345678901", assertIs<TdApi.SetAuthenticationPhoneNumber>(td.requests.single()).phoneNumber)
        td.authorization.value = TdApi.AuthorizationStateWaitCode()
        expectProblem(TelegramProblem.AUTH_REQUIRED) { session.submit(TelegramStep.PHONE, "+12345678901") }
        session.submit(TelegramStep.CODE, "12345")
        assertIs<TdApi.CheckAuthenticationCode>(td.requests.last())
        td.authorization.value = TdApi.AuthorizationStateWaitEmailAddress()
        session.submit(TelegramStep.EMAIL, "test@example.invalid")
        assertIs<TdApi.SetAuthenticationEmailAddress>(td.requests.last())
        td.authorization.value = TdApi.AuthorizationStateWaitEmailCode()
        session.submit(TelegramStep.EMAIL_CODE, "012345")
        assertIs<TdApi.CheckAuthenticationEmailCode>(td.requests.last())
        td.authorization.value = TdApi.AuthorizationStateWaitPassword()
        session.submit(TelegramStep.PASSWORD, " pass ")
        assertEquals(" pass ", assertIs<TdApi.CheckAuthenticationPassword>(td.requests.last()).password)
        td.authorization.value = TdApi.AuthorizationStateWaitRegistration()
        assertEquals(TelegramStep.UNSUPPORTED, session.state.value.step)
    }

    @Test fun failedStartCanRetryWithoutCreatingSecondClient() = runBlocking {
        var attempt = 0
        val td = FakeTdTransport(TdApi.AuthorizationStateWaitTdlibParameters()) {
            if (attempt++ == 0) TdApi.Error(429, "sensitive details") else TdApi.Ok()
        }
        val session = session(td)
        session.start(config())
        assertEquals(TelegramProblem.RATE_LIMIT, session.state.value.problem)
        session.start()
        assertEquals(2, attempt)
        td.authorization.value = TdApi.AuthorizationStateWaitPhoneNumber()
        assertEquals(TelegramStep.PHONE, session.state.value.step)
    }

    @Test fun errorsAreRedactedAndMappingIsSpecific() = runBlocking {
        val td = FakeTdTransport { TdApi.Error(400, "sensitive details") }
        expectProblem(TelegramProblem.REQUEST) { td.request(TdApi.GetMe()) }
        assertEquals(TelegramProblem.INVALID_CODE, TdApi.Error(400, "PHONE_CODE_INVALID").problem())
        assertEquals(TelegramProblem.INVALID_PASSWORD, TdApi.Error(400, "PASSWORD_HASH_INVALID").problem())
        assertEquals(TelegramProblem.RATE_LIMIT, TdApi.Error(429, "wait").problem())
        assertEquals(TelegramProblem.AUTH_REQUIRED, TdApi.Error(401, "expired").problem())
        assertEquals(TelegramProblem.NO_ACCESS, TdApi.Error(403, "denied").problem())
    }

    @Test fun logoutWaitsForClosedAndOnlyClearsOwnDirectory() = runBlocking {
        val book = tmp.newFile("book.txt")
        val td = FakeTdTransport { if (it is TdApi.GetMe) TdApi.User().apply { id = 42 } else TdApi.Ok() }
        val session = session(td)
        session.start(config())
        session.logout()
        assertIs<TdApi.LogOut>(td.requests.last())
        td.authorization.value = TdApi.AuthorizationStateClosing()
        assertTrue(root.exists())
        expectProblem(TelegramProblem.AUTH_REQUIRED) { session.connected() }
        td.authorization.value = TdApi.AuthorizationStateClosed()
        assertFalse(root.exists())
        assertTrue(book.exists())
        assertEquals(TelegramStep.SETUP, session.state.value.step)
        expectProblem(TelegramProblem.AUTH_REQUIRED) { session.updateChannels(td) { emptyList() } }
    }
}
