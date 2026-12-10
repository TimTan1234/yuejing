package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.designsystem.component.EmptyTabScreen
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType

@Composable
fun BookshelfScreen(modifier: Modifier = Modifier) {
    val viewModel: BookshelfViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BookshelfScreenContent(
        uiState = uiState,
        onBookClick = viewModel::openToc,
        onDismissToc = viewModel::closeToc,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookshelfScreenContent(
    uiState: BookshelfUiState,
    onBookClick: (Book) -> Unit,
    onDismissToc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.books.isEmpty()) {
        EmptyTabScreen(
            title = stringResource(R.string.bookshelf_title),
            emptyTitle = stringResource(R.string.bookshelf_empty_title),
            emptySubtitle = stringResource(R.string.bookshelf_empty_subtitle),
            modifier = modifier,
        )
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.bookshelf_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(
                    items = uiState.books,
                    key = { it.id },
                ) { book ->
                    BookshelfBookRow(
                        book = book,
                        onClick = { onBookClick(book) },
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                    )
                }
            }
        }
    }

    val selectedBook = uiState.selectedBook
    if (selectedBook != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissToc,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BookTocSheetContent(
                book = selectedBook,
                volumeGroups = uiState.volumeGroups,
            )
        }
    }
}

@Composable
private fun BookshelfBookRow(
    book: Book,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (book.author.isNotBlank()) {
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.bookshelf_chapter_count, book.totalChapters),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BookTocSheetContent(
    book: Book,
    volumeGroups: List<VolumeChapterGroup>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.85f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${stringResource(R.string.bookshelf_toc_title)} · ${
                    stringResource(R.string.bookshelf_chapter_count, book.totalChapters)
                }",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        if (volumeGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_toc_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                volumeGroups.forEachIndexed { groupIndex, group ->
                    val volumeTitle = group.volumeTitle
                    if (volumeTitle != null) {
                        item(key = "vol-$groupIndex-$volumeTitle") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = volumeTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    items(
                        items = group.chapters,
                        key = { "ch-${it.index}" },
                    ) { chapter ->
                        Text(
                            text = chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = YueJingThemeTokens.extendedColors.divider,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BookshelfScreenListPreview() {
    val sampleBook = Book(
        id = "book-1",
        bookKey = "sha256:abc",
        title = "山海异闻录",
        author = "青衣客",
        sourceType = SourceType.LOCAL_EPUB,
        totalChapters = 2,
        tocRegex = null,
        readStatus = ReadStatus.UNREAD,
        groupId = null,
        isPinned = false,
        pinnedAt = null,
        lastReadAt = null,
        addedAt = 0L,
        updatedAt = 0L,
        isDeleted = false,
    )
    YueJingTheme(darkTheme = false) {
        BookshelfScreenContent(
            uiState = BookshelfUiState(
                books = listOf(sampleBook),
                volumeGroups = listOf(
                    VolumeChapterGroup(
                        volumeTitle = "第一卷 初入山海",
                        chapters = listOf(
                            Chapter(0, "第一章 迷雾", "第一卷 初入山海"),
                            Chapter(1, "第二章 古道", "第一卷 初入山海"),
                        ),
                    ),
                ),
            ),
            onBookClick = {},
            onDismissToc = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun BookshelfScreenEmptyPreview() {
    YueJingTheme(darkTheme = true) {
        BookshelfScreenContent(
            uiState = BookshelfUiState(),
            onBookClick = {},
            onDismissToc = {},
        )
    }
}
