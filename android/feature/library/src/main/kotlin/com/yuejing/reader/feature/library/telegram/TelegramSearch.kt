package com.yuejing.reader.feature.library.telegram

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.telegram.TelegramProblem
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingSearchBar
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.feature.library.R

@Composable
internal fun TelegramChannels(ui: TelegramUiState, page: TelegramController) {
    val channels = ui.connection.channels
    val keyboard = LocalSoftwareKeyboardController.current
    var input by remember(channels) { mutableStateOf("") }
    val invite = input.contains("/+") || input.contains("/joinchat/", ignoreCase = true)
    SecureInputWindow()
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = input, onValueChange = { input = it.take(256) }, modifier = Modifier.fillMaxWidth(),
                enabled = !ui.busy, singleLine = true,
                label = { Text(stringResource(R.string.telegram_channel_link)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (invite) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
        item {
            Button(
                modifier = Modifier.fillMaxWidth(), enabled = !ui.busy && input.isNotBlank(),
                onClick = { keyboard?.hide(); page.addChannel(input) },
            ) { Text(stringResource(R.string.telegram_channel_add)) }
        }
        item {
            Text(
                stringResource(R.string.telegram_channel_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
        }
        items(channels, key = { it.id }) { channel ->
            Surface(color = YueJingThemeTokens.extendedColors.cardSurface, shape = MaterialTheme.shapes.medium) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(channel.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { page.removeChannel(channel.id) }, enabled = !ui.busy) {
                        Icon(Icons.Default.Delete, stringResource(R.string.telegram_channel_remove, channel.title))
                    }
                }
            }
        }
    }
}

@Composable
internal fun TelegramSearch(
    ui: TelegramUiState,
    page: TelegramController,
    onReadBook: (String) -> Unit,
    onAddChannel: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val results = ui.results
    val submit: () -> Unit = { keyboard?.hide(); page.search() }
    YueJingSearchBar(
        value = ui.query, onValueChange = page::edit, placeholder = stringResource(R.string.telegram_search_hint),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp), onSearch = submit,
        trailing = {
            if (ui.operation == Operation.SEARCH) {
                TextButton(onClick = page::cancel) { Text(stringResource(R.string.telegram_cancel)) }
            } else {
                TextButton(onClick = submit, enabled = !ui.busy && ui.canSearch) {
                    Text(stringResource(R.string.telegram_search))
                }
            }
        },
    )
    TelegramSources(ui, page, onAddChannel)
    ui.botDetail?.let { TelegramBotDetailDialog(it, ui, page) }
    val failures = results?.failures.orEmpty()
    if (ui.problem == null && failures.isNotEmpty()) {
        Text(
            if (TelegramProblem.RATE_LIMIT in failures.values) stringResource(R.string.telegram_error_limit)
            else stringResource(R.string.telegram_partial, failures.size),
            Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 4.dp),
    ) {
        item {
            Text(
                stringResource(if (!ui.searchChannels && !ui.botEnabled) R.string.telegram_select_source
                    else R.string.telegram_permission), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ui.botProblem?.let { problem ->
            item {
                Text(
                    stringResource(R.string.telegram_bot_failed, stringResource(problem.label())),
                    Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (results == null && ui.botResults == null) return@LazyColumn
        if (results?.books.isNullOrEmpty() && ui.botResults.isNullOrEmpty() && !ui.busy &&
            ui.botProblem == null && ui.problem == null) {
            item { YueJingEmptyState(title = stringResource(R.string.telegram_empty)) }
        }
        items(ui.botResults.orEmpty(), key = { it.key }) { result ->
            val info = result.info
            TelegramBookRow(
                key = result.key, title = listOf(info.title, info.author).filter(String::isNotBlank).joinToString(" · "),
                subtitle = listOf(info.format, info.size, stringResource(R.string.telegram_source_bot), info.words)
                    .filter(String::isNotBlank).joinToString(" · "),
                ui = ui, page = page, onReadBook = onReadBook, onAction = { page.detail(result) },
            )
        }
        items(results?.books.orEmpty(), key = { it.key }) { book ->
            TelegramBookRow(
                key = book.key, title = book.name.substringBeforeLast('.'),
                subtitle = stringResource(R.string.telegram_file_size, book.format, Formatter.formatShortFileSize(context, book.bytes)) +
                    " · " + book.source.title,
                ui = ui, page = page, onReadBook = onReadBook, onAction = { page.download(book) },
                bytes = book.bytes, onPost = { page.post(book) },
            )
        }
        if (results?.hasMore == true) {
            item {
                OutlinedButton(
                    onClick = { page.search(more = true) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), enabled = !ui.busy,
                ) { Text(stringResource(R.string.telegram_more)) }
            }
        }
    }
}

@Composable
private fun TelegramBookRow(
    key: String,
    title: String,
    subtitle: String,
    ui: TelegramUiState,
    page: TelegramController,
    onReadBook: (String) -> Unit,
    onAction: () -> Unit,
    bytes: Long? = null,
    onPost: (() -> Unit)? = null,
) {
    val imported = ui.imported[key]
    val progress = ui.progress.takeIf { ui.activeKey == key }
    val colors = MaterialTheme.colorScheme
    val compact = PaddingValues(horizontal = 14.dp)
    Column {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    title, style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (imported != null) {
                    Text(
                        stringResource(if (imported.reused) R.string.telegram_reused else R.string.telegram_imported),
                        color = colors.primary, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                when {
                    imported != null -> FilledTonalButton(
                        onClick = { onReadBook(imported.bookId) }, enabled = ui.canPickResult, contentPadding = compact,
                    ) { Text(stringResource(R.string.telegram_read)) }
                    progress?.importing == true -> Text(
                        stringResource(R.string.telegram_importing), style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                    )
                    ui.activeKey == key -> OutlinedButton(onClick = page::cancel, contentPadding = compact) {
                        Text(stringResource(R.string.telegram_cancel))
                    }
                    else -> FilledTonalButton(onClick = onAction, enabled = ui.canPickResult, contentPadding = compact) {
                        Text(stringResource(if (onPost == null) R.string.telegram_bot_detail else R.string.telegram_add))
                    }
                }
                if (onPost != null) TextButton(onClick = onPost, enabled = ui.canPickResult, contentPadding = compact) {
                    Text(stringResource(R.string.telegram_post), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (progress != null && bytes != null) {
            LinearProgressIndicator(
                progress = { progress.bytes.toFloat() / bytes }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = YueJingThemeTokens.extendedColors.divider)
    }
}
