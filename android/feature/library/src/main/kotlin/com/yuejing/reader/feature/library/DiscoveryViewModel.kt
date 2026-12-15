package com.yuejing.reader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.data.DiscoveryRefreshOutcome
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class DiscoveryUiState(
    val availablePlatforms: List<DiscoveryPlatform> = listOf(DiscoveryPlatform.QIDIAN),
    val selectedPlatform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN,
    val boards: List<BookBoard>? = null,
    val matchedLocalBookIds: Map<String, String> = emptyMap(),
    val isRefreshing: Boolean = false,
    val isInitialLoading: Boolean = true,
    val lastRefreshFailed: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class DiscoveryViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val discoveryRepository: DiscoveryRepository,
    shelf: BookshelfRepository,
) : ViewModel() {
    fun savePosition(context: String, itemKey: String, offset: Int, index: Int) {
        savedStateHandle["discovery.position.$context"] = arrayListOf(itemKey, offset.toString(), index.toString())
    }

    fun restorePosition(context: String, keys: List<String>): Pair<Int, Int> {
        val saved = savedStateHandle.get<ArrayList<String>>("discovery.position.$context")
            ?.takeIf { it.size >= 3 } ?: return 0 to 0
        val exact = keys.indexOf(saved.first())
        return if (exact >= 0) exact to (saved.getOrNull(1)?.toIntOrNull() ?: 0)
        else (saved.getOrNull(2)?.toIntOrNull() ?: 0).coerceIn(0, (keys.size - 1).coerceAtLeast(0)) to 0
    }
    private val availablePlatforms: List<DiscoveryPlatform> = discoveryRepository.availablePlatforms()
    private val selectedPlatform = MutableStateFlow(discoveryRepository.readSavedPlatform())
    private val pullRefreshingPlatforms = MutableStateFlow<Set<DiscoveryPlatform>>(emptySet())
    private val autoRefreshingPlatforms = MutableStateFlow<Set<DiscoveryPlatform>>(emptySet())
    private val failedPlatforms = MutableStateFlow<Set<DiscoveryPlatform>>(emptySet())

    // Pair platform and its boards atomically inside flatMapLatest so platform and boards never desync.
    private val currentPlatformBoards = selectedPlatform.flatMapLatest { platform ->
        discoveryRepository.observeBoards(platform)
            .map<List<BookBoard>, Pair<DiscoveryPlatform, List<BookBoard>?>> { boards ->
                platform to boards.filter { it.platform == platform }
            }
            .onStart { emit(platform to null) }
    }

    val uiState: StateFlow<DiscoveryUiState> = combine(
        currentPlatformBoards,
        shelf.observeBooks(),
        pullRefreshingPlatforms,
        autoRefreshingPlatforms,
        failedPlatforms,
    ) { (platform, boards), shelfBooks, pullRefreshingSet, autoRefreshingSet, failedSet ->
        val isPullRefreshing = platform in pullRefreshingSet
        val isAutoRefreshing = platform in autoRefreshingSet
        val isInitialLoading = boards == null || (boards.isEmpty() && (isAutoRefreshing || isPullRefreshing))
        DiscoveryUiState(
            availablePlatforms = availablePlatforms,
            selectedPlatform = platform,
            boards = boards,
            matchedLocalBookIds = matchShelfBooks(boards.orEmpty(), shelfBooks),
            isRefreshing = isPullRefreshing,
            isInitialLoading = isInitialLoading,
            lastRefreshFailed = platform in failedSet,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiscoveryUiState(
            availablePlatforms = availablePlatforms,
            selectedPlatform = selectedPlatform.value,
            isInitialLoading = true,
        ),
    )

    fun selectPlatform(platform: DiscoveryPlatform) {
        if (platform !in availablePlatforms || platform == selectedPlatform.value) return
        selectedPlatform.value = platform
        discoveryRepository.saveSelectedPlatform(platform)
        refreshIfStale(platform)
    }

    fun refreshIfStale(platform: DiscoveryPlatform = selectedPlatform.value) {
        if (platform in autoRefreshingPlatforms.value) return
        autoRefreshingPlatforms.update { it + platform }
        viewModelScope.launch {
            try {
                val outcome = discoveryRepository.refresh(force = false, platform = platform)
                failedPlatforms.update { current ->
                    if (outcome == DiscoveryRefreshOutcome.FAILED) current + platform else current - platform
                }
            } finally {
                autoRefreshingPlatforms.update { it - platform }
            }
        }
    }

    fun refresh() {
        val platform = selectedPlatform.value
        if (platform in pullRefreshingPlatforms.value) return
        pullRefreshingPlatforms.update { it + platform }
        viewModelScope.launch {
            try {
                val outcome = discoveryRepository.refresh(force = true, platform = platform)
                failedPlatforms.update { current ->
                    if (outcome == DiscoveryRefreshOutcome.FAILED) current + platform else current - platform
                }
            } finally {
                pullRefreshingPlatforms.update { it - platform }
            }
        }
    }

    private fun matchShelfBooks(
        boards: List<BookBoard>,
        shelfBooks: List<Book>,
    ): Map<String, String> = buildMap {
        boards.asSequence()
            .flatMap { it.books }
            .distinctBy(RankedBook::compositeId)
            .forEach { ranked ->
                if (ranked.author.isNotBlank()) {
                    val matched = shelfBooks.singleOrNull {
                        it.title.trim() == ranked.title.trim() &&
                            it.author.trim() == ranked.author.trim()
                    }
                    if (matched != null) {
                        put(ranked.compositeId, matched.id)
                    }
                }
            }
    }
}
