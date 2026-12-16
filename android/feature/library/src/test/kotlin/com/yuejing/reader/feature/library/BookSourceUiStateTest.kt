package com.yuejing.reader.feature.library

import com.yuejing.reader.core.data.SourceBatchCheckProgress
import com.yuejing.reader.core.model.BookSourceItem
import com.yuejing.reader.core.model.SourceCheckInfo
import com.yuejing.reader.core.model.SourceCheckStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSourceUiStateTest {

    private fun item(
        id: String,
        name: String = "源 $id",
        enabled: Boolean = true,
        supported: Boolean = true,
        status: SourceCheckStatus = SourceCheckStatus.UNCHECKED,
        searchLatencyMs: Long? = null,
        group: String? = null,
    ): BookSourceItem = BookSourceItem(
        id = id,
        name = name,
        url = "https://$id.example.com",
        group = group,
        enabled = enabled,
        supported = supported,
        hasJs = false,
        subscriptionId = null,
        weight = 0,
        checkInfo = SourceCheckInfo(
            status = status,
            searchLatencyMs = searchLatencyMs,
        ),
    )

    @Test
    fun `filters by status and sorts stably by search latency with nulls last`() {
        val sources = listOf(
            item("a", status = SourceCheckStatus.OK, searchLatencyMs = 300L),
            item("b", status = SourceCheckStatus.PARTIAL, searchLatencyMs = 150L),
            item("c", status = SourceCheckStatus.OK, searchLatencyMs = 150L),
            item("d", status = SourceCheckStatus.SUSPECT, searchLatencyMs = null),
            item("e", status = SourceCheckStatus.INVALID, searchLatencyMs = null),
            item("f", status = SourceCheckStatus.UNCHECKED, enabled = false),
        )

        val base = BookSourceUiState(sources = sources)
        assertEquals(listOf("a", "c"), base.copy(filter = SourceFilter.Normal).filteredSources.map { it.id })
        assertEquals(listOf("b", "d", "e"), base.copy(filter = SourceFilter.Abnormal).filteredSources.map { it.id })
        assertEquals(listOf("e"), base.copy(filter = SourceFilter.Invalid).filteredSources.map { it.id })

        val sorted = base.copy(sortOrder = SourceSortOrder.SEARCH_LATENCY_ASC).filteredSources.map { it.id }
        // b (150) before c (150) preserves original order; a (300); then nulls d, e, f in original order
        assertEquals(listOf("b", "c", "a", "d", "e", "f"), sorted)
    }

    @Test
    fun `check scopes and disableable invalid candidates respect selection and active filters`() {
        val sources = listOf(
            item("ok", enabled = true, status = SourceCheckStatus.OK, group = "精品"),
            item("partial", enabled = true, status = SourceCheckStatus.PARTIAL, group = "精品"),
            item("suspect", enabled = false, status = SourceCheckStatus.SUSPECT, group = "备用"),
            item("invalid_on", enabled = true, status = SourceCheckStatus.INVALID, group = "精品"),
            item("invalid_off", enabled = false, status = SourceCheckStatus.INVALID, group = "精品"),
            item("invalid_other_group", enabled = true, status = SourceCheckStatus.INVALID, group = "备用"),
        )
        val state = BookSourceUiState(
            sources = sources,
            selectedIds = setOf("ok", "suspect"),
            filter = SourceFilter.Group("精品"),
        )

        assertEquals(6, state.targetIdsFor(SourceCheckScope.ALL).size)
        assertEquals(listOf("ok", "partial", "invalid_on", "invalid_other_group"), state.targetIdsFor(SourceCheckScope.ENABLED))
        assertEquals(listOf("ok", "suspect"), state.targetIdsFor(SourceCheckScope.SELECTED))
        assertEquals(
            listOf("partial", "suspect", "invalid_on", "invalid_off", "invalid_other_group"),
            state.targetIdsFor(SourceCheckScope.ABNORMAL),
        )
        // Only enabled, supported, INVALID sources within current filter (Group "精品")
        assertEquals(listOf("invalid_on"), state.disableableInvalidIdsInFiltered)
    }

    @Test
    fun `cancel waits for old batch to exit before allowing restart and ignores out-of-order progress`() = runBlocking {
        val sources = (1..10).map { item("s$it") }
        val stateFlow = MutableStateFlow(BookSourceUiState(sources = sources))
        val batchAStarted = CompletableDeferred<Unit>()
        val releaseBatchACancel = CompletableDeferred<Unit>()
        val batchAExited = CompletableDeferred<Unit>()
        val batchBStarted = CompletableDeferred<Unit>()
        val releaseBatchB = CompletableDeferred<Unit>()
        var runCount = 0

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = SourceBatchCheckCoordinator(
            scope = scope,
            stateFlow = stateFlow,
            runCheck = { ids, onProgress ->
                val run = ++runCount
                if (run == 1) {
                    // Simulate out-of-order callbacks: 8 then stale 7
                    onProgress(SourceBatchCheckProgress(completed = 8, total = ids.size, abnormalCount = 2))
                    onProgress(SourceBatchCheckProgress(completed = 7, total = ids.size, abnormalCount = 1))
                    batchAStarted.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                    } finally {
                        // Model cleanup that really stays in flight after the parent job is cancelled.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            withTimeout(3_000) { releaseBatchACancel.await() }
                        }
                        // Late callback while cancelling must be ignored
                        onProgress(SourceBatchCheckProgress(completed = 1, total = ids.size, abnormalCount = 0))
                        batchAExited.complete(Unit)
                    }
                    SourceBatchCheckProgress(8, ids.size, 2)
                } else {
                    onProgress(SourceBatchCheckProgress(completed = 1, total = ids.size, abnormalCount = 0))
                    batchBStarted.complete(Unit)
                    releaseBatchB.await()
                    SourceBatchCheckProgress(completed = ids.size, total = ids.size, abnormalCount = 0)
                }
            },
            runDisable = { 0 },
        )

        assertTrue(coordinator.startBatchCheck(SourceCheckScope.ALL))
        withTimeout(3_000) { batchAStarted.await() }
        // Out-of-order 7 after 8 must not regress completed or abnormalCount
        assertEquals(8, stateFlow.value.checkProgress.completed)
        assertEquals(2, stateFlow.value.checkProgress.abnormalCount)

        // Cancel A -> enters cancelling state, refuses duplicate cancel & refuses starting B until A exits
        assertTrue(coordinator.cancelBatchCheck())
        assertTrue(stateFlow.value.checkProgress.isCancelling)
        assertTrue(stateFlow.value.checkProgress.isBusy)
        assertFalse(coordinator.cancelBatchCheck())
        assertFalse(coordinator.startBatchCheck(SourceCheckScope.ALL))

        // Let A finish unwinding
        releaseBatchACancel.complete(Unit)
        withTimeout(3_000) { batchAExited.await() }
        // Wait for coordinator finally to clear busy state
        withTimeout(3_000) {
            while (stateFlow.value.checkProgress.isBusy) {
                kotlinx.coroutines.yield()
            }
        }
        assertEquals(SourceSnackbarMessage.CheckCancelled(8, 10), stateFlow.value.pendingSnackbar)

        // Now B can start cleanly
        assertTrue(coordinator.startBatchCheck(SourceCheckScope.ALL))
        withTimeout(3_000) { batchBStarted.await() }
        assertEquals(1, stateFlow.value.checkProgress.completed)
        releaseBatchB.complete(Unit)
        withTimeout(3_000) {
            while (stateFlow.value.checkProgress.isBusy) {
                kotlinx.coroutines.yield()
            }
        }
        assertEquals(SourceSnackbarMessage.CheckFinished(10, 10, 0, 0), stateFlow.value.pendingSnackbar)
    }

    @Test
    fun `batch failure and disable failure emit error snackbars and allow retry`() = runBlocking {
        val sources = listOf(item("a", status = SourceCheckStatus.INVALID))
        val stateFlow = MutableStateFlow(BookSourceUiState(sources = sources))
        var shouldThrow = true
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = SourceBatchCheckCoordinator(
            scope = scope,
            stateFlow = stateFlow,
            runCheck = { ids, _ ->
                if (shouldThrow) throw IllegalStateException("db crashed")
                SourceBatchCheckProgress(ids.size, ids.size, 0)
            },
            runDisable = { throw IllegalStateException("disable tx failed") },
        )

        assertTrue(coordinator.startBatchCheck(SourceCheckScope.ALL))
        withTimeout(3_000) {
            while (stateFlow.value.checkProgress.isBusy) {
                kotlinx.coroutines.yield()
            }
        }
        assertEquals(SourceSnackbarMessage.CheckFailed, stateFlow.value.pendingSnackbar)

        // Can retry after failure
        shouldThrow = false
        assertTrue(coordinator.startBatchCheck(SourceCheckScope.ALL))
        withTimeout(3_000) {
            while (stateFlow.value.checkProgress.isBusy) {
                kotlinx.coroutines.yield()
            }
        }
        assertEquals(SourceSnackbarMessage.CheckFinished(1, 1, 0, 0), stateFlow.value.pendingSnackbar)

        // Disable transaction failure emits DisableInvalidFailed, never InvalidDisabled
        stateFlow.value = stateFlow.value.copy(pendingSnackbar = null)
        coordinator.disableInvalidSources(listOf("a"))
        withTimeout(3_000) {
            while (stateFlow.value.pendingSnackbar == null) {
                kotlinx.coroutines.yield()
            }
        }
        assertEquals(SourceSnackbarMessage.DisableInvalidFailed, stateFlow.value.pendingSnackbar)
    }

    @Test
    fun `disable confirmation snapshot only narrows scope and never disables unconfirmed sources`() = runBlocking {
        val stateFlow = MutableStateFlow(
            BookSourceUiState(
                sources = listOf(
                    item("a", status = SourceCheckStatus.INVALID),
                    item("b", status = SourceCheckStatus.INVALID),
                ),
            ),
        )
        val disabledBatches = mutableListOf<List<String>>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = SourceBatchCheckCoordinator(
            scope = scope,
            stateFlow = stateFlow,
            runCheck = { ids, _ -> SourceBatchCheckProgress(ids.size, ids.size, 0) },
            runDisable = { ids ->
                disabledBatches.add(ids)
                ids.size
            },
        )

        // Snapshot taken when dialog opened: [a, b]
        val snapshot = stateFlow.value.disableableInvalidIdsInFiltered
        assertEquals(listOf("a", "b"), snapshot)

        // Before user confirms, A is replaced by C (same count 2!)
        stateFlow.value = stateFlow.value.copy(
            sources = listOf(
                item("b", status = SourceCheckStatus.INVALID),
                item("c", status = SourceCheckStatus.INVALID),
            ),
        )

        coordinator.disableInvalidSources(snapshot)
        withTimeout(3_000) {
            while (stateFlow.value.pendingSnackbar == null) {
                kotlinx.coroutines.yield()
            }
        }
        // Only B is in the intersection; unconfirmed C must NEVER be disabled
        assertEquals(listOf(listOf("b")), disabledBatches)
        assertEquals(SourceSnackbarMessage.InvalidDisabled(1), stateFlow.value.pendingSnackbar)

        // Empty intersection must not call runDisable and must not fall back to full list
        stateFlow.value = stateFlow.value.copy(pendingSnackbar = null)
        coordinator.disableInvalidSources(listOf("a"))
        assertEquals(listOf(listOf("b")), disabledBatches)
        assertEquals(SourceSnackbarMessage.InvalidDisabled(0), stateFlow.value.pendingSnackbar)
    }

    @Test
    fun `onCleared cancels active batch without emitting snackbar`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stateFlow = MutableStateFlow(BookSourceUiState(sources = listOf(item("a"))))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = SourceBatchCheckCoordinator(
            scope = scope,
            stateFlow = stateFlow,
            runCheck = { _, _ ->
                started.complete(Unit)
                CompletableDeferred<Unit>().await()
                SourceBatchCheckProgress(0, 1, 0)
            },
            runDisable = { 0 },
        )

        assertTrue(coordinator.startBatchCheck(SourceCheckScope.ALL))
        withTimeout(3_000) { started.await() }
        coordinator.onCleared()
        withTimeout(3_000) {
            while (stateFlow.value.checkProgress.isBusy) {
                kotlinx.coroutines.yield()
            }
        }
        assertNull(stateFlow.value.pendingSnackbar)
    }

    @Test
    fun `restart stays blocked until the cancelled job exits and the new batch can itself be cancelled`() = runBlocking {
        val stateFlow = MutableStateFlow(BookSourceUiState(sources = listOf(item("a"), item("b"))))
        val started = Channel<Int>(Channel.UNLIMITED)
        val releaseA = CompletableDeferred<Unit>()
        var runCount = 0
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = SourceBatchCheckCoordinator(
            scope = scope,
            stateFlow = stateFlow,
            runCheck = { ids, _ ->
                val run = ++runCount
                started.send(run)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    if (run == 1) withContext(NonCancellable) { releaseA.await() }
                }
                SourceBatchCheckProgress(ids.size, ids.size, 0)
            },
            runDisable = { 0 },
        )

        assertTrue(coordinator.startBatchCheck(SourceCheckScope.ALL))
        assertEquals(1, withTimeout(3_000) { started.receive() })
        assertTrue(coordinator.cancelBatchCheck())
        // Even if UI state were reset by someone else, the still-running job keeps the gate closed.
        stateFlow.update { it.copy(checkProgress = SourceCheckProgressUiState()) }
        assertFalse(coordinator.startBatchCheck(SourceCheckScope.ALL))

        releaseA.complete(Unit)
        withTimeout(3_000) {
            while (!coordinator.startBatchCheck(SourceCheckScope.ALL)) kotlinx.coroutines.yield()
        }
        assertEquals(2, withTimeout(3_000) { started.receive() })
        assertTrue(coordinator.cancelBatchCheck())
        withTimeout(3_000) {
            while (stateFlow.value.checkProgress.isBusy) kotlinx.coroutines.yield()
        }
        assertEquals(SourceSnackbarMessage.CheckCancelled(0, 2), stateFlow.value.pendingSnackbar)
        assertEquals(2, runCount)
    }
}
