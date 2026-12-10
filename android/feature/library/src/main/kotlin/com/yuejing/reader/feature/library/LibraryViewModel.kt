package com.yuejing.reader.feature.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookImportRepository
import com.yuejing.reader.core.data.ImportResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val isImporting: Boolean = false,
    val lastResult: ImportResult? = null,
    /** Result still waiting to be announced in a Snackbar; cleared once shown. */
    val pendingSnackbar: ImportResult? = null,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val bookImportRepository: BookImportRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    fun importBooks(uris: List<Uri>) {
        if (uris.isEmpty() || _uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = bookImportRepository.import(uris)
                _uiState.update { it.copy(lastResult = result, pendingSnackbar = result) }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    fun onSnackbarShown() {
        _uiState.update { it.copy(pendingSnackbar = null) }
    }
}
