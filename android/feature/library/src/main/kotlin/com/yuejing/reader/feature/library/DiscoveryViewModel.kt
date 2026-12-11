package com.yuejing.reader.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

internal data class DiscoveryUiState(
    val boards: List<BookBoard>? = null,
    val matchedLocalBookIds: Map<String, String> = emptyMap(),
)

@HiltViewModel
internal class DiscoveryViewModel @Inject constructor(
    discoveryRepository: DiscoveryRepository,
    shelf: BookshelfRepository,
) : ViewModel() {
    val uiState: StateFlow<DiscoveryUiState> = combine(
        discoveryRepository.observeBoards(),
        shelf.observeBooks(),
    ) { boards, shelfBooks ->
        DiscoveryUiState(
            boards = boards,
            matchedLocalBookIds = matchShelfBooks(boards, shelfBooks),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiscoveryUiState(),
    )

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
