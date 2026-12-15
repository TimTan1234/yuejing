package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.commentsUrl
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook

@Composable
internal fun BookDetailComments(
    book: RankedBook,
    state: ReaderCommentsState,
    onExpand: (Boolean) -> Unit,
) {
    val jinjiang = book.platform == DiscoveryPlatform.JJWXC
    val expanded = state != ReaderCommentsState.Collapsed
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val type = MaterialTheme.typography
    fun open(url: String) {
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, R.string.discovery_open_url_failed, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .animateContentSize(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = YueJingSpacing.MinTouchTarget)
                .clickable { onExpand(!expanded) }
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(if (jinjiang) R.string.reader_comments_jinjiang else R.string.reader_comments_qidian),
                Modifier.weight(1f),
                style = type.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.reader_comments_spoiler),
                style = type.labelSmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                stringResource(if (expanded) R.string.book_detail_collapse else R.string.book_detail_expand),
                style = type.labelMedium,
                color = colors.primary,
            )
        }
        if (!expanded) return@Column
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (state) {
                ReaderCommentsState.Collapsed -> Unit
                ReaderCommentsState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                ReaderCommentsState.Failed -> Text(
                    stringResource(R.string.reader_comments_failed),
                    style = type.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                is ReaderCommentsState.Loaded -> {
                    if (state.items.isEmpty()) {
                        Text(
                            stringResource(if (jinjiang) R.string.reader_comments_empty else R.string.reader_discussions_empty),
                            style = type.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    state.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                        }
                        var commentExpanded by remember(item.id) { mutableStateOf(false) }
                        var hasOverflow by remember(item.id) { mutableStateOf(false) }
                        val chapter = item.chapter?.let { stringResource(R.string.reader_comments_chapter, it) }
                        val subMeta = listOfNotNull(chapter, item.postedAt.take(10).takeIf(String::isNotBlank))
                            .joinToString(" · ")
                        val openItemCd = stringResource(R.string.reader_comments_open_item_cd)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = item.author.ifBlank { stringResource(R.string.online_detail_author_unknown) },
                                    style = type.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (jinjiang) {
                                    Text(
                                        text = stringResource(R.string.reader_comments_open_item),
                                        style = type.labelSmall,
                                        color = colors.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable(
                                                role = Role.Button,
                                                onClickLabel = openItemCd,
                                                onClick = { open(book.commentsUrl() + "&commentid=" + item.id) },
                                            )
                                            .semantics { contentDescription = openItemCd }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            if (subMeta.isNotEmpty()) {
                                Text(
                                    text = subMeta,
                                    style = type.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = item.text,
                                style = type.bodyMedium,
                                color = colors.onSurface,
                                maxLines = if (commentExpanded) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                                onTextLayout = { layoutResult ->
                                    if (!commentExpanded) {
                                        hasOverflow = layoutResult.hasVisualOverflow
                                    }
                                },
                                modifier = if (hasOverflow || commentExpanded) {
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { commentExpanded = !commentExpanded }
                                } else {
                                    Modifier.fillMaxWidth()
                                },
                            )
                            if (hasOverflow || commentExpanded) {
                                Text(
                                    text = stringResource(
                                        if (commentExpanded) R.string.book_detail_collapse else R.string.book_detail_expand,
                                    ),
                                    style = type.labelSmall,
                                    color = colors.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { commentExpanded = !commentExpanded }
                                        .padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                if (state == ReaderCommentsState.Failed) {
                    TextButton(
                        onClick = { onExpand(true) },
                        modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                    ) {
                        Text(stringResource(R.string.library_browse_retry))
                    }
                }
                TextButton(
                    onClick = { open(book.commentsUrl()) },
                    modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                ) {
                    Text(stringResource(if (jinjiang) R.string.reader_comments_open_jinjiang else R.string.reader_comments_open_qidian))
                }
            }
        }
    }
}
