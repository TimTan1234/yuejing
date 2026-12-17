package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.designsystem.component.userMessage
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.yuejing.reader.core.data.AnnotationRepository
import com.yuejing.reader.core.data.BookSearchRepository
import com.yuejing.reader.core.data.FontRepository
import com.yuejing.reader.core.data.OnlineBookRepository
import com.yuejing.reader.core.data.ReaderBook
import com.yuejing.reader.core.data.ReaderFont
import com.yuejing.reader.core.data.ReaderRepository
import com.yuejing.reader.core.data.ReadingStatsRepository
import com.yuejing.reader.core.datastore.ReaderSettingsDataSource
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.CacheProgress
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.TapAction
import com.yuejing.reader.core.model.TapZoneMode
import com.yuejing.reader.core.model.resetTypography
import com.yuejing.reader.core.readerengine.ChapterLayout
import com.yuejing.reader.core.readerengine.ChapterTypesetter
import com.yuejing.reader.core.readerengine.ContentBlock
import com.yuejing.reader.core.readerengine.Page
import com.yuejing.reader.core.readerengine.PlacedImage
import com.yuejing.reader.core.readerengine.SearchHit
import com.yuejing.reader.core.readerengine.TypesetSpec
import com.yuejing.reader.core.readerengine.VolumeCover
import com.yuejing.reader.core.readerengine.shortPhraseRange
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

internal enum class ReaderPanel {
    NONE,
    TOC,
    SETTINGS,
    MORE_SETTINGS,
    TAP_ZONES,
    SEARCH,
}

internal data class ReaderUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val bookTitle: String = "",
    val chapters: List<Chapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val settings: ReaderSettings = ReaderSettings(),
    val windowBrightness: Float = -1f,
    val pageTriple: ReaderPageTriple? = null,
    val scrollProgress: Float? = null,
    val scrollSnapshot: ReaderScrollSnapshot? = null,
    val isMenuVisible: Boolean = false,
    val activePanel: ReaderPanel = ReaderPanel.NONE,
    val fonts: List<ReaderFont> = emptyList(),
    val isCurrentFontVariable: Boolean = false,
    val viewportWidthDp: Float = 360f,
    val fontImportError: String? = null,
    val bookmarks: List<Bookmark> = emptyList(),
    val highlights: List<HighlightNote> = emptyList(),
    val isCurrentPageBookmarked: Boolean = false,
    val activeSelection: ActiveSelection? = null,
    val editingHighlight: HighlightNote? = null,
    val editingHighlightDraft: String = "",
    val isHighlightBusy: Boolean = false,
    val highlightSaveError: String? = null,
    val highlightSheetInstanceKey: Int = 0,
    val searchQuery: String = "",
    val searchResults: List<SearchHit> = emptyList(),
    val isSearchingBook: Boolean = false,
    val searchLimitReached: Boolean = false,
    val searchCachedChaptersOnly: Boolean = false,
    val returnToSearchOnBack: Boolean = false,
    val isOnlineBook: Boolean = false,
    val cacheProgress: CacheProgress? = null,
    val changeSourceSheetOpen: Boolean = false,
    val changeSourceSearchState: OnlineSearchState = OnlineSearchState(
        keyword = "",
        groups = emptyList(),
        doneSources = 0,
        totalSources = 0,
        failedSources = 0,
        finished = true,
    ),
    val currentSourceId: String? = null,
    val isChangingSource: Boolean = false,
    val changeSourceError: String? = null,
) {
    val isAnyOverlayOpen: Boolean
        get() = isMenuVisible || activePanel != ReaderPanel.NONE || editingHighlight != null || changeSourceSheetOpen
}

internal sealed interface CacheToastEvent {
    data object AlreadyRunning : CacheToastEvent
    data class Finished(val progress: CacheProgress) : CacheToastEvent
}

