package com.yuejing.reader.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingFormField
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.withoutTxtChapterCount

@Composable
internal fun LocalBookEditor(
    editor: LocalBookEdit,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val book = editor.original
    var title by rememberSaveable(book.id) { mutableStateOf(book.title) }
    var author by rememberSaveable(book.id) { mutableStateOf(book.author) }
    val suggestion = if (book.sourceType == SourceType.LOCAL_TXT) withoutTxtChapterCount(title) else title
    val canSave = editor.canSave(title, author)
    fun save() {
        if (canSave) onSave(title.trim(), author.trim())
    }

    YueJingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.book_detail_edit)) },
        text = {
            Column(
                // Keep text fields stable across the dialog window's two width measurements.
                // A narrower window can still constrain the form below this preferred width.
                modifier = Modifier.width(272.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                YueJingFormField(
                    value = title,
                    onValueChange = { title = it },
                    label = stringResource(R.string.book_detail_edit_title),
                    enabled = !editor.saving,
                    errorText = if (title.isBlank()) stringResource(R.string.book_detail_title_required) else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                YueJingFormField(
                    value = author,
                    onValueChange = { author = it },
                    label = stringResource(R.string.book_detail_edit_author),
                    enabled = !editor.saving,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                if (suggestion != title.trim()) {
                    TextButton(onClick = { title = suggestion }, enabled = !editor.saving) {
                        Text(stringResource(R.string.book_detail_strip_chapter_count))
                    }
                }
                if (editor.failed) Text(
                    stringResource(R.string.book_detail_edit_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = canSave) {
                Text(stringResource(R.string.book_detail_save_and_match))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !editor.saving) {
                Text(stringResource(R.string.library_remote_cancel))
            }
        },
    )
}
