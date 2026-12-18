package com.yuejing.reader.core.data.telegram

import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import kotlin.test.assertEquals

internal class FakeTdTransport(
    initial: TdApi.AuthorizationState = TdApi.AuthorizationStateReady(),
    override val botUpdates: TelegramBotUpdates = TelegramBotUpdates(),
    private val respond: suspend (TdApi.Function<*>) -> TdApi.Object,
) : TdTransport {
    override val authorization = MutableStateFlow<TdApi.AuthorizationState?>(initial)
    val requests = mutableListOf<TdApi.Function<*>>()

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T : TdApi.Object> request(function: TdApi.Function<T>): T {
        requests.add(function)
        val result = respond(function)
        if (result is TdApi.Error) fail(result.problem(function))
        return result as T
    }
}

internal suspend fun expectProblem(problem: TelegramProblem, action: suspend () -> Unit) {
    try {
        action()
        throw AssertionError("Expected $problem")
    } catch (e: TelegramException) {
        assertEquals(problem, e.problem)
        assertEquals(problem.name, e.message)
    }
}