@HiltViewModel
internal class ReaderViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val readerRepository: ReaderRepository,
    private val settingsDataSource: ReaderSettingsDataSource,
    private val fontRepository: FontRepository,
    private val annotationRepository: AnnotationRepository,
    private val bookSearchRepository: BookSearchRepository,
    private val readingStatsRepository: ReadingStatsRepository,
    private val onlineBookRepository: OnlineBookRepository,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val route: ReaderRoute = savedStateHandle.toRoute<ReaderRoute>()
    val bookId: String = route.bookId
    private val initialChapterIndex: Int? = route.chapterIndex
    private val initialCharOffset: Int? = route.charOffset
    val fontManager = ReaderFontManager(appContext)

    private val _uiState = MutableStateFlow(ReaderUiState(
        windowBrightness = normalizeReaderBrightness(savedStateHandle[KEY_WINDOW_BRIGHTNESS] ?: -1f),
    ))
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var readerBook: ReaderBook? = null
    private var currentSettings: ReaderSettings = ReaderSettings()
    private var viewportWidthPx = 0
    private var viewportHeightPx = 0
    private var cutoutTopPx = 0

    private var currentChapterIndex = 0
    private var currentPageIndex = 0
    private var anchorRawOffset: Int? = null
    private var scrollViewportEndOffset: Int = Int.MAX_VALUE
    private var scrollJumpToken = 0L

    private val chapterLayouts = LinkedHashMap<Int, ChapterLayout>()
    private val chapterBlocks = LinkedHashMap<Int, List<ContentBlock>>()
    private val loadingChapters = ReaderLayoutRequests<LayoutRequestKey, ChapterLayout?>(viewModelScope)

    private var bookmarksCache: List<Bookmark> = emptyList()
    private var highlightsCache: List<HighlightNote> = emptyList()
    private var annotationsVersion = 0
    private var tempSearchHighlight: TempSearchHighlight? = null
    private var tempHighlightJob: Job? = null
    private var searchJob: Job? = null

    // 阅读时长计时（单调时钟 SystemClock.elapsedRealtime）
    private var isResumed = false
    private var lastInteractionElapsedMs = 0L
    private var lastTickElapsedMs = 0L
    private var pendingRemainderMs = 0L
    private val pendingSecondsByDay = LinkedHashMap<Long, Long>()
    private var readingTimerJob: Job? = null

    private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val loadingImages = ConcurrentHashMap.newKeySet<String>()
    private var imagesVersion = 0

    private var layoutJob: Job? = null
    private val progressSaver = ReaderProgressSaver(viewModelScope) { snapshot ->
        readerRepository.saveProgress(
            bookId = bookId,
            chapterIndex = snapshot.chapterIndex,
            charOffset = snapshot.charOffset,
            progressPercent = snapshot.progressPercent,
            finished = snapshot.finished,
        )
    }
    private var loadedTocVersion: Long? = null
    private var findSourcesJob: Job? = null
    private var throttledSettingsJob: Job? = null
    private var pendingSettingsTransform: ((ReaderSettings) -> ReaderSettings)? = null
    private var lastSettingsWriteTimeMs = 0L
    private var lastLayoutKey: LayoutConfigKey? = null
    private val _cacheToastEvents = Channel<CacheToastEvent>(Channel.BUFFERED)
    val cacheToastEvents = _cacheToastEvents.receiveAsFlow()
    private val noteDraftStore = HighlightNoteDraftStore(savedStateHandle)
    private val highlightWriteMutex = Mutex()
    private var highlightDraftVersion: Long = 0L

    init {
        observeSettings()
        observeFonts()
        observeAnnotations()
        observeCacheProgress()
        openBook()
    }

    private fun observeCacheProgress() {
        viewModelScope.launch {
            var wasRunning = false
            onlineBookRepository.cacheProgress.collect { map ->
                val progress = map[bookId]
                _uiState.update { it.copy(cacheProgress = progress) }
                val running = progress?.running == true
                if (wasRunning && progress != null && !running) {
                    _cacheToastEvents.send(CacheToastEvent.Finished(progress))
                }
                wasRunning = running
            }
        }
    }

    fun openChangeSource() {
        findSourcesJob?.cancel()
        _uiState.update {
            it.copy(
                isMenuVisible = false,
                changeSourceSheetOpen = true,
                isChangingSource = false,
                changeSourceError = null,
                changeSourceSearchState = OnlineSearchState(
                    keyword = it.bookTitle,
                    groups = emptyList(),
                    doneSources = 0,
                    totalSources = 0,
                    failedSources = 0,
                    finished = false,
                ),
            )
        }
        viewModelScope.launch {
            val currentId = runCatching { onlineBookRepository.currentSourceId(bookId) }.getOrNull()
            _uiState.update { it.copy(currentSourceId = currentId) }
        }
        findSourcesJob = viewModelScope.launch {
            onlineBookRepository.findSources(bookId).collect { state ->
                _uiState.update { it.copy(changeSourceSearchState = state) }
            }
        }
    }

    fun dismissChangeSource() {
        if (_uiState.value.isChangingSource) return
        findSourcesJob?.cancel()
        findSourcesJob = null
        _uiState.update {
            it.copy(
                changeSourceSheetOpen = false,
                changeSourceError = null,
            )
        }
    }

    fun selectChangeSource(hit: OnlineSearchHit) {
        val state = _uiState.value
        if (state.isChangingSource || hit.sourceId == state.currentSourceId) return
        viewModelScope.launch {
            _uiState.update { it.copy(isChangingSource = true, changeSourceError = null) }
            try {
                progressSaver.flush()?.join()
                onlineBookRepository.changeSource(bookId, hit)
                progressSaver.reset()
                findSourcesJob?.cancel()
                findSourcesJob = null
                _uiState.update {
                    it.copy(
                        changeSourceSheetOpen = false,
                        isChangingSource = false,
                        changeSourceError = null,
                    )
                }
                reloadFromSavedProgress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isChangingSource = false,
                        changeSourceError = e.userMessage(appContext),
                    )
                }
            }
        }
    }

    private fun reloadFromSavedProgress() {
        layoutJob?.cancel()
        chapterLayouts.clear()
        chapterBlocks.clear()
        loadingChapters.cancelAll()
        readerBook = null
        _uiState.update { it.copy(pageTriple = null, scrollSnapshot = null, isLoading = true) }
        openBook(useRoutePosition = false)
    }

    /** The detail page can change the source or extend the chapter list while this reader is in the back stack. */
    private fun reloadIfTocChanged() {
        if (readerBook == null || _uiState.value.isChangingSource) return
        viewModelScope.launch {
            progressSaver.flush()?.join()
            val version = runCatching { onlineBookRepository.tocVersion(bookId) }.getOrNull() ?: return@launch
            if (version == loadedTocVersion || readerBook == null || _uiState.value.isChangingSource) return@launch
            progressSaver.reset()
            reloadFromSavedProgress()
        }
    }

    fun cacheNext50Chapters() {
        startBatchCaching(count = 50)
    }

    fun cacheAllChapters() {
        startBatchCaching(count = null)
    }

    fun cancelCaching() {
        onlineBookRepository.cancelCaching(bookId)
    }

    private fun startBatchCaching(count: Int?) {
        val started = onlineBookRepository.startCaching(bookId, currentChapterIndex, count)
        if (!started) {
            _cacheToastEvents.trySend(CacheToastEvent.AlreadyRunning)
        }
    }

    private fun observeAnnotations() {
        viewModelScope.launch {
            annotationRepository.observeBookmarks(bookId).collect { list ->
                bookmarksCache = list
                annotationsVersion++
                _uiState.update { it.copy(bookmarks = list) }
                emitDisplayState(jumpScrollToAnchor = false)
            }
        }
        viewModelScope.launch {
            annotationRepository.observeHighlights(bookId).collect { list ->
                highlightsCache = list
                annotationsVersion++
                _uiState.update { state ->
                    val persistedEditId = savedStateHandle.get<String>(KEY_EDITING_HIGHLIGHT_ID)
                    val targetEditId = state.editingHighlight?.id ?: persistedEditId
                    val updatedEditing = targetEditId?.let { id ->
                        list.firstOrNull { it.id == id }
                    }
                    if (updatedEditing == null && persistedEditId != null && list.isNotEmpty()) {
                        savedStateHandle.remove<String>(KEY_EDITING_HIGHLIGHT_ID)
                    }
                    val resolvedDraft = if (updatedEditing != null) {
                        if (state.editingHighlight?.id == updatedEditing.id) {
                            state.editingHighlightDraft
                        } else {
                            noteDraftStore.resolveDraft(bookId, updatedEditing.id, updatedEditing.noteContent)
                        }
                    } else {
                        ""
                    }
                    state.copy(
                        highlights = list,
                        editingHighlight = updatedEditing,
                        editingHighlightDraft = resolvedDraft,
                    )
                }
                emitDisplayState(jumpScrollToAnchor = false)
            }
        }
    }

    private fun observeFonts() {
        viewModelScope.launch {
            fontRepository.fonts.collect { fontList ->
                fontManager.updateFonts(fontList)
                val isVar = fontManager.isVariableFont(currentSettings.fontId)
                _uiState.update {
                    it.copy(
                        fonts = fontList,
                        isCurrentFontVariable = isVar,
                    )
                }
                if (readerBook != null && viewportWidthPx > 0 && viewportHeightPx > 0 &&
                    currentSettings.fontId.startsWith(ReaderFontManager.FILE_FONT_PREFIX)
                ) {
                    relayoutFromCurrentPosition()
                }
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsDataSource.settings.collect { newSettings ->
                val changed = newSettings != currentSettings
                val needsRelayout = hasLayoutRelevantChange(currentSettings, newSettings)
                currentSettings = newSettings
                val isVar = fontManager.isVariableFont(newSettings.fontId)
                _uiState.update {
                    it.copy(
                        settings = newSettings,
                        isCurrentFontVariable = isVar,
                    )
                }
                if (changed && readerBook != null && viewportWidthPx > 0 && viewportHeightPx > 0) {
                    if (needsRelayout) {
                        relayoutFromCurrentPosition()
                    } else {
                        emitDisplayState(jumpScrollToAnchor = false)
                    }
                }
            }
        }
    }

    private fun hasLayoutRelevantChange(old: ReaderSettings, new: ReaderSettings): Boolean {
        return old.forTypesetting() != new.forTypesetting()
    }

    fun retry() {
        if (readerBook == null) {
            openBook()
        } else if (_uiState.value.pageTriple != null || _uiState.value.scrollSnapshot != null) {
            relayoutFromCurrentPosition()
        } else {
            ensureChapterReadyAndPreload(targetChapter = currentChapterIndex, jumpToLastPage = false)
        }
    }

    private fun openBook(useRoutePosition: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val tocVersion = onlineBookRepository.tocVersion(bookId)
                val loaded = readerRepository.openBook(bookId)
                loadedTocVersion = tocVersion
                readerBook = loaded
                val targetCh = initialChapterIndex.takeIf { useRoutePosition }
                val targetOffset = initialCharOffset.takeIf { useRoutePosition }
                val progress = loaded.progress
                if (targetCh != null && targetOffset != null && loaded.chapters.isNotEmpty()) {
                    currentChapterIndex = targetCh.coerceIn(0, loaded.chapters.lastIndex)
                    anchorRawOffset = targetOffset.coerceAtLeast(0)
                } else if (progress != null && loaded.chapters.isNotEmpty()) {
                    currentChapterIndex = progress.chapterIndex.coerceIn(0, loaded.chapters.lastIndex)
                    anchorRawOffset = progress.charOffset.coerceAtLeast(0)
                } else {
                    currentChapterIndex = 0
                    currentPageIndex = 0
                    anchorRawOffset = null
                }
                _uiState.update {
                    it.copy(
                        bookTitle = loaded.book.title,
                        chapters = loaded.chapters,
                        currentChapterIndex = currentChapterIndex,
                        isOnlineBook = loaded.book.sourceType == SourceType.BOOK_SOURCE,
                    )
                }
                if (viewportWidthPx > 0 && viewportHeightPx > 0) {
                    relayoutFromCurrentPosition()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.userMessage(appContext),
                    )
                }
            }
        }
    }

    fun onViewportChanged(widthPx: Int, heightPx: Int, cutoutTop: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        val sizeChanged = widthPx != viewportWidthPx || heightPx != viewportHeightPx
        val cutoutChanged = cutoutTop != cutoutTopPx
        viewportWidthPx = widthPx
        viewportHeightPx = heightPx
        cutoutTopPx = cutoutTop
        val density = appContext.resources.displayMetrics.density
        if (density > 0f) {
            _uiState.update { it.copy(viewportWidthDp = widthPx / density) }
        }

        if (readerBook == null) return
        if (sizeChanged || lastLayoutKey == null) {
            relayoutFromCurrentPosition()
        } else if (cutoutChanged) {
            emitDisplayState(jumpScrollToAnchor = false)
        }
    }

    fun onReaderResumed() {
        reloadIfTocChanged()
        val now = SystemClock.elapsedRealtime()
        isResumed = true
        lastInteractionElapsedMs = now
        lastTickElapsedMs = now
        readingTimerJob?.cancel()
        readingTimerJob = viewModelScope.launch {
            while (isResumed) {
                delay(1_000L)
                tickReadingTimer(flushIfThresholdReached = true)
            }
        }
    }

    fun onUserInteraction() {
        val now = SystemClock.elapsedRealtime()
        if (isResumed && now - lastInteractionElapsedMs > IDLE_TIMEOUT_MS) {
            // 从超时暂停恢复时重置上次 tick 起点，避免把空闲期计入
            lastTickElapsedMs = now
        }
        lastInteractionElapsedMs = now
    }

    fun onReaderStopped() {
        commitPendingSettings()
        if (isResumed) {
            tickReadingTimer(flushIfThresholdReached = false)
            isResumed = false
        }
        readingTimerJob?.cancel()
        readingTimerJob = null
        flushReadingTimeNow()
    }

    private fun tickReadingTimer(flushIfThresholdReached: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val deltaMs = (now - lastTickElapsedMs).coerceAtLeast(0L)
        lastTickElapsedMs = now
        if (now - lastInteractionElapsedMs > IDLE_TIMEOUT_MS) {
            return
        }
        val totalMs = pendingRemainderMs + deltaMs
        val wholeSeconds = totalMs / 1_000L
        pendingRemainderMs = totalMs % 1_000L
        if (wholeSeconds > 0L) {
            val todayEpochDay = LocalDate.now().toEpochDay()
            pendingSecondsByDay[todayEpochDay] = (pendingSecondsByDay[todayEpochDay] ?: 0L) + wholeSeconds
        }
        if (flushIfThresholdReached && pendingSecondsByDay.values.sum() >= FLUSH_INTERVAL_SECONDS) {
            flushReadingTimeNow()
        }
    }

    private fun flushReadingTimeNow() {
        if (pendingSecondsByDay.isEmpty()) return
        val batch = pendingSecondsByDay.entries.map { it.key to it.value }
        pendingSecondsByDay.clear()
        viewModelScope.launch(NonCancellable) {
            for ((epochDay, seconds) in batch) {
                if (seconds > 0L) {
                    runCatching {
                        readingStatsRepository.addReadingTime(bookId, seconds, epochDay)
                    }
                }
            }
        }
    }

    fun toggleMenu() {
        onUserInteraction()
        _uiState.update { state ->
            if (state.activePanel != ReaderPanel.NONE) {
                state.copy(activePanel = ReaderPanel.NONE, isMenuVisible = false)
            } else {
                state.copy(isMenuVisible = !state.isMenuVisible)
            }
        }
    }

    fun hideMenu() {
        _uiState.update { it.copy(isMenuVisible = false, activePanel = ReaderPanel.NONE) }
    }

    suspend fun cachedChapters(): Set<Int> = withContext(Dispatchers.IO) {
        onlineBookRepository.cachedChapterIndices(bookId)
    }

    fun openPanel(panel: ReaderPanel) {
        commitPendingSettings()
        _uiState.update {
            it.copy(
                activePanel = panel,
                isMenuVisible = panel == ReaderPanel.NONE && it.isMenuVisible,
                fontImportError = if (panel == ReaderPanel.SETTINGS) null else it.fontImportError,
            )
        }
    }

    fun navigateBackPanel(): Boolean {
        commitPendingSettings()
        val state = _uiState.value
        if (state.editingHighlight != null) {
            dismissHighlightEditor()
            return true
        }
        if (state.activeSelection != null) {
            clearSelection()
            return true
        }
        return when (state.activePanel) {
            ReaderPanel.TAP_ZONES -> {
                _uiState.update { it.copy(activePanel = ReaderPanel.MORE_SETTINGS) }
                true
            }
            ReaderPanel.MORE_SETTINGS -> {
                _uiState.update { it.copy(activePanel = ReaderPanel.SETTINGS) }
                true
            }
            ReaderPanel.SEARCH -> {
                _uiState.update {
                    it.copy(
                        activePanel = ReaderPanel.NONE,
                        isMenuVisible = false,
                        returnToSearchOnBack = false,
                    )
                }
                true
            }
            ReaderPanel.SETTINGS, ReaderPanel.TOC -> {
                _uiState.update { it.copy(activePanel = ReaderPanel.NONE, isMenuVisible = false) }
                true
            }
            ReaderPanel.NONE -> {
                if (state.isMenuVisible) {
                    _uiState.update { it.copy(isMenuVisible = false) }
                    true
                } else if (state.returnToSearchOnBack) {
                    _uiState.update {
                        it.copy(
                            activePanel = ReaderPanel.SEARCH,
                            returnToSearchOnBack = false,
                        )
                    }
                    true
                } else {
                    false
                }
            }
        }
    }

    fun setWindowBrightness(value: Float) {
        val brightness = normalizeReaderBrightness(value)
        savedStateHandle[KEY_WINDOW_BRIGHTNESS] = brightness
        _uiState.update { it.copy(windowBrightness = brightness) }
    }

    fun updateSettingsImmediate(transform: (ReaderSettings) -> ReaderSettings) {
        throttledSettingsJob?.cancel()
        pendingSettingsTransform = null
        lastSettingsWriteTimeMs = System.currentTimeMillis()
        viewModelScope.launch {
            settingsDataSource.update(transform)
        }
    }

    fun updateSettingsThrottled(transform: (ReaderSettings) -> ReaderSettings) {
        pendingSettingsTransform = transform
        val now = System.currentTimeMillis()
        val elapsed = now - lastSettingsWriteTimeMs
        if (elapsed >= SLIDER_THROTTLE_MS) {
            flushPendingSettings()
        } else if (throttledSettingsJob?.isActive != true) {
            throttledSettingsJob = viewModelScope.launch {
                delay(SLIDER_THROTTLE_MS - elapsed)
                flushPendingSettings()
            }
        }
    }

    fun commitPendingSettings() {
        throttledSettingsJob?.cancel()
        throttledSettingsJob = null
        flushPendingSettings()
    }

    private fun flushPendingSettings() {
        val transform = pendingSettingsTransform ?: return
        pendingSettingsTransform = null
        lastSettingsWriteTimeMs = System.currentTimeMillis()
        viewModelScope.launch {
            settingsDataSource.update(transform)
        }
    }

    fun toggleDayNight() {
        updateSettingsImmediate { s ->
            val isDark = s.colorPreset == ReaderColorPreset.CHARCOAL_DARK ||
                s.colorPreset == ReaderColorPreset.AMOLED_BLACK
            if (isDark) {
                val targetLight = if (
                    s.lastLightPreset == ReaderColorPreset.CHARCOAL_DARK ||
                    s.lastLightPreset == ReaderColorPreset.AMOLED_BLACK
                ) {
                    ReaderColorPreset.MINIMAL_WHITE
                } else {
                    s.lastLightPreset
                }
                s.copy(colorPreset = targetLight)
            } else {
                s.copy(
                    colorPreset = ReaderColorPreset.CHARCOAL_DARK,
                    lastLightPreset = s.colorPreset,
                )
            }
        }
    }

    fun selectColorPreset(preset: ReaderColorPreset) {
        updateSettingsImmediate { s ->
            val isLight = preset != ReaderColorPreset.CHARCOAL_DARK &&
                preset != ReaderColorPreset.AMOLED_BLACK
            if (isLight) {
                s.copy(colorPreset = preset, lastLightPreset = preset)
            } else {
                s.copy(colorPreset = preset)
            }
        }
    }

    fun stepFontSize(deltaSp: Float) {
        updateSettingsImmediate { s ->
            val next = ((s.fontSizeSp + deltaSp) * 2f).roundToInt() / 2f
            s.copy(fontSizeSp = next.coerceIn(14f, 32f))
        }
    }

    fun resetTypography() {
        updateSettingsImmediate { it.resetTypography() }
    }

    fun selectFont(fontId: String) {
        updateSettingsImmediate { it.copy(fontId = fontId) }
    }

    fun importFonts(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val result = fontRepository.import(uris)
            val err = when {
                result.failedNames.isEmpty() -> null
                result.imported.isEmpty() -> appContext.getString(R.string.reader_fonts_invalid_file)
                else -> appContext.getString(
                    R.string.reader_fonts_import_partial_failed,
                    result.failedNames.joinToString("、"),
                )
            }
            _uiState.update { it.copy(fontImportError = err) }
        }
    }

    fun clearFontImportError() {
        _uiState.update { it.copy(fontImportError = null) }
    }

    fun deleteFont(fontId: String) {
        viewModelScope.launch {
            fontRepository.delete(fontId)
            fontManager.clearCacheForFont(fontId)
            if (currentSettings.fontId == fontId) {
                settingsDataSource.update {
                    it.copy(fontId = ReaderFontManager.HANYI_ZHONGHEI_JIAN_ID)
                }
            }
        }
    }

    fun selectPageTurnMode(mode: PageTurnMode) {
        updateSettingsImmediate { it.copy(pageTurnMode = mode) }
    }

    fun onScrollSettled(
        chapterIndex: Int,
        rawOffset: Int,
        viewportEndOffset: Int,
        progressPercent: Float,
        finished: Boolean,
        restoredProgrammatically: Boolean,
    ) {
        val chapterChanged = chapterIndex != currentChapterIndex
        val settled = settledReaderAnchor(
            anchorRawOffset?.let { ReaderAnchor(currentChapterIndex, it) },
            chapterIndex, rawOffset, restoredProgrammatically,
        )
        currentChapterIndex = chapterIndex
        anchorRawOffset = settled.rawOffset
        scrollViewportEndOffset = viewportEndOffset
        _uiState.update { it.copy(scrollProgress = progressPercent) }
        onUserInteraction()
        updateBookmarkFlag()
        if (chapterChanged) {
            _uiState.update { it.copy(currentChapterIndex = chapterIndex) }
            pruneCacheAround(chapterIndex)
            emitScrollSnapshot(jumpToAnchor = false)
        }
        progressSaver.schedule(ProgressSnapshot(chapterIndex, settled.rawOffset, progressPercent, finished))
    }

    // ---- 选字、划线、想法 ----

    fun startSelection(chapterIndex: Int, rawOffset: Int) {
        val blocks = chapterBlocks[chapterIndex] ?: return
        val range = shortPhraseRange(blocks, rawOffset) ?: return
        val start = range.first
        val end = range.last + 1
        if (start >= end) return
        val text = extractTextFromBlocks(blocks, start, end)
        if (text.isEmpty()) return
        _uiState.update {
            it.copy(
                activeSelection = ActiveSelection(chapterIndex, start, end, text),
                isMenuVisible = false,
            )
        }
        emitDisplayState(jumpScrollToAnchor = false)
    }

    fun updateSelectionRange(chapterIndex: Int, startOffset: Int, endOffset: Int) {
        if (startOffset >= endOffset) return
        val blocks = chapterBlocks[chapterIndex] ?: return
        val text = extractTextFromBlocks(blocks, startOffset, endOffset)
        _uiState.update {
            it.copy(
                activeSelection = ActiveSelection(chapterIndex, startOffset, endOffset, text),
            )
        }
        emitDisplayState(jumpScrollToAnchor = false)
    }

    fun clearSelection() {
        if (_uiState.value.activeSelection == null) return
        _uiState.update { it.copy(activeSelection = null) }
        emitDisplayState(jumpScrollToAnchor = false)
    }

    fun createHighlightFromSelection(colorHex: String, openNoteEditor: Boolean) {
        val sel = _uiState.value.activeSelection ?: return
        clearSelection()
        viewModelScope.launch {
            val id = annotationRepository.addHighlight(
                bookId = bookId,
                chapterIndex = sel.chapterIndex,
                start = sel.startOffset,
                end = sel.endOffset,
                selectedText = sel.selectedText,
                colorHex = colorHex,
                note = null,
            )
            if (openNoteEditor) {
                val created = highlightsCache.firstOrNull { it.id == id }
                    ?: HighlightNote(
                        id = id,
                        bookKey = readerBook?.book?.bookKey.orEmpty(),
                        chapterIndex = sel.chapterIndex,
                        startOffset = sel.startOffset,
                        endOffset = sel.endOffset,
                        globalStartOffset = null,
                        globalEndOffset = null,
                        chapterTitle = readerBook?.chapters?.getOrNull(sel.chapterIndex)?.title.orEmpty(),
                        selectedText = sel.selectedText,
                        noteContent = null,
                        colorHex = colorHex,
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        isDeleted = false,
                    )
                savedStateHandle[KEY_EDITING_HIGHLIGHT_ID] = created.id
                val draft = noteDraftStore.resolveDraft(bookId, created.id, created.noteContent)
                _uiState.update {
                    it.copy(
                        editingHighlight = created,
                        editingHighlightDraft = draft,
                        highlightSaveError = null,
                    )
                }
            }
        }
    }

    fun openHighlightEditor(highlight: HighlightNote) {
        savedStateHandle[KEY_EDITING_HIGHLIGHT_ID] = highlight.id
        val draft = noteDraftStore.resolveDraft(bookId, highlight.id, highlight.noteContent)
        _uiState.update {
            it.copy(
                editingHighlight = highlight,
                editingHighlightDraft = draft,
                highlightSaveError = null,
                activeSelection = null,
                isMenuVisible = false,
            )
        }
    }

    fun updateHighlightDraft(highlightId: String, draft: String) {
        if (_uiState.value.isHighlightBusy) return
        highlightDraftVersion++
        noteDraftStore.saveDraft(bookId, highlightId, draft)
        _uiState.update { state ->
            if (state.editingHighlight?.id == highlightId) {
                state.copy(editingHighlightDraft = draft, highlightSaveError = null)
            } else {
                state
            }
        }
    }

    /**
     * Unified save-and-close path for manual save, close button, sheet swipe-down, and system back.
     * - No changes -> close immediately.
     * - Has changes -> serialize write via [highlightWriteMutex]; clear draft and close only on success.
     * - On failure -> keep draft and keep/re-show editor with error message so user can retry.
     */
    fun dismissHighlightEditor(fromSwipeOrSystemDismiss: Boolean = false) {
        val state = _uiState.value
        if (state.isHighlightBusy) {
            if (fromSwipeOrSystemDismiss) {
                _uiState.update { it.copy(highlightSheetInstanceKey = it.highlightSheetInstanceKey + 1) }
            }
            return
        }
        val editing = state.editingHighlight ?: return
        val draft = state.editingHighlightDraft
        if (!noteDraftStore.shouldAutoSaveOnDismiss(bookId, editing.id, draft, editing.noteContent)) {
            savedStateHandle.remove<String>(KEY_EDITING_HIGHLIGHT_ID)
            _uiState.update {
                it.copy(
                    editingHighlight = null,
                    editingHighlightDraft = "",
                    highlightSaveError = null,
                )
            }
            return
        }
        saveHighlightNoteInternal(
            highlightId = editing.id,
            note = draft,
            reopenSheetOnFailure = fromSwipeOrSystemDismiss,
        )
    }

    fun closeHighlightEditor() {
        dismissHighlightEditor(fromSwipeOrSystemDismiss = false)
    }

    fun updateHighlightColor(id: String, colorHex: String) {
        if (_uiState.value.isHighlightBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isHighlightBusy = true, highlightSaveError = null) }
            try {
                highlightWriteMutex.withLock {
                    annotationRepository.updateHighlight(id = id, colorHex = colorHex, note = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { state ->
                    if (state.editingHighlight?.id == id) {
                        state.copy(highlightSaveError = appContext.getString(R.string.reader_highlight_save_failed))
                    } else {
                        state
                    }
                }
            } finally {
                _uiState.update { it.copy(isHighlightBusy = false) }
            }
        }
    }

    fun updateHighlightNote(id: String, note: String, closeAfterSave: Boolean = true) {
        if (_uiState.value.isHighlightBusy) return
        saveHighlightNoteInternal(
            highlightId = id,
            note = note,
            reopenSheetOnFailure = false,
            closeAfterSave = closeAfterSave,
        )
    }

    private fun saveHighlightNoteInternal(
        highlightId: String,
        note: String,
        reopenSheetOnFailure: Boolean,
        closeAfterSave: Boolean = true,
    ) {
        val capturedVersion = highlightDraftVersion
        noteDraftStore.saveDraft(bookId, highlightId, note)
        viewModelScope.launch {
            _uiState.update { it.copy(isHighlightBusy = true, highlightSaveError = null) }
            try {
                highlightWriteMutex.withLock {
                    annotationRepository.updateHighlight(id = highlightId, colorHex = null, note = note)
                }
                if (highlightDraftVersion == capturedVersion) {
                    noteDraftStore.clearDraft(bookId, highlightId)
                }
                if (closeAfterSave && highlightDraftVersion == capturedVersion) {
                    savedStateHandle.remove<String>(KEY_EDITING_HIGHLIGHT_ID)
                    _uiState.update { state ->
                        if (state.editingHighlight?.id == highlightId) {
                            state.copy(
                                editingHighlight = null,
                                editingHighlightDraft = "",
                                isHighlightBusy = false,
                                highlightSaveError = null,
                            )
                        } else {
                            state.copy(isHighlightBusy = false)
                        }
                    }
                } else {
                    _uiState.update { it.copy(isHighlightBusy = false) }
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isHighlightBusy = false) }
                throw e
            } catch (_: Exception) {
                _uiState.update { state ->
                    if (state.editingHighlight?.id == highlightId) {
                        state.copy(
                            isHighlightBusy = false,
                            highlightSaveError = appContext.getString(R.string.reader_highlight_save_failed),
                            highlightSheetInstanceKey = if (reopenSheetOnFailure) {
                                state.highlightSheetInstanceKey + 1
                            } else {
                                state.highlightSheetInstanceKey
                            },
                        )
                    } else {
                        state.copy(isHighlightBusy = false)
                    }
                }
            }
        }
    }

    fun deleteHighlight(id: String) {
        if (_uiState.value.isHighlightBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isHighlightBusy = true, highlightSaveError = null) }
            try {
                highlightWriteMutex.withLock {
                    annotationRepository.deleteHighlight(id)
                }
                noteDraftStore.markDeleted(bookId, id)
                if (savedStateHandle.get<String>(KEY_EDITING_HIGHLIGHT_ID) == id) {
                    savedStateHandle.remove<String>(KEY_EDITING_HIGHLIGHT_ID)
                }
                _uiState.update { state ->
                    if (state.editingHighlight?.id == id) {
                        state.copy(
                            editingHighlight = null,
                            editingHighlightDraft = "",
                            isHighlightBusy = false,
                            highlightSaveError = null,
                        )
                    } else {
                        state.copy(isHighlightBusy = false)
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isHighlightBusy = false) }
                throw e
            } catch (_: Exception) {
                _uiState.update { state ->
                    if (state.editingHighlight?.id == id) {
                        state.copy(
                            isHighlightBusy = false,
                            highlightSaveError = appContext.getString(R.string.reader_highlight_delete_failed),
                        )
                    } else {
                        state.copy(isHighlightBusy = false)
                    }
                }
            }
        }
    }

    // ---- 书签 ----

    fun toggleCurrentBookmark() {
        val book = readerBook ?: return
        if (currentChapterIndex !in book.chapters.indices) return
        val (pageStart, pageEnd) = currentPageOffsetRange()
        val charOffset = anchorRawOffset ?: pageStart
        val chapter = currentChapterIndex
        viewModelScope.launch {
            val excerpt = runCatching {
                readerRepository.chapterText(bookId, chapter, charOffset, charOffset + 40)
            }.getOrDefault("")
            annotationRepository.toggleBookmark(
                bookId = bookId,
                chapterIndex = chapter,
                charOffset = charOffset,
                pageEndOffset = pageEnd,
                excerpt = excerpt,
            )
        }
    }

    fun deleteBookmark(id: String) {
        viewModelScope.launch {
            annotationRepository.deleteBookmark(id)
        }
    }

    // ---- 书内搜索与跳转 ----

    fun openSearch(initialQuery: String? = null) {
        clearSelection()
        _uiState.update {
            it.copy(
                activePanel = ReaderPanel.SEARCH,
                isMenuVisible = false,
                returnToSearchOnBack = false,
            )
        }
        viewModelScope.launch {
            val cachedOnly = runCatching {
                bookSearchRepository.searchesCachedChaptersOnly(bookId)
            }.getOrDefault(false)
            _uiState.update { it.copy(searchCachedChaptersOnly = cachedOnly) }
        }
        if (!initialQuery.isNullOrBlank()) {
            updateSearchQuery(initialQuery)
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchLimitReached = false,
            )
        }
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearchingBook = false,
                    searchLimitReached = false,
                )
            }
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            _uiState.update {
                it.copy(
                    searchResults = emptyList(),
                    isSearchingBook = true,
                    searchLimitReached = false,
                )
            }
            val collected = mutableListOf<SearchHit>()
            try {
                bookSearchRepository.search(
                    bookId = bookId,
                    query = trimmed,
                    startChapter = currentChapterIndex,
                    limit = SEARCH_RESULT_LIMIT,
                ).collect { batch ->
                    if (batch.isNotEmpty()) {
                        collected.addAll(batch)
                        val reached = collected.size >= SEARCH_RESULT_LIMIT
                        val snapshotList = if (reached) {
                            collected.take(SEARCH_RESULT_LIMIT)
                        } else {
                            collected.toList()
                        }
                        _uiState.update {
                            it.copy(
                                searchResults = snapshotList,
                                searchLimitReached = reached,
                            )
                        }
                    }
                }
            } finally {
                _uiState.update { it.copy(isSearchingBook = false) }
            }
        }
    }

    fun jumpToOffset(
        chapterIndex: Int,
        rawOffset: Int,
        tempHighlightEnd: Int? = null,
        fromSearch: Boolean = false,
    ) {
        val book = readerBook ?: return
        if (chapterIndex !in book.chapters.indices) return

        currentChapterIndex = chapterIndex
        anchorRawOffset = rawOffset.coerceAtLeast(0)

        tempHighlightJob?.cancel()
        if (tempHighlightEnd != null && tempHighlightEnd > rawOffset) {
            tempSearchHighlight = TempSearchHighlight(chapterIndex, rawOffset, tempHighlightEnd)
            annotationsVersion++
            tempHighlightJob = viewModelScope.launch {
                delay(TEMP_HIGHLIGHT_DURATION_MS)
                tempSearchHighlight = null
                annotationsVersion++
                emitDisplayState(jumpScrollToAnchor = false)
            }
        } else {
            tempSearchHighlight = null
        }

        _uiState.update {
            it.copy(
                currentChapterIndex = chapterIndex,
                isMenuVisible = false,
                activePanel = ReaderPanel.NONE,
                activeSelection = null,
                editingHighlight = null,
                returnToSearchOnBack = fromSearch,
            )
        }
        ensureChapterAtOffsetAndPreload(chapterIndex, rawOffset.coerceAtLeast(0))
    }

    private fun ensureChapterAtOffsetAndPreload(targetChapter: Int, rawOffset: Int) {
        val key = lastLayoutKey ?: LayoutConfigKey(viewportWidthPx, viewportHeightPx, currentSettings.forTypesetting())
        val existing = chapterLayouts[targetChapter]
        if (existing != null) {
            currentPageIndex = existing.pageIndexForOffset(rawOffset).coerceIn(0, existing.pages.lastIndex)
            pruneCacheAround(targetChapter)
            emitDisplayState(jumpScrollToAnchor = true)
            scheduleSaveProgress()
            viewModelScope.launch { preloadAdjacentChapters(targetChapter, key) }
            return
        }

        layoutJob?.cancel()
        // Online chapters may need a slow fetch: show loading instead of the stale page.
        // Local chapters lay out fast, so keep the old page to avoid a flicker.
        if (readerBook?.book?.sourceType == SourceType.BOOK_SOURCE) {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    pageTriple = null,
                    scrollSnapshot = null,
                )
            }
        }
        layoutJob = viewModelScope.launch {
            val layout = getOrLayoutChapter(targetChapter, key)
            if (layout != null && currentChapterIndex == targetChapter) {
                currentPageIndex = layout.pageIndexForOffset(rawOffset).coerceIn(0, layout.pages.lastIndex)
                pruneCacheAround(targetChapter)
                _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                emitDisplayState(jumpScrollToAnchor = true)
                scheduleSaveProgress()
                preloadAdjacentChapters(targetChapter, key)
            }
        }
    }

    private fun currentPageOffsetRange(): Pair<Int, Int> {
        if (currentSettings.pageTurnMode == PageTurnMode.SCROLL) {
            val start = anchorRawOffset ?: 0
            val end = if (scrollViewportEndOffset > start) scrollViewportEndOffset else Int.MAX_VALUE
            return start to end
        }
        val layout = chapterLayouts[currentChapterIndex] ?: return 0 to Int.MAX_VALUE
        val page = layout.pages.getOrNull(currentPageIndex) ?: return 0 to Int.MAX_VALUE
        val nextPage = layout.pages.getOrNull(currentPageIndex + 1)
        val start = page.rawStart
        val end = nextPage?.rawStart?.takeIf { it > start } ?: Int.MAX_VALUE
        return start to end
    }

    private fun updateBookmarkFlag() {
        val (start, end) = currentPageOffsetRange()
        val hasBookmark = bookmarksCache.any { b ->
            b.chapterIndex == currentChapterIndex && b.charOffset in start until end
        }
        if (_uiState.value.isCurrentPageBookmarked != hasBookmark) {
            _uiState.update { it.copy(isCurrentPageBookmarked = hasBookmark) }
        }
    }

    private fun extractTextFromBlocks(blocks: List<ContentBlock>, start: Int, end: Int): String {
        val sb = StringBuilder()
        for (block in blocks) {
            val text = when (block) {
                is ContentBlock.Title -> block.text
                is ContentBlock.Paragraph -> block.text
                is ContentBlock.Image -> continue
            }
            val bStart = block.rawStart
            val bEnd = bStart + text.length
            if (bEnd <= start) continue
            if (bStart >= end) break
            val localStart = (start - bStart).coerceIn(0, text.length)
            val localEnd = (end - bStart).coerceIn(localStart, text.length)
            if (localStart < localEnd) {
                sb.append(text, localStart, localEnd)
            }
        }
        return sb.toString()
    }

    fun onScrollNeedPrevChapter(firstLoadedChapterIndex: Int) {
        val target = firstLoadedChapterIndex - 1
        val book = readerBook ?: return
        if (target !in book.chapters.indices || chapterLayouts.containsKey(target)) return
        val key = lastLayoutKey ?: return
        viewModelScope.launch {
            getOrLayoutChapter(target, key)
            if (lastLayoutKey == key) {
                pruneCacheAround(currentChapterIndex)
                emitScrollSnapshot(jumpToAnchor = false)
            }
        }
    }

    fun onScrollNeedNextChapter(lastLoadedChapterIndex: Int) {
        val target = lastLoadedChapterIndex + 1
        val book = readerBook ?: return
        if (target !in book.chapters.indices || chapterLayouts.containsKey(target)) return
        val key = lastLayoutKey ?: return
        viewModelScope.launch {
            getOrLayoutChapter(target, key)
            if (lastLayoutKey == key) {
                pruneCacheAround(currentChapterIndex)
                emitScrollSnapshot(jumpToAnchor = false)
            }
        }
    }

    fun selectTapZoneMode(mode: TapZoneMode) {
        updateSettingsImmediate { it.copy(tapZoneMode = mode) }
    }

    fun saveCustomTapGrid(grid: List<TapAction>) {
        if (grid.size != 9 || TapAction.MENU !in grid) return
        updateSettingsImmediate {
            it.copy(
                tapZoneMode = TapZoneMode.CUSTOM,
                customTapGrid = grid,
            )
        }
    }

    fun turnNext() {
        onUserInteraction()
        clearSelection()
        val book = readerBook ?: return
        val currLayout = chapterLayouts[currentChapterIndex] ?: return
        if (currentPageIndex + 1 < currLayout.pages.size) {
            currentPageIndex++
            anchorRawOffset = currLayout.pages[currentPageIndex].rawStart
            emitPageTriple()
            scheduleSaveProgress()
        } else if (currentChapterIndex + 1 < book.chapters.size) {
            currentChapterIndex++
            currentPageIndex = 0
            anchorRawOffset = null
            _uiState.update { it.copy(currentChapterIndex = currentChapterIndex) }
            ensureChapterReadyAndPreload(targetChapter = currentChapterIndex, jumpToLastPage = false)
        }
    }

    fun turnPrev() {
        onUserInteraction()
        clearSelection()
        val currLayout = chapterLayouts[currentChapterIndex] ?: return
        if (currentPageIndex > 0) {
            currentPageIndex--
            anchorRawOffset = currLayout.pages[currentPageIndex].rawStart
            emitPageTriple()
            scheduleSaveProgress()
        } else if (currentChapterIndex > 0) {
            currentChapterIndex--
            anchorRawOffset = null
            _uiState.update { it.copy(currentChapterIndex = currentChapterIndex) }
            ensureChapterReadyAndPreload(targetChapter = currentChapterIndex, jumpToLastPage = true)
        }
    }

    fun jumpToPage(pageIndex: Int) {
        if (currentSettings.pageTurnMode == PageTurnMode.SCROLL || readerBook?.chapters?.size != 1) return
        val layout = chapterLayouts[currentChapterIndex] ?: return
        val target = layout.pages.getOrNull(pageIndex) ?: return
        if (pageIndex == currentPageIndex) return
        clearSelection()
        hideMenu()
        currentPageIndex = pageIndex
        anchorRawOffset = target.rawStart
        emitPageTriple()
        scheduleSaveProgress()
    }

    fun jumpToChapter(chapterIndex: Int) {
        val book = readerBook ?: return
        if (chapterIndex !in book.chapters.indices) return
        currentChapterIndex = chapterIndex
        currentPageIndex = 0
        anchorRawOffset = null
        _uiState.update {
            it.copy(
                currentChapterIndex = chapterIndex,
                isMenuVisible = false,
                activePanel = ReaderPanel.NONE,
            )
        }
        ensureChapterReadyAndPreload(targetChapter = chapterIndex, jumpToLastPage = false)
    }

    fun saveProgressNow() {
        progressSaver.flush()
    }

    private fun scheduleSaveProgress() {
        // Scroll percentages belong to the viewport that reported them, never a new layout.
        if (currentSettings.pageTurnMode == PageTurnMode.SCROLL) return
        buildProgressSnapshot()?.let(progressSaver::schedule)
    }

    private fun relayoutFromCurrentPosition() {
        val book = readerBook ?: return
        if (book.chapters.isEmpty() || viewportWidthPx <= 0 || viewportHeightPx <= 0) return

        val key = LayoutConfigKey(viewportWidthPx, viewportHeightPx, currentSettings.forTypesetting())
        val layoutConfigChanged = key != lastLayoutKey
        if (layoutConfigChanged) {
            chapterLayouts.clear()
            loadingChapters.cancelAll()
            lastLayoutKey = key
        }

        val chapterToLayout = currentChapterIndex
        layoutJob?.cancel()
        layoutJob = viewModelScope.launch {
            val layout = getOrLayoutChapter(chapterToLayout, key)
            if (layout != null && lastLayoutKey == key && currentChapterIndex == chapterToLayout &&
                currentSettings.forTypesetting() == key.settings
            ) {
                val offset = anchorRawOffset
                currentPageIndex = if (offset != null) {
                    layout.pageIndexForOffset(offset).coerceIn(0, layout.pages.lastIndex)
                } else {
                    currentPageIndex.coerceIn(0, layout.pages.lastIndex)
                }
                // Keep the original anchor: re-anchoring to the page start would drift back one page per relayout.
                if (anchorRawOffset == null) anchorRawOffset = layout.pages[currentPageIndex].rawStart
                pruneCacheAround(chapterToLayout)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = null,
                        currentChapterIndex = chapterToLayout,
                    )
                }
                emitDisplayState(jumpScrollToAnchor = true)
                scheduleSaveProgress()
                preloadAdjacentChapters(chapterToLayout, key)
            }
        }
    }

    private fun ensureChapterReadyAndPreload(targetChapter: Int, jumpToLastPage: Boolean) {
        val key = lastLayoutKey ?: LayoutConfigKey(viewportWidthPx, viewportHeightPx, currentSettings.forTypesetting())
        val existing = chapterLayouts[targetChapter]
        if (existing != null) {
            currentPageIndex = if (jumpToLastPage) existing.pages.lastIndex else 0
            anchorRawOffset = existing.pages[currentPageIndex].rawStart
            pruneCacheAround(targetChapter)
            emitDisplayState(jumpScrollToAnchor = true)
            scheduleSaveProgress()
            viewModelScope.launch { preloadAdjacentChapters(targetChapter, key) }
            return
        }

        layoutJob?.cancel()
        // Online chapters may need a slow fetch: show loading instead of the stale page.
        // Local chapters lay out fast, so keep the old page to avoid a flicker.
        if (readerBook?.book?.sourceType == SourceType.BOOK_SOURCE) {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    errorMessage = null,
                    pageTriple = null,
                    scrollSnapshot = null,
                )
            }
        }
        layoutJob = viewModelScope.launch {
            val layout = getOrLayoutChapter(targetChapter, key)
            if (layout != null && currentChapterIndex == targetChapter) {
                currentPageIndex = if (jumpToLastPage) layout.pages.lastIndex else 0
                anchorRawOffset = layout.pages[currentPageIndex].rawStart
                pruneCacheAround(targetChapter)
                _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                emitDisplayState(jumpScrollToAnchor = true)
                scheduleSaveProgress()
                preloadAdjacentChapters(targetChapter, key)
            }
        }
    }

    private suspend fun preloadAdjacentChapters(centerChapter: Int, key: LayoutConfigKey) {
        val book = readerBook ?: return
        val targets = listOf(centerChapter + 1, centerChapter - 1)
            .filter { it in book.chapters.indices }
        for (idx in targets) {
            if (lastLayoutKey != key) return
            if (chapterLayouts.containsKey(idx)) continue
            getOrLayoutChapter(idx, key)
            if (lastLayoutKey == key) {
                pruneCacheAround(currentChapterIndex)
                emitDisplayState(jumpScrollToAnchor = false)
            }
        }
    }

    private suspend fun getOrLayoutChapter(chapterIndex: Int, key: LayoutConfigKey): ChapterLayout? {
        if (lastLayoutKey != key) return null
        chapterLayouts[chapterIndex]?.let { return it }
        val book = readerBook ?: return null
        if (chapterIndex !in book.chapters.indices) return null
        val requestKey = LayoutRequestKey(chapterIndex, key)
        val result = loadingChapters.await(requestKey) {
            loadLayout(book, chapterIndex, key)
        }
        return result.takeIf { lastLayoutKey == key && readerBook === book }
    }

    private suspend fun loadLayout(book: ReaderBook, chapterIndex: Int, key: LayoutConfigKey): ChapterLayout? {
        return try {
            val blocks = readerRepository.loadChapter(bookId, chapterIndex)
            val cover = volumeCoverFor(book, chapterIndex)
            val layout = withContext(Dispatchers.Default) {
                val spec = buildTypesetSpec(key.widthPx, key.heightPx, key.settings)
                val bodyTypeface = fontManager.getTypeface(key.settings.fontId, key.settings.fontWeight)
                val titleTypeface = fontManager.getTitleTypeface(key.settings.fontId)
                val typesetter = ChapterTypesetter(
                    spec = spec,
                    body = fontManager.createMeasurer(bodyTypeface, spec.bodyFontPx),
                    title = fontManager.createMeasurer(titleTypeface, spec.titleFontPx),
                )
                typesetter.layout(chapterIndex, blocks, cover)
            }
            if (lastLayoutKey == key) {
                chapterLayouts[chapterIndex] = layout
                chapterBlocks[chapterIndex] = blocks
            }
            if (lastLayoutKey == key) layout else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (lastLayoutKey == key && chapterIndex == currentChapterIndex) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.userMessage(appContext),
                    )
                }
            }
            null
        }
    }

    private fun pruneCacheAround(centerChapter: Int) {
        val keep = setOf(centerChapter - 1, centerChapter, centerChapter + 1)
        val iter = chapterLayouts.keys.iterator()
        while (iter.hasNext()) {
            if (iter.next() !in keep) {
                iter.remove()
            }
        }
        val blocksIter = chapterBlocks.keys.iterator()
        while (blocksIter.hasNext()) {
            if (blocksIter.next() !in keep) {
                blocksIter.remove()
            }
        }
    }

    private fun volumeCoverFor(book: ReaderBook, chapterIndex: Int): VolumeCover? {
        if (currentSettings.pageTurnMode == PageTurnMode.SCROLL) return null
        val vol = book.chapters[chapterIndex].volumeTitle?.takeIf { it.isNotBlank() } ?: return null
        val prevVol = if (chapterIndex > 0) {
            book.chapters[chapterIndex - 1].volumeTitle?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        return if (chapterIndex == 0 || vol != prevVol) {
            VolumeCover(bookTitle = book.book.title, volumeTitle = vol)
        } else {
            null
        }
    }

    private fun buildTypesetSpec(widthPx: Int, heightPx: Int, settings: ReaderSettings): TypesetSpec {
        val dm = appContext.resources.displayMetrics
        val geometry = PageGeometry.compute(
            widthPx = widthPx,
            heightPx = heightPx,
            cutoutTopPx = cutoutTopPx,
            density = dm.density,
            scaledDensity = dm.scaledDensity,
            horizontalMarginDp = settings.horizontalMarginDp,
        )
        val bodyFontPx = settings.fontSizeSp * dm.scaledDensity
        val lineHeightPx = bodyFontPx * settings.lineHeightMultiplier
        val titleFontPx = bodyFontPx * 1.4f
        val titleLineHeightPx = titleFontPx * settings.lineHeightMultiplier

        return TypesetSpec(
            contentWidth = geometry.contentWidthPx,
            contentHeight = if (settings.pageTurnMode == PageTurnMode.SCROLL) {
                Float.MAX_VALUE
            } else {
                geometry.contentHeightPx
            },
            bodyFontPx = bodyFontPx,
            lineHeightPx = lineHeightPx,
            paragraphSpacingPx = bodyFontPx * settings.paragraphSpacingEm,
            letterSpacingPx = bodyFontPx * settings.letterSpacingEm,
            firstLineIndent = settings.firstLineIndent,
            justify = settings.justify,
            titleFontPx = titleFontPx,
            titleLineHeightPx = titleLineHeightPx,
            titleGapAfterPx = lineHeightPx,
            punctuationCompression = settings.punctuationCompression,
        )
    }

    private fun emitDisplayState(jumpScrollToAnchor: Boolean) {
        if (currentSettings.pageTurnMode == PageTurnMode.SCROLL) {
            emitScrollSnapshot(jumpToAnchor = jumpScrollToAnchor)
        } else {
            emitPageTriple()
        }
    }

    private fun emitScrollSnapshot(jumpToAnchor: Boolean) {
        val book = readerBook ?: return
        val sortedEntries = chapterLayouts.entries
            .sortedBy { it.key }
        if (sortedEntries.isEmpty()) return

        val dm = appContext.resources.displayMetrics
        val bodyFontPx = currentSettings.fontSizeSp * dm.scaledDensity
        val bodyLineHeightPx = bodyFontPx * currentSettings.lineHeightMultiplier
        val chapterGapPx = bodyLineHeightPx * 2f

        val scrollChapters = sortedEntries.mapNotNull { (idx, layout) ->
            val content = layout.pages.firstOrNull { it is Page.Content } as? Page.Content
                ?: return@mapNotNull null
            val maxLineBottom = content.lines.maxOfOrNull { it.top + it.height } ?: 0f
            val maxImageBottom = content.images.maxOfOrNull { it.top + it.height } ?: 0f
            val heightPx = max(maxLineBottom, maxImageBottom).coerceAtLeast(bodyLineHeightPx)
            val pageImages = if (content.images.isNotEmpty()) {
                for (img in content.images) {
                    if (imageCache.get(img.zipPath) == null && loadingImages.add(img.zipPath)) {
                        decodeImageAsync(img)
                    }
                }
                buildMap {
                    for (img in content.images) {
                        imageCache.get(img.zipPath)?.let { put(img.zipPath, it) }
                    }
                }
            } else {
                emptyMap()
            }
            val chHighlights = highlightsCache.filter { it.chapterIndex == idx }
            val chBookmarks = bookmarksCache.filter { it.chapterIndex == idx }.map { it.charOffset }
            val chTemp = tempSearchHighlight?.takeIf { it.chapterIndex == idx }
            ScrollChapterItem(
                chapterIndex = idx,
                title = book.chapters.getOrNull(idx)?.title ?: book.book.title,
                content = content,
                contentHeightPx = heightPx,
                images = pageImages,
                annotations = ChapterAnnotationData(
                    highlights = chHighlights,
                    bookmarkOffsets = chBookmarks,
                    tempHighlight = chTemp,
                ),
            )
        }
        if (scrollChapters.isEmpty()) return

        val jumpTarget = if (jumpToAnchor) {
            ScrollJumpTarget(
                token = ++scrollJumpToken,
                chapterIndex = currentChapterIndex,
                rawOffset = anchorRawOffset ?: 0,
            )
        } else {
            _uiState.value.scrollSnapshot?.targetJump
        }

        updateBookmarkFlag()
        _uiState.update { state ->
            state.copy(
                scrollSnapshot = ReaderScrollSnapshot(
                    chapters = scrollChapters,
                    totalChapters = book.chapters.size,
                    settings = currentSettings,
                    chapterGapPx = chapterGapPx,
                    bodyLineHeightPx = bodyLineHeightPx,
                    targetJump = jumpTarget,
                    imagesVersion = imagesVersion,
                    annotationsVersion = annotationsVersion,
                    selection = state.activeSelection,
                ),
            )
        }
    }

    private fun emitPageTriple() {
        val book = readerBook ?: return
        val currLayout = chapterLayouts[currentChapterIndex] ?: return
        val safePageIndex = currentPageIndex.coerceIn(0, currLayout.pages.lastIndex)
        currentPageIndex = safePageIndex

        val currData = buildRenderData(book, currLayout, safePageIndex)
        val prevData = when {
            safePageIndex > 0 -> buildRenderData(book, currLayout, safePageIndex - 1)
            currentChapterIndex > 0 -> chapterLayouts[currentChapterIndex - 1]?.let { prevLayout ->
                buildRenderData(book, prevLayout, prevLayout.pages.lastIndex)
            }
            else -> null
        }
        val nextData = when {
            safePageIndex + 1 < currLayout.pages.size ->
                buildRenderData(book, currLayout, safePageIndex + 1)
            currentChapterIndex + 1 < book.chapters.size -> chapterLayouts[currentChapterIndex + 1]?.let { nextLayout ->
                buildRenderData(book, nextLayout, 0)
            }
            else -> null
        }

        // 异步解码当前页与相邻页所需 EPUB 插图
        requestImagesFor(currData)
        requestImagesFor(prevData)
        requestImagesFor(nextData)

        updateBookmarkFlag()
        _uiState.update { state ->
            state.copy(
                pageTriple = ReaderPageTriple(
                    prev = prevData,
                    curr = currData,
                    next = nextData,
                    settings = currentSettings,
                    imagesVersion = imagesVersion,
                    annotationsVersion = annotationsVersion,
                    selection = state.activeSelection,
                ),
            )
        }
    }

    private fun buildRenderData(
        book: ReaderBook,
        layout: ChapterLayout,
        pageIndex: Int,
    ): PageRenderData {
        val page = layout.pages[pageIndex]
        val chapterTitle = book.chapters.getOrNull(layout.chapterIndex)?.title ?: book.book.title
        val hasCover = layout.pages.firstOrNull() is Page.Cover
        val contentPageCount = (layout.pages.size - if (hasCover) 1 else 0).coerceAtLeast(1)
        val contentPageZeroBased = (pageIndex - if (hasCover) 1 else 0).coerceIn(0, contentPageCount - 1)
        val totalChapters = book.chapters.size.coerceAtLeast(1)
        val progressPercent = ((layout.chapterIndex + contentPageZeroBased.toFloat() / contentPageCount) /
            totalChapters) * 100f

        val pageImages = if (page is Page.Content && page.images.isNotEmpty()) {
            buildMap {
                for (img in page.images) {
                    imageCache.get(img.zipPath)?.let { put(img.zipPath, it) }
                }
            }
        } else {
            emptyMap()
        }

        val chHighlights = highlightsCache.filter { it.chapterIndex == layout.chapterIndex }
        val pageStart = page.rawStart
        val pageEnd = layout.pages.getOrNull(pageIndex + 1)?.rawStart?.takeIf { it > pageStart } ?: Int.MAX_VALUE
        val hasBookmark = page is Page.Content && bookmarksCache.any { b ->
            b.chapterIndex == layout.chapterIndex && b.charOffset in pageStart until pageEnd
        }
        val chTemp = tempSearchHighlight?.takeIf { it.chapterIndex == layout.chapterIndex }

        return PageRenderData(
            chapterIndex = layout.chapterIndex,
            pageIndex = pageIndex,
            pagesIncludingCover = layout.pages.size,
            page = page,
            chapterTitle = if (page is Page.Content && page.lines.firstOrNull()?.isTitle == true) {
                book.book.title
            } else chapterTitle,
            pageInChapter = contentPageZeroBased + 1,
            totalPagesInChapter = contentPageCount,
            progressPercent = progressPercent,
            images = pageImages,
            highlights = chHighlights,
            hasBookmark = hasBookmark,
            tempHighlight = chTemp,
        )
    }

    private fun requestImagesFor(data: PageRenderData?) {
        val content = data?.page as? Page.Content ?: return
        for (img in content.images) {
            if (imageCache.get(img.zipPath) != null) continue
            if (!loadingImages.add(img.zipPath)) continue
            decodeImageAsync(img)
        }
    }

    private fun decodeImageAsync(img: PlacedImage) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bytes = readerRepository.loadImage(bookId, img.zipPath) ?: return@launch
                val reqWidth = img.width.roundToInt().coerceAtLeast(1)
                val reqHeight = img.height.roundToInt().coerceAtLeast(1)
                val bitmap = decodeSampledBitmap(bytes, reqWidth, reqHeight) ?: return@launch
                imageCache.put(img.zipPath, bitmap)
                withContext(Dispatchers.Main) {
                    imagesVersion++
                    emitDisplayState(jumpScrollToAnchor = false)
                }
            } finally {
                loadingImages.remove(img.zipPath)
            }
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= reqWidth &&
            bounds.outHeight / (sampleSize * 2) >= reqHeight
        ) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = max(1, sampleSize)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun buildProgressSnapshot(): ProgressSnapshot? {
        val book = readerBook ?: return null
        val layout = chapterLayouts[currentChapterIndex] ?: return null
        val page = layout.pages.getOrNull(currentPageIndex) ?: return null
        val hasCover = layout.pages.firstOrNull() is Page.Cover
        val contentPageCount = (layout.pages.size - if (hasCover) 1 else 0).coerceAtLeast(1)
        val contentPageZeroBased = (currentPageIndex - if (hasCover) 1 else 0).coerceIn(0, contentPageCount - 1)
        val totalChapters = book.chapters.size.coerceAtLeast(1)
        val progressPercent = ((currentChapterIndex + contentPageZeroBased.toFloat() / contentPageCount) /
            totalChapters) * 100f
        val finished = currentChapterIndex == book.chapters.lastIndex &&
            currentPageIndex == layout.pages.lastIndex
        return ProgressSnapshot(
            chapterIndex = currentChapterIndex,
            charOffset = anchorRawOffset ?: page.rawStart,
            progressPercent = progressPercent,
            finished = finished,
        )
    }

    private data class LayoutConfigKey(
        val widthPx: Int,
        val heightPx: Int,
        val settings: ReaderSettings,
    )

    private data class LayoutRequestKey(val chapterIndex: Int, val config: LayoutConfigKey)

    private companion object {
        const val SLIDER_THROTTLE_MS = 150L
        const val SEARCH_DEBOUNCE_MS = 300L
        const val SEARCH_RESULT_LIMIT = 500
        const val TEMP_HIGHLIGHT_DURATION_MS = 2000L
        const val IDLE_TIMEOUT_MS = 3L * 60L * 1_000L
        const val FLUSH_INTERVAL_SECONDS = 30L
        const val KEY_EDITING_HIGHLIGHT_ID = "editing_highlight_id"
        const val KEY_WINDOW_BRIGHTNESS = "reader_window_brightness"
    }
}
