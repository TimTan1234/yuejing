package com.yuejing.reader.feature.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class VolumeChapterGroup(
    val volumeTitle: String?,
    val chapters: List<Chapter>,
)

data class BookshelfUiState(
    val books: List<Book> = emptyList(),
    val selectedBook: Book? = null,
    val volumeGroups: List<VolumeChapterGroup> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BookshelfViewModel @Inject constructor(
    private val bookshelfRepository: BookshelfRepository,
) : ViewModel() {

    private val selectedBook = MutableStateFlow<Book?>(null)

    private val selectedBookChapters = selectedBook.flatMapLatest { book ->
        if (book == null) {
            flowOf(emptyList())
        } else {
            bookshelfRepository.observeChapters(book.id)
        }
    }

    val uiState: StateFlow<BookshelfUiState> = combine(
        bookshelfRepository.observeBooks(),
        selectedBook,
        selectedBookChapters,
    ) { books, selected, chapters ->
        BookshelfUiState(
            books = books,
            selectedBook = selected,
            volumeGroups = groupChaptersByVolume(chapters),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BookshelfUiState(),
    )

    fun openToc(book: Book) {
        selectedBook.value = book
    }

    fun closeToc() {
        selectedBook.value = null
    }
}

internal fun groupChaptersByVolume(chapters: List<Chapter>): List<VolumeChapterGroup> {
    if (chapters.isEmpty()) return emptyList()
    val groups = mutableListOf<VolumeChapterGroup>()
    var currentVolume = chapters.first().volumeTitle?.takeIf { it.isNotBlank() }
    var currentList = mutableListOf<Chapter>()

    for (chapter in chapters) {
        val vol = chapter.volumeTitle?.takeIf { it.isNotBlank() }
        if (vol != currentVolume && currentList.isNotEmpty()) {
            groups += VolumeChapterGroup(currentVolume, currentList)
            currentVolume = vol
            currentList = mutableListOf()
        }
        currentList += chapter
    }
    if (currentList.isNotEmpty()) {
        groups += VolumeChapterGroup(currentVolume, currentList)
    }
    return groups
}
