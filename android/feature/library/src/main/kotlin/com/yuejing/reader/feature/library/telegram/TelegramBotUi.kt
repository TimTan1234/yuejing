package com.yuejing.reader.feature.library.telegram

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.telegram.TelegramBotDetail
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.feature.library.R

@Composable
internal fun TelegramSources(ui: TelegramUiState, page: TelegramController, onAddChannel: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    var consent by remember { mutableStateOf(false) }
    val canSearchChannels = ui.connection.channels.isNotEmpty()
    val check: @Composable () -> Unit = { Icon(Icons.Default.Check, null) }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = ui.searchChannels,
            onClick = { if (canSearchChannels) page.toggleChannels() else onAddChannel() },
            label = { Text(stringResource(if (canSearchChannels) R.string.telegram_source_channels else R.string.telegram_channel_add)) },
            leadingIcon = check.takeIf { ui.searchChannels },
            enabled = !ui.busy,
        )
        FilterChip(
            selected = ui.botEnabled,
            onClick = {
                keyboard?.hide()
                if (ui.botEnabled) page.setBotEnabled(false) else consent = true
            },
            label = { Text(stringResource(R.string.telegram_source_bot)) },
            leadingIcon = check.takeIf { ui.botEnabled },
            enabled = !ui.busy,
        )
    }
    if (consent) {
        YueJingDialog(
            onDismissRequest = { consent = false },
            title = { Text(stringResource(R.string.telegram_bot_consent_title)) },
            text = { Text(stringResource(R.string.telegram_bot_consent)) },
            confirmButton = {
                TextButton(onClick = { consent = false; page.setBotEnabled(true) }) {
                    Text(stringResource(R.string.telegram_bot_enable))
                }
            },
            dismissButton = {
                TextButton(onClick = { consent = false }) { Text(stringResource(R.string.telegram_cancel)) }
            },
        )
    }
}

@Composable
internal fun TelegramBotDetailDialog(detail: TelegramBotDetail, ui: TelegramUiState, page: TelegramController) {
    val file = detail.info
    val progress = ui.progress
    val committing = progress?.importing == true
    val close = { if (progress == null) page.closeDetail() else if (!committing) page.cancel() }
    YueJingDialog(
        onDismissRequest = close,
        title = { Text(file.title, maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (file.author.isNotBlank()) Text(file.author)
                Text(listOf(file.format, file.size, file.words, file.chapters).filter(String::isNotEmpty).joinToString(" · "))
                val colors = MaterialTheme.colorScheme
                when {
                    !detail.canDownload -> Text(stringResource(R.string.telegram_error_bot_download), color = colors.error)
                    ui.problem != null -> Text(stringResource(ui.problem.label()), color = colors.error)
                    committing -> Text(stringResource(R.string.telegram_importing))
                    progress != null -> {
                        val total = progress.total
                        if (total == null) {
                            Text(stringResource(R.string.telegram_bot_wait))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(
                                progress = { progress.bytes.toFloat() / total }, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    else -> Text(
                        stringResource(R.string.telegram_permission),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (detail.canDownload && progress == null) {
                TextButton(onClick = page::downloadBot) { Text(stringResource(R.string.telegram_bot_import)) }
            }
        },
        dismissButton = {
            if (!committing) TextButton(onClick = close) {
                Text(stringResource(if (progress == null) R.string.telegram_bot_close else R.string.telegram_cancel))
            }
        },
    )
}
