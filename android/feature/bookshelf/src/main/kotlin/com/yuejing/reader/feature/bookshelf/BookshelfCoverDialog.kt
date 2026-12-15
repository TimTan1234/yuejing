package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.ShelfCoverResult
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.model.Book
import kotlinx.coroutines.CancellationException

@Composable
internal fun BookshelfCoverDialog(
    book: Book,
    onScrape: suspend (String, String) -> ShelfCoverResult,
    onDismiss: () -> Unit,
) {
    var link by rememberSaveable(book.id) { mutableStateOf("") }
    var request by rememberSaveable(book.id) { mutableStateOf<String?>("") }
    var result by rememberSaveable(book.id) { mutableStateOf<ShelfCoverResult?>(null) }

    LaunchedEffect(book.id, request) {
        val requestedLink = request ?: return@LaunchedEffect
        result = try {
            onScrape(book.id, requestedLink)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ShelfCoverResult.DOWNLOAD_FAILED
        }
        request = null
    }
    val busy = request != null
    val saved = result == ShelfCoverResult.SAVED || result == ShelfCoverResult.SKIPPED_EXISTING
    val unavailable = result == ShelfCoverResult.BOOK_UNAVAILABLE
    val hasCustomLink = link.trim().isNotEmpty()

    fun submitRetry() {
        if (busy) return
        result = null
        request = link.trim()
    }

    YueJingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bookshelf_cover_action)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        when (result) {
                            ShelfCoverResult.SAVED, ShelfCoverResult.SKIPPED_EXISTING -> R.string.bookshelf_cover_saved
                            ShelfCoverResult.NOT_FOUND -> R.string.bookshelf_cover_not_found
                            ShelfCoverResult.DOWNLOAD_FAILED -> R.string.bookshelf_cover_download_failed
                            ShelfCoverResult.INVALID_LINK -> R.string.bookshelf_cover_invalid_link
                            ShelfCoverResult.BOOK_UNAVAILABLE -> R.string.bookshelf_cover_unavailable
                            null -> R.string.bookshelf_cover_searching
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (!saved && !unavailable) {
                    OutlinedTextField(
                        value = link,
                        onValueChange = { link = it },
                        label = { Text(stringResource(R.string.bookshelf_cover_link)) },
                        singleLine = true,
                        isError = result == ShelfCoverResult.INVALID_LINK,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitRetry() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (saved || unavailable) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.bookshelf_action_done)) }
            } else if (!busy) {
                TextButton(onClick = { submitRetry() }) {
                    Text(
                        stringResource(
                            if (hasCustomLink) {
                                R.string.bookshelf_cover_retry_link
                            } else {
                                R.string.bookshelf_cover_retry
                            },
                        ),
                    )
                }
            }
        },
        dismissButton = {
            if (!saved && !unavailable) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.bookshelf_cover_cancel)) }
            }
        },
    )
}
