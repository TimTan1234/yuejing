package com.yuejing.reader.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun DetailBottomBar(
    uiState: BookDetailUiState,
    onReadBook: (String) -> Unit,
    onAddFirstAndRead: () -> Unit,
    onAddToShelf: () -> Unit,
    onOpenSourceSheet: () -> Unit,
    onRetrySearch: () -> Unit,
    onStopSearch: () -> Unit,
    onManualSearch: () -> Unit,
    onManageSources: () -> Unit,
    onOpenToc: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val uriHandler = LocalUriHandler.current
    val fontScale = LocalDensity.current.fontScale
    val ranked = uiState.rankedDetail?.book
    val platformUrl = ranked?.safePlatformUrl()
    var linkFailed by androidx.compose.runtime.saveable.rememberSaveable(ranked?.compositeId) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val openExit: () -> Unit = {
        if (platformUrl != null && !linkFailed) {
            runCatching { uriHandler.openUri(platformUrl) }.onFailure { linkFailed = true; onManualSearch() }
        } else onManualSearch()
        Unit
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val tips = androidx.compose.runtime.remember(context) {
        context.getSharedPreferences("detail_tips", android.content.Context.MODE_PRIVATE)
    }
    var showHint by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(!tips.getBoolean("add_read", false)) }
    val shape = RoundedCornerShape(50)
    val action = uiState.actionState
    val searchFirst = action == DetailActionState.TERMINAL && uiState.work != null && !uiState.searchAttempted
    Surface(color = tokens.cardSurface, shadowElevation = 4.dp) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val stacked = maxWidth < 256.dp * fontScale.coerceAtLeast(1f)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (showHint && action == DetailActionState.READY) {
                        Text("首次阅读将自动加入书架", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    uiState.addError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    TwoActionContainer(stacked = stacked,
                        secondary = { mod ->
                            TextButton(
                                onClick = when (action) {
                                    DetailActionState.ON_SHELF -> onOpenToc
                                    DetailActionState.ADDING, DetailActionState.READY -> onAddToShelf
                                    DetailActionState.RESELECT -> onOpenSourceSheet
                                    DetailActionState.SEARCHING -> onStopSearch
                                    DetailActionState.TERMINAL -> if (searchFirst) onManualSearch
                                        else if (uiState.sourceSearchOutcome == SourceSearchOutcome.NO_SOURCES)
                                        onManageSources else onRetrySearch
                                },
                                enabled = action != DetailActionState.ADDING &&
                                    (action != DetailActionState.ON_SHELF || uiState.shelfDetail != null),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                shape = shape, modifier = mod.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(when (action) {
                                    DetailActionState.ON_SHELF -> R.string.detail_catalog
                                    DetailActionState.ADDING, DetailActionState.READY -> R.string.online_detail_add_to_shelf
                                    DetailActionState.RESELECT -> R.string.book_detail_reselect_source
                                    DetailActionState.SEARCHING -> R.string.detail_stop_search
                                    DetailActionState.TERMINAL -> if (searchFirst) R.string.detail_manual_search
                                        else if (uiState.sourceSearchOutcome == SourceSearchOutcome.NO_SOURCES)
                                        R.string.detail_manage_sources else if (uiState.searchAttempted)
                                        R.string.detail_restart_search else R.string.detail_search_sources
                                }))
                            }
                        },
                        primary = { mod ->
                            Button(
                                onClick = when (action) {
                                    DetailActionState.ON_SHELF -> ({
                                        val id = uiState.existingBookId
                                        if (id != null) onReadBook(id)
                                    })
                                    DetailActionState.ADDING, DetailActionState.READY -> ({
                                        tips.edit().putBoolean("add_read", true).apply()
                                        showHint = false
                                        onAddFirstAndRead()
                                    })
                                    else -> if (searchFirst) onRetrySearch else openExit
                                },
                                enabled = action != DetailActionState.ADDING,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                shape = shape, modifier = mod.heightIn(min = 48.dp),
                            ) {
                                if (action == DetailActionState.ADDING) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(when (action) {
                                    DetailActionState.ON_SHELF -> stringResource(R.string.book_detail_read_continue)
                                    DetailActionState.READY -> stringResource(R.string.detail_add_and_read)
                                    DetailActionState.ADDING -> stringResource(R.string.detail_adding)
                                    else -> if (searchFirst) stringResource(R.string.detail_search_sources)
                                    else if (ranked != null && platformUrl != null && !linkFailed) {
                                        stringResource(ranked.platformReadLabel())
                                    } else stringResource(R.string.detail_manual_search)
                                })
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TwoActionContainer(
    stacked: Boolean,
    secondary: @Composable (Modifier) -> Unit,
    primary: @Composable (Modifier) -> Unit,
) {
    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            secondary(Modifier.fillMaxWidth())
            primary(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            secondary(Modifier.weight(0.8f))
            primary(Modifier.weight(1f))
        }
    }
}
