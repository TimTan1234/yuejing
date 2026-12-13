package com.yuejing.reader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class DiscoveryUiState(
    val boards: List<BookBoard>? = null,
    val matchedLocalBookIds: Map<String, String> = emptyMap(),
    val isRefreshing: Boolean = false,
)

@HiltViewModel
internal class DiscoveryViewModel @Inject constructor(
    private val discoveryRepository: DiscoveryRepository,
    shelf: BookshelfRepository,
) : ViewModel() {
    private val isRefreshing = MutableStateFlow(false)

    val uiState: StateFlow<DiscoveryUiState> = combine(
        discoveryRepository.observeBoards(),
        shelf.observeBooks(),
        isRefreshing,
    ) { boards, shelfBooks, refreshing ->
        DiscoveryUiState(
            boards = boards,
            matchedLocalBookIds = matchShelfBooks(boards, shelfBooks),
            isRefreshing = refreshing,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiscoveryUiState(),
    )

    fun refreshIfStale() {
        viewModelScope.launch {
            discoveryRepository.refresh(force = false)
        }
    }

    fun refresh() {
        if (isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.value = true
            try {
                discoveryRepository.refresh(force = true)
            } finally {
                isRefreshing.value = false
            }
        }
    }

    private fun matchShelfBooks(
        boards: List<BookBoard>,
        shelfBooks: List<Book>,
    ): Map<String, String> = buildMap {
        boards.asSequence()
            .flatMap { it.books }
            .distinctBy(RankedBook::id)
            .forEach { ranked ->
                if (ranked.author.isNotBlank()) {
                    val matched = shelfBooks.singleOrNull {
                        it.title.trim() == ranked.title.trim() &&
                            it.author.trim() == ranked.author.trim()
                    }
                    if (matched != null) {
                        put(ranked.id, matched.id)
                    }
                }
            }
    }
}
