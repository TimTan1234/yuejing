package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.DiscoveryPlatform

@Composable
internal fun DetailBottomBar(
    uiState: BookDetailUiState,
    onReadBook: (String) -> Unit,
    onAddFirstAndRead: () -> Unit,
    onAddToShelf: () -> Unit,
    onOpenSourceSheet: () -> Unit,
    onRetrySearch: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    Surface(
        color = tokens.cardSurface,
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = YueJingSpacing.ScreenHorizontal, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val shelfDetail = uiState.shelfDetail
                if (shelfDetail != null) {
                    Text(
                        text = stringResource(R.string.book_detail_on_shelf_check),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    val progressState = shelfDetail.readingProgressState()
                    val showContinue = progressState != BookReadingProgressState.UNREAD
                    Button(
                        onClick = { onReadBook(shelfDetail.book.id) },
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                        contentPadding = PaddingValues(horizontal = 28.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (showContinue) R.string.book_detail_read_continue else R.string.online_detail_start_reading,
                            ),
                        )
                    }
                } else {
                    val ranked = uiState.rankedDetail
                    val matchedGroup = uiState.matchedGroup
                    when {
                        matchedGroup == null && !uiState.searchFinished -> {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                Text(stringResource(R.string.online_detail_add_to_shelf))
                            }
                            Button(
                                onClick = {},
                                enabled = false,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.online_search_searching))
                            }
                        }

                        matchedGroup != null && uiState.selectedHitMissing -> {
                            Button(
                                onClick = onOpenSourceSheet,
                                enabled = !uiState.isAdding && matchedGroup.hits.isNotEmpty(),
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                Text(stringResource(R.string.book_detail_reselect_source))
                            }
                        }

                        matchedGroup != null -> {
                            OutlinedButton(
                                onClick = onAddToShelf,
                                enabled = !uiState.isAdding && uiState.activeHit != null,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                Text(stringResource(R.string.online_detail_add_to_shelf))
                            }
                            Button(
                                onClick = onAddFirstAndRead,
                                enabled = !uiState.isAdding && uiState.activeHit != null,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                if (uiState.isAdding) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.onPrimary,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(stringResource(R.string.online_detail_start_reading))
                            }
                        }

                        else -> {
                            if (ranked != null) {
                                val readOnSourceLabel = stringResource(
                                    if (ranked.book.platform == DiscoveryPlatform.JJWXC) {
                                        R.string.discovery_read_on_jjwxc
                                    } else {
                                        R.string.discovery_read_on_qidian
                                    },
                                )
                                val openOriginalSite = {
                                    runCatching {
                                        uriHandler.openUri(ranked.book.resolvedUrl)
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.discovery_open_url_failed),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    Unit
                                }
                                if (ranked.book.platform == DiscoveryPlatform.JJWXC) {
                                    Button(
                                        onClick = openOriginalSite,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        Text(readOnSourceLabel)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = openOriginalSite,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        Text(readOnSourceLabel)
                                    }
                                    Button(
                                        onClick = onRetrySearch,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        Text(stringResource(R.string.library_browse_retry))
                                    }
                                }
                            } else {
                                Button(
                                    onClick = onRetrySearch,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = YueJingSpacing.MinTouchTarget),
                                ) {
                                    Text(stringResource(R.string.library_browse_retry))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
