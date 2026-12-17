package com.yuejing.reader.feature.settings

import com.yuejing.reader.core.designsystem.component.userMessage
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BackupException
import com.yuejing.reader.core.data.BackupRepository
import com.yuejing.reader.core.data.BookNotes
import com.yuejing.reader.core.data.BookNotesSummary
import com.yuejing.reader.core.data.BookTime
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.model.Book
import kotlinx.coroutines.flow.map
import com.yuejing.reader.core.data.DayStat
import com.yuejing.reader.core.data.NotesRepository
import com.yuejing.reader.core.data.ReadingOverview
import com.yuejing.reader.core.data.ReadingStatsRepository
import com.yuejing.reader.core.data.RestoreSummary
import com.yuejing.reader.core.data.ThemeConfigRepository
import com.yuejing.reader.core.data.backup.BackupManifest
import com.yuejing.reader.core.model.CustomThemeConfig
import com.yuejing.reader.core.model.ThemePreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import javax.inject.Inject

internal sealed interface MinePage {
    data object Home : MinePage
    data object Recent : MinePage
    data object StatsDetail : MinePage
    data object NotesList : MinePage
    data class BookNotesDetail(val bookId: String) : MinePage
    data object Backup : MinePage
    data object About : MinePage
    data object ThemeConfig : MinePage
}

internal fun recentReadBooks(books: List<Book>): List<Book> =
    books.filter { !it.isDeleted && it.lastReadAt != null }.sortedByDescending { it.lastReadAt }

internal data class PendingRestore(
    val sourceUri: Uri,
    val manifest: BackupManifest,
)

internal data class BackupUiState(
    val includeBookFiles: Boolean = false,
    val includeFonts: Boolean = false,
    val estimatedSizeBytes: Long? = null,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val pendingRestore: PendingRestore? = null,
    val lastRestoreSummary: RestoreSummary? = null,
)

