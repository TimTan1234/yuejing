package com.yuejing.reader.feature.settings

import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingToggleableRow
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.yuejing.reader.core.data.BookNotes
import com.yuejing.reader.core.data.BookNotesSummary
import com.yuejing.reader.core.data.BookTime
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.data.DayStat
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.HighlightNote
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private val BookmarkIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "MineBookmark",
        defaultWidth = 20.dp,
        defaultHeight = 20.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(17f, 3f)
            horizontalLineTo(7f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineTo(21f)
            lineTo(12f, 18f)
            lineTo(19f, 21f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
        }
    }.build()
}

@Composable
internal fun SubPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    YueJingSubPageScaffold {
        YueJingTopBar(title = title, onBack = onBack, actions = actions)
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
internal fun RecentReadingPage(books: List<Book>?, onReadBook: (String) -> Unit, onBack: () -> Unit) {
    val timestamp = remember { SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA) }
    SubPageScaffold(title = stringResource(R.string.mine_shortcut_recent), onBack = onBack) {
        when {
            books == null -> androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            books.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.mine_stats_top_books_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(YueJingSpacing.ScreenHorizontal),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(books, key = { it.id }) { book ->
                    Surface(
                        onClick = { onReadBook(book.id) },
                        color = YueJingThemeTokens.extendedColors.cardSurface,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                listOfNotNull(book.author.takeIf(String::isNotBlank),
                                    book.lastReadAt?.let { timestamp.format(Date(it)) }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatsDetailPage(
    todayEpochDay: Long,
    last30Days: List<DayStat>,
    topBooks: List<BookTime>,
    onBack: () -> Unit,
) {
    val dateFormatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd") }

    SubPageScaffold(
        title = stringResource(R.string.mine_stats_title),
        onBack = onBack,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(YueJingSpacing.ScreenHorizontal),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "chart_30_days") {
                Surface(
                    color = YueJingThemeTokens.extendedColors.cardSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.mine_stats_last_30_days),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        ThirtyDayBarChart(
                            days = last30Days,
                            todayEpochDay = todayEpochDay,
                        )
                    }
                }
            }

            item(key = "top_books_header") {
                Text(
                    text = stringResource(R.string.mine_stats_top_books),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                )
            }

            if (topBooks.isEmpty()) {
                item(key = "top_books_empty") {
                    Surface(
                        color = YueJingThemeTokens.extendedColors.cardSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.mine_stats_top_books_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = topBooks,
                    key = { idx, item -> "${item.bookId ?: item.title}-$idx" },
                ) { idx, bookTime ->
                    val lastDate = LocalDate.ofEpochDay(bookTime.lastEpochDay).format(dateFormatter)
                    Surface(
                        color = YueJingThemeTokens.extendedColors.cardSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (idx < 3) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.width(28.dp),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = bookTime.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.mine_stats_last_read, lastDate),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = formatReadingDuration(bookTime.seconds),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NotesSummaryPage(
    books: List<BookNotesSummary>,
    onBack: () -> Unit,
    onOpenBookNotes: (String) -> Unit,
    onExportAllMarkdown: (Uri) -> Unit,
) {
    val dateStamp = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }
    val defaultAllFilename = stringResource(R.string.mine_notes_default_all_filename, dateStamp)

    val exportAllLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            onExportAllMarkdown(uri)
        }
    }

    SubPageScaffold(
        title = stringResource(R.string.mine_notes_title),
        onBack = onBack,
        actions = {
            if (books.isNotEmpty()) {
                TextButton(onClick = { exportAllLauncher.launch(defaultAllFilename) }) {
                    Text(
                        text = stringResource(R.string.mine_notes_export_all),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
    ) {
        if (books.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                YueJingEmptyState(
                    title = stringResource(R.string.mine_notes_empty),
                    subtitle = stringResource(R.string.mine_notes_empty_guide),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(YueJingSpacing.ScreenHorizontal),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items = books, key = { it.book.id }) { summary ->
                    Surface(
                        color = YueJingThemeTokens.extendedColors.cardSurface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenBookNotes(summary.book.id) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NoteBookThumbnail(
                                title = summary.book.title,
                                coverPath = summary.coverPath,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = summary.book.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.mine_notes_summary_counts,
                                        summary.highlightCount,
                                        summary.bookmarkCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteBookThumbnail(
    title: String,
    coverPath: String?,
) {
    val file = remember(coverPath) {
        coverPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
    }
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .width(44.dp)
            .aspectRatio(3f / 4f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(0.5.dp, YueJingThemeTokens.extendedColors.divider, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = title.take(2),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private sealed interface BookNoteListItem {
    data class ChapterHeader(val chapterIndex: Int, val title: String) : BookNoteListItem
    data class HighlightRow(val note: HighlightNote) : BookNoteListItem
    data class BookmarkRow(val bookmark: Bookmark) : BookNoteListItem
}

@Composable
internal fun BookNotesDetailPage(
    bookNotes: BookNotes?,
    onBack: () -> Unit,
    onOpenNote: (bookId: String, chapterIndex: Int, charOffset: Int) -> Unit,
    onExportBookMarkdown: (bookId: String, Uri) -> Unit,
    onLoadBookMarkdownForShare: suspend (bookId: String) -> String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.mine_notes_share_title)
    var exportMenuExpanded by remember { mutableStateOf(false) }

    val book = bookNotes?.book
    val dateStamp = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }
    val safeBookTitle = remember(book?.title) {
        (book?.title ?: "").replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "book" }
    }
    val defaultFilename = stringResource(R.string.mine_notes_default_book_filename, safeBookTitle, dateStamp)

    val saveMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val id = book?.id
        if (uri != null && id != null) {
            onExportBookMarkdown(id, uri)
        }
    }

    SubPageScaffold(
        title = book?.title ?: stringResource(R.string.mine_notes_title),
        onBack = onBack,
        actions = {
            if (book != null) {
                Box {
                    TextButton(onClick = { exportMenuExpanded = true }) {
                        Text(
                            text = stringResource(R.string.mine_notes_export),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    DropdownMenu(
                        expanded = exportMenuExpanded,
                        onDismissRequest = { exportMenuExpanded = false },
                        containerColor = YueJingThemeTokens.extendedColors.cardSurface,
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mine_notes_export_save_md)) },
                            onClick = {
                                exportMenuExpanded = false
                                saveMdLauncher.launch(defaultFilename)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.mine_notes_export_share)) },
                            onClick = {
                                exportMenuExpanded = false
                                scope.launch {
                                    val md = onLoadBookMarkdownForShare(book.id) ?: return@launch
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, md)
                                        putExtra(Intent.EXTRA_SUBJECT, book.title)
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, shareTitle))
                                }
                            },
                        )
                    }
                }
            }
        },
    ) {
        if (bookNotes == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@SubPageScaffold
        }

        val rows = remember(bookNotes) { buildGroupedBookNoteItems(bookNotes) }
        val timeFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

        if (rows.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                YueJingEmptyState(
                    title = stringResource(R.string.mine_notes_book_empty),
                    subtitle = stringResource(R.string.mine_notes_book_empty_guide),
                )
            }
            return@SubPageScaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(YueJingSpacing.ScreenHorizontal),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(
                items = rows,
                key = { idx, item ->
                    when (item) {
                        is BookNoteListItem.ChapterHeader -> "hdr-${item.chapterIndex}-$idx"
                        is BookNoteListItem.HighlightRow -> "hl-${item.note.id}"
                        is BookNoteListItem.BookmarkRow -> "bm-${item.bookmark.id}"
                    }
                },
            ) { _, item ->
                when (item) {
                    is BookNoteListItem.ChapterHeader -> {
                        Text(
                            text = item.title.ifBlank {
                                stringResource(R.string.mine_notes_uncategorized_chapter, item.chapterIndex + 1)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                        )
                    }

                    is BookNoteListItem.HighlightRow -> {
                        val h = item.note
                        val barColor = remember(h.colorHex) {
                            runCatching { Color(android.graphics.Color.parseColor(h.colorHex)) }
                                .getOrElse { Color(0xFFF2C14E) }
                        }
                        Surface(
                            color = YueJingThemeTokens.extendedColors.cardSurface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOpenNote(bookNotes.book.id, h.chapterIndex, h.startOffset)
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(barColor),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = h.selectedText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    val noteText = h.noteContent
                                    if (!noteText.isNullOrBlank()) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.background,
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = noteText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = timeFmt.format(Date(h.createdAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    is BookNoteListItem.BookmarkRow -> {
                        val bm = item.bookmark
                        Surface(
                            color = YueJingThemeTokens.extendedColors.cardSurface,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOpenNote(bookNotes.book.id, bm.chapterIndex, bm.charOffset)
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = BookmarkIcon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (bm.excerpt.isNotBlank()) {
                                        Text(
                                            text = bm.excerpt,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = timeFmt.format(Date(bm.createdAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildGroupedBookNoteItems(bookNotes: BookNotes): List<BookNoteListItem> {
    val chapterTitleByIndex = bookNotes.chapters.associate { it.index to it.title }
    val highlightsByChapter = bookNotes.highlights
        .sortedWith(compareBy<HighlightNote> { it.chapterIndex }.thenBy { it.startOffset })
        .groupBy { it.chapterIndex }
    val bookmarksByChapter = bookNotes.bookmarks
        .sortedWith(compareBy<Bookmark> { it.chapterIndex }.thenBy { it.charOffset })
        .groupBy { it.chapterIndex }

    val chapterIndices = (highlightsByChapter.keys + bookmarksByChapter.keys).sorted()
    val result = mutableListOf<BookNoteListItem>()
    for (chIdx in chapterIndices) {
        val highlights = highlightsByChapter[chIdx].orEmpty()
        val bookmarks = bookmarksByChapter[chIdx].orEmpty()
        val title = chapterTitleByIndex[chIdx]
            ?: highlights.firstOrNull()?.chapterTitle
            ?: bookmarks.firstOrNull()?.chapterTitle
            ?: ""
        result += BookNoteListItem.ChapterHeader(chIdx, title)
        highlights.forEach { result += BookNoteListItem.HighlightRow(it) }
        bookmarks.forEach { result += BookNoteListItem.BookmarkRow(it) }
    }
    return result
}

@Composable
internal fun BackupRestorePage(
    state: BackupUiState,
    onBack: () -> Unit,
    onToggleIncludeBooks: (Boolean) -> Unit,
    onToggleIncludeFonts: (Boolean) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onSelectRestoreFile: (Uri) -> Unit,
    onDismissRestoreDialog: () -> Unit,
    onConfirmRestore: (restoreSettings: Boolean) -> Unit,
) {
    val backupStamp = remember { SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) }
    val defaultZipName = stringResource(R.string.mine_backup_default_filename, backupStamp)

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            onExportBackup(uri)
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onSelectRestoreFile(uri)
        }
    }

    SubPageScaffold(
        title = stringResource(R.string.mine_backup_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = YueJingThemeTokens.extendedColors.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.mine_backup_include_books),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.mine_backup_include_books_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.includeBookFiles,
                            enabled = !state.isBusy,
                            onCheckedChange = onToggleIncludeBooks,
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.mine_backup_include_fonts),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.mine_backup_include_fonts_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.includeFonts,
                            enabled = !state.isBusy,
                            onCheckedChange = onToggleIncludeFonts,
                        )
                    }

                    val estimated = state.estimatedSizeBytes
                    if ((state.includeBookFiles || state.includeFonts) && estimated != null) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = YueJingThemeTokens.extendedColors.divider,
                        )
                        Text(
                            text = stringResource(
                                R.string.mine_backup_estimated_size,
                                formatFileSize(estimated),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }

            Button(
                enabled = !state.isBusy,
                onClick = { createBackupLauncher.launch(defaultZipName) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.mine_backup_now))
            }

            OutlinedButton(
                enabled = !state.isBusy,
                onClick = { openBackupLauncher.launch(arrayOf("application/zip")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.mine_backup_restore))
            }

            if (state.isBusy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.mine_backup_in_progress),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.statusMessage?.let { msg ->
                Surface(
                    color = YueJingThemeTokens.extendedColors.cardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            state.errorMessage?.let { err ->
                Surface(
                    color = YueJingThemeTokens.extendedColors.cardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            state.lastRestoreSummary?.let { summary ->
                val summaryText = if (summary.missingFileBooks > 0) {
                    stringResource(
                        R.string.mine_restore_summary_with_missing,
                        summary.books,
                        summary.highlights,
                        summary.bookmarks,
                        summary.missingFileBooks,
                    )
                } else {
                    stringResource(
                        R.string.mine_restore_summary,
                        summary.books,
                        summary.highlights,
                        summary.bookmarks,
                    )
                }
                Surface(
                    color = YueJingThemeTokens.extendedColors.cardSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }

    state.pendingRestore?.let { pending ->
        var restoreSettings by rememberSaveable(pending.sourceUri.toString()) { mutableStateOf(true) }
        val timeFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
        val yesText = stringResource(R.string.mine_restore_yes)
        val noText = stringResource(R.string.mine_restore_no)
        val infoText = stringResource(
            R.string.mine_restore_confirm_info,
            timeFmt.format(Date(pending.manifest.createdAt)),
            pending.manifest.appVersion,
            if (pending.manifest.includesBookFiles) yesText else noText,
            if (pending.manifest.includesFonts) yesText else noText,
        )

        YueJingDialog(
            onDismissRequest = onDismissRestoreDialog,
            title = { Text(stringResource(R.string.mine_restore_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = infoText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    YueJingToggleableRow(
                        checked = restoreSettings,
                        onCheckedChange = { restoreSettings = it },
                        label = stringResource(R.string.mine_restore_include_settings),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onConfirmRestore(restoreSettings) }) {
                    Text(
                        text = stringResource(R.string.mine_restore_confirm_button),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRestoreDialog) {
                    Text(
                        text = stringResource(R.string.mine_restore_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
}

@Composable
internal fun AboutPage(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val versionInfo = remember(context) {
        runCatching {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            val name = pkg.versionName?.takeIf { it.isNotBlank() }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkg.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkg.versionCode.toLong()
            }
            if (name != null) name to code else null
        }.getOrNull()
    }
    val versionLabel = if (versionInfo != null) {
        stringResource(R.string.mine_about_version_with_code, versionInfo.first, versionInfo.second)
    } else {
        stringResource(R.string.mine_about_version_unknown)
    }
    val copiedToast = stringResource(R.string.mine_about_version_copied)
    val appName = stringResource(R.string.mine_about_app_name)

    SubPageScaffold(
        title = stringResource(R.string.mine_about_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = YueJingThemeTokens.extendedColors.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.profile_jingling),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape),
                    )
                    Text(
                        text = appName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = versionLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("app_version", "$appName $versionLabel"))
                            Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.mine_about_copy_version),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Surface(
                color = YueJingThemeTokens.extendedColors.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.mine_about_license_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.mine_about_license_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