internal data class MineUiState(
    val todayEpochDay: Long = LocalDate.now().toEpochDay(),
    val currentPage: MinePage = MinePage.Home,
    val overview: ReadingOverview = ReadingOverview(0L, 0L, 0, emptyList()),
    val last30Days: List<DayStat> = emptyList(),
    val topBooks: List<BookTime> = emptyList(),
    val booksWithNotes: List<BookNotesSummary> = emptyList(),
    val currentBookNotes: BookNotes? = null,
    val backupState: BackupUiState = BackupUiState(),
    val themePreferences: ThemePreferences = ThemePreferences(),
    val transientMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class MineViewModel @Inject constructor(
    val insights: com.yuejing.reader.core.data.DiscoveryInsights,
    bookshelfRepository: BookshelfRepository,
    private val readingStatsRepository: ReadingStatsRepository,
    private val notesRepository: NotesRepository,
    private val backupRepository: BackupRepository,
    private val themeConfigRepository: ThemeConfigRepository,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val todayEpochDay = MutableStateFlow(LocalDate.now().toEpochDay())
    private val currentPage = MutableStateFlow<MinePage>(MinePage.Home)
    private val backupState = MutableStateFlow(BackupUiState())
    private val transientMessage = MutableStateFlow<String?>(null)

    val recentBooks = bookshelfRepository.observeBooks().map(::recentReadBooks)

    private val overviewFlow = todayEpochDay.flatMapLatest { today ->
        readingStatsRepository.observeOverview(today)
    }
    private val last30DaysFlow = todayEpochDay.flatMapLatest { today ->
        readingStatsRepository.observeDaily(today - 29L, today)
    }
    private val topBooksFlow = readingStatsRepository.observeTopBooks(10)
    private val booksWithNotesFlow = notesRepository.observeBooksWithNotes()
    private val currentBookNotesFlow = currentPage.flatMapLatest { page ->
        if (page is MinePage.BookNotesDetail) {
            notesRepository.observeBookNotes(page.bookId)
        } else {
            flowOf(null)
        }
    }

    private val statsTripleFlow = combine(
        overviewFlow,
        last30DaysFlow,
        topBooksFlow,
    ) { overview, daily30, top ->
        Triple(overview, daily30, top)
    }

    private val notesPairFlow = combine(
        booksWithNotesFlow,
        currentBookNotesFlow,
    ) { summaries, detail ->
        summaries to detail
    }

    val uiState: StateFlow<MineUiState> = combine(
        todayEpochDay,
        currentPage,
        statsTripleFlow,
        notesPairFlow,
        backupState,
    ) { today, page, stats, notes, backup ->
        MineUiState(
            todayEpochDay = today,
            currentPage = page,
            overview = stats.first,
            last30Days = stats.second,
            topBooks = stats.third,
            booksWithNotes = notes.first,
            currentBookNotes = notes.second,
            backupState = backup,
            transientMessage = transientMessage.value,
        )
    }.combine(themeConfigRepository.preferences) { state, themePrefs ->
        state.copy(themePreferences = themePrefs)
    }.combine(transientMessage) { state, msg ->
        state.copy(transientMessage = msg)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MineUiState(),
    )

    fun refreshTodayIfNeeded() {
        val nowDay = LocalDate.now().toEpochDay()
        if (todayEpochDay.value != nowDay) {
            todayEpochDay.value = nowDay
        }
    }

    fun navigateTo(page: MinePage) {
        currentPage.value = page
        if (page == MinePage.Backup) {
            refreshBackupEstimate()
        }
    }

    fun navigateBack(): Boolean {
        return when (currentPage.value) {
            MinePage.Home -> false
            is MinePage.BookNotesDetail -> {
                currentPage.value = MinePage.NotesList
                true
            }
            else -> {
                currentPage.value = MinePage.Home
                true
            }
        }
    }

    fun clearTransientMessage() {
        transientMessage.value = null
    }

    // ---- 主题配置 ----

    suspend fun importThemeJson(rawJson: String): Result<Unit> {
        val result = themeConfigRepository.importFromJson(rawJson)
        return result.map { imported ->
            val single = imported.autoApplied
            transientMessage.value = if (single != null) {
                appContext.getString(R.string.mine_theme_import_success_single, single.themeName)
            } else {
                appContext.getString(R.string.mine_theme_import_success_batch, imported.importedThemes.size)
            }
        }
    }

    suspend fun readTextFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(StandardCharsets.UTF_8).readText()
            }
        }.getOrNull()
    }

    fun selectLightTheme(themeName: String?) {
        viewModelScope.launch {
            themeConfigRepository.selectLightTheme(themeName)
        }
    }

    fun selectDarkTheme(themeName: String?) {
        viewModelScope.launch {
            themeConfigRepository.selectDarkTheme(themeName)
        }
    }

    fun deleteTheme(config: CustomThemeConfig) {
        viewModelScope.launch {
            themeConfigRepository.deleteTheme(config.themeName, config.isNightTheme)
            transientMessage.value = appContext.getString(R.string.mine_theme_deleted_toast, config.themeName)
        }
    }

    fun exportThemeJson(config: CustomThemeConfig): String =
        themeConfigRepository.exportThemeJson(config)

    // ---- Markdown 导出与分享 ----

    fun exportBookMarkdownToUri(bookId: String, targetUri: Uri) {
        viewModelScope.launch {
            val ok = runCatching {
                val md = notesRepository.markdownFor(bookId)
                writeTextToUri(targetUri, md)
            }.isSuccess
            transientMessage.value = appContext.getString(
                if (ok) R.string.mine_notes_exported else R.string.mine_notes_export_failed,
            )
        }
    }

    fun exportAllMarkdownToUri(targetUri: Uri) {
        viewModelScope.launch {
            val ok = runCatching {
                val md = notesRepository.markdownForAll()
                writeTextToUri(targetUri, md)
            }.isSuccess
            transientMessage.value = appContext.getString(
                if (ok) R.string.mine_notes_exported else R.string.mine_notes_export_failed,
            )
        }
    }

    suspend fun loadBookMarkdown(bookId: String): String? = runCatching {
        notesRepository.markdownFor(bookId)
    }.getOrNull()

    private suspend fun writeTextToUri(uri: Uri, content: String) = withContext(Dispatchers.IO) {
        val output = appContext.contentResolver.openOutputStream(uri)
            ?: error("Unable to open output stream")
        output.use { stream ->
            stream.write(content.toByteArray(StandardCharsets.UTF_8))
        }
    }

    // ---- 备份与恢复 ----

    fun setIncludeBookFiles(include: Boolean) {
        backupState.update { it.copy(includeBookFiles = include) }
        refreshBackupEstimate()
    }

    fun setIncludeFonts(include: Boolean) {
        backupState.update { it.copy(includeFonts = include) }
        refreshBackupEstimate()
    }

    private fun refreshBackupEstimate() {
        val current = backupState.value
        if (!current.includeBookFiles && !current.includeFonts) {
            backupState.update { it.copy(estimatedSizeBytes = null) }
            return
        }
        viewModelScope.launch {
            val bytes = runCatching {
                backupRepository.estimateSize(current.includeBookFiles, current.includeFonts)
            }.getOrNull()
            backupState.update { it.copy(estimatedSizeBytes = bytes) }
        }
    }

    fun exportBackup(targetUri: Uri) {
        val current = backupState.value
        if (current.isBusy) return
        viewModelScope.launch {
            backupState.update {
                it.copy(
                    isBusy = true,
                    statusMessage = null,
                    errorMessage = null,
                    lastRestoreSummary = null,
                )
            }
            try {
                backupRepository.export(targetUri, current.includeBookFiles, current.includeFonts)
                backupState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = appContext.getString(R.string.mine_backup_success),
                    )
                }
            } catch (e: BackupException) {
                backupState.update {
                    it.copy(isBusy = false, errorMessage = e.userMessage(appContext))
                }
            } catch (_: Exception) {
                backupState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = appContext.getString(R.string.mine_backup_failed),
                    )
                }
            }
        }
    }

    fun inspectBackupForRestore(sourceUri: Uri) {
        if (backupState.value.isBusy) return
        viewModelScope.launch {
            backupState.update {
                it.copy(
                    isBusy = true,
                    statusMessage = null,
                    errorMessage = null,
                    pendingRestore = null,
                )
            }
            try {
                val manifest = backupRepository.inspect(sourceUri)
                backupState.update {
                    it.copy(
                        isBusy = false,
                        pendingRestore = PendingRestore(sourceUri, manifest),
                    )
                }
            } catch (e: BackupException) {
                backupState.update {
                    it.copy(isBusy = false, errorMessage = e.userMessage(appContext))
                }
            } catch (_: Exception) {
                backupState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = appContext.getString(R.string.mine_restore_failed),
                    )
                }
            }
        }
    }

    fun dismissRestoreDialog() {
        backupState.update { it.copy(pendingRestore = null) }
    }

    fun confirmRestore(restoreSettings: Boolean) {
        val pending = backupState.value.pendingRestore ?: return
        viewModelScope.launch {
            backupState.update {
                it.copy(
                    isBusy = true,
                    pendingRestore = null,
                    statusMessage = null,
                    errorMessage = null,
                    lastRestoreSummary = null,
                )
            }
            try {
                val summary = backupRepository.restore(pending.sourceUri, restoreSettings)
                backupState.update {
                    it.copy(
                        isBusy = false,
                        lastRestoreSummary = summary,
                    )
                }
            } catch (e: BackupException) {
                backupState.update {
                    it.copy(isBusy = false, errorMessage = e.userMessage(appContext))
                }
            } catch (_: Exception) {
                backupState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = appContext.getString(R.string.mine_restore_failed),
                    )
                }
            }
        }
    }
}
