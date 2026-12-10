package com.yuejing.reader.feature.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.yuejing.reader.core.data.ReaderBook
import com.yuejing.reader.core.data.ReaderRepository
import com.yuejing.reader.core.datastore.ReaderSettingsDataSource
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.readerengine.ChapterLayout
import com.yuejing.reader.core.readerengine.ChapterTypesetter
import com.yuejing.reader.core.readerengine.Page
import com.yuejing.reader.core.readerengine.PlacedImage
import com.yuejing.reader.core.readerengine.TypesetSpec
import com.yuejing.reader.core.readerengine.VolumeCover
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt

internal data class ReaderUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val bookTitle: String = "",
    val chapters: List<Chapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val settings: ReaderSettings = ReaderSettings(),
    val pageTriple: ReaderPageTriple? = null,
    val isMenuVisible: Boolean = false,
    val isTocVisible: Boolean = false,
)

@HiltViewModel
internal class ReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val readerRepository: ReaderRepository,
    private val settingsDataSource: ReaderSettingsDataSource,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val bookId: String = savedStateHandle.toRoute<ReaderRoute>().bookId
    val fontManager = ReaderFontManager(appContext)

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var readerBook: ReaderBook? = null
    private var currentSettings: ReaderSettings = ReaderSettings()
    private var viewportWidthPx = 0
    private var viewportHeightPx = 0
    private var cutoutTopPx = 0

    private var currentChapterIndex = 0
    private var currentPageIndex = 0
    private var anchorRawOffset: Int? = null

    private val chapterLayouts = LinkedHashMap<Int, ChapterLayout>()
    private val loadingChapters = ConcurrentHashMap.newKeySet<Int>()

    private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val loadingImages = ConcurrentHashMap.newKeySet<String>()
    private var imagesVersion = 0

    private var layoutJob: Job? = null
    private var saveProgressJob: Job? = null
    private var lastLayoutKey: LayoutConfigKey? = null

    init {
        observeSettings()
        openBook()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsDataSource.settings.collect { newSettings ->
                val changed = newSettings != currentSettings
                currentSettings = newSettings
                _uiState.update { it.copy(settings = newSettings) }
                if (changed && readerBook != null && viewportWidthPx > 0 && viewportHeightPx > 0) {
                    relayoutFromCurrentPosition()
                }
            }
        }
    }

    fun retry() {
        openBook()
    }

    private fun openBook() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val loaded = readerRepository.openBook(bookId)
                readerBook = loaded
                val progress = loaded.progress
                if (progress != null && loaded.chapters.isNotEmpty()) {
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
                        errorMessage = e.message ?: "",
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

        if (readerBook == null) return
        if (sizeChanged || lastLayoutKey == null) {
            relayoutFromCurrentPosition()
        } else if (cutoutChanged) {
            emitPageTriple()
        }
    }

    fun toggleMenu() {
        _uiState.update { state ->
            if (state.isTocVisible) {
                state.copy(isTocVisible = false, isMenuVisible = false)
            } else {
                state.copy(isMenuVisible = !state.isMenuVisible)
            }
        }
    }

    fun hideMenu() {
        _uiState.update { it.copy(isMenuVisible = false, isTocVisible = false) }
    }

    fun openToc() {
        _uiState.update { it.copy(isTocVisible = true) }
    }

    fun closeToc() {
        _uiState.update { it.copy(isTocVisible = false) }
    }

    fun turnNext() {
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

    fun prevChapter() {
        if (currentChapterIndex <= 0) return
        jumpToChapter(currentChapterIndex - 1)
    }

    fun nextChapter() {
        val book = readerBook ?: return
        if (currentChapterIndex + 1 >= book.chapters.size) return
        jumpToChapter(currentChapterIndex + 1)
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
                isTocVisible = false,
            )
        }
        ensureChapterReadyAndPreload(targetChapter = chapterIndex, jumpToLastPage = false)
    }

    fun saveProgressNow() {
        saveProgressJob?.cancel()
        val snapshot = buildProgressSnapshot() ?: return
        viewModelScope.launch(NonCancellable) {
            runCatching {
                readerRepository.saveProgress(
                    bookId = bookId,
                    chapterIndex = snapshot.chapterIndex,
                    charOffset = snapshot.charOffset,
                    progressPercent = snapshot.progressPercent,
                    finished = snapshot.finished,
                )
            }
        }
    }

    private fun scheduleSaveProgress() {
        saveProgressJob?.cancel()
        val snapshot = buildProgressSnapshot() ?: return
        saveProgressJob = viewModelScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            runCatching {
                readerRepository.saveProgress(
                    bookId = bookId,
                    chapterIndex = snapshot.chapterIndex,
                    charOffset = snapshot.charOffset,
                    progressPercent = snapshot.progressPercent,
                    finished = snapshot.finished,
                )
            }
        }
    }

    private fun relayoutFromCurrentPosition() {
        val book = readerBook ?: return
        if (book.chapters.isEmpty() || viewportWidthPx <= 0 || viewportHeightPx <= 0) return

        val key = LayoutConfigKey(viewportWidthPx, viewportHeightPx, currentSettings)
        val layoutConfigChanged = key != lastLayoutKey
        if (layoutConfigChanged) {
            chapterLayouts.clear()
            loadingChapters.clear()
            lastLayoutKey = key
        }

        layoutJob?.cancel()
        layoutJob = viewModelScope.launch {
            val layout = getOrLayoutChapter(currentChapterIndex, key)
            if (layout != null) {
                val offset = anchorRawOffset
                currentPageIndex = if (offset != null) {
                    layout.pageIndexForOffset(offset).coerceIn(0, layout.pages.lastIndex)
                } else {
                    currentPageIndex.coerceIn(0, layout.pages.lastIndex)
                }
                // Keep the original anchor: re-anchoring to the page start would drift back one page per relayout.
                if (anchorRawOffset == null) anchorRawOffset = layout.pages[currentPageIndex].rawStart
                pruneCacheAround(currentChapterIndex)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = null,
                        currentChapterIndex = currentChapterIndex,
                    )
                }
                emitPageTriple()
                scheduleSaveProgress()
                preloadAdjacentChapters(currentChapterIndex, key)
            }
        }
    }

    private fun ensureChapterReadyAndPreload(targetChapter: Int, jumpToLastPage: Boolean) {
        val key = lastLayoutKey ?: LayoutConfigKey(viewportWidthPx, viewportHeightPx, currentSettings)
        val existing = chapterLayouts[targetChapter]
        if (existing != null) {
            currentPageIndex = if (jumpToLastPage) existing.pages.lastIndex else 0
            anchorRawOffset = existing.pages[currentPageIndex].rawStart
            pruneCacheAround(targetChapter)
            emitPageTriple()
            scheduleSaveProgress()
            viewModelScope.launch { preloadAdjacentChapters(targetChapter, key) }
            return
        }

        layoutJob?.cancel()
        layoutJob = viewModelScope.launch {
            val layout = getOrLayoutChapter(targetChapter, key)
            if (layout != null && currentChapterIndex == targetChapter) {
                currentPageIndex = if (jumpToLastPage) layout.pages.lastIndex else 0
                anchorRawOffset = layout.pages[currentPageIndex].rawStart
                pruneCacheAround(targetChapter)
                _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                emitPageTriple()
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
                emitPageTriple()
            }
        }
    }

    private suspend fun getOrLayoutChapter(chapterIndex: Int, key: LayoutConfigKey): ChapterLayout? {
        chapterLayouts[chapterIndex]?.let { return it }
        val book = readerBook ?: return null
        if (chapterIndex !in book.chapters.indices) return null
        if (!loadingChapters.add(chapterIndex)) return chapterLayouts[chapterIndex]

        return try {
            val blocks = readerRepository.loadChapter(bookId, chapterIndex)
            val cover = volumeCoverFor(book, chapterIndex)
            val layout = withContext(Dispatchers.Default) {
                val spec = buildTypesetSpec(key.widthPx, key.heightPx, key.settings)
                val bodyTypeface = fontManager.getTypeface(key.settings.fontId, key.settings.fontWeight)
                val titleTypeface = fontManager.getTypeface(key.settings.fontId, ReaderFontManager.TITLE_WEIGHT)
                val typesetter = ChapterTypesetter(
                    spec = spec,
                    body = fontManager.createMeasurer(bodyTypeface, spec.bodyFontPx),
                    title = fontManager.createMeasurer(titleTypeface, spec.titleFontPx),
                )
                typesetter.layout(chapterIndex, blocks, cover)
            }
            if (lastLayoutKey == key) {
                chapterLayouts[chapterIndex] = layout
            }
            layout
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (chapterIndex == currentChapterIndex) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "",
                    )
                }
            }
            null
        } finally {
            loadingChapters.remove(chapterIndex)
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
    }

    private fun volumeCoverFor(book: ReaderBook, chapterIndex: Int): VolumeCover? {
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
            contentHeight = geometry.contentHeightPx,
            bodyFontPx = bodyFontPx,
            lineHeightPx = lineHeightPx,
            paragraphSpacingPx = bodyFontPx * settings.paragraphSpacingEm,
            letterSpacingPx = bodyFontPx * settings.letterSpacingEm,
            firstLineIndent = settings.firstLineIndent,
            justify = settings.justify,
            titleFontPx = titleFontPx,
            titleLineHeightPx = titleLineHeightPx,
            titleGapAfterPx = lineHeightPx,
        )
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

        _uiState.update {
            it.copy(
                pageTriple = ReaderPageTriple(
                    prev = prevData,
                    curr = currData,
                    next = nextData,
                    settings = currentSettings,
                    imagesVersion = imagesVersion,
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

        return PageRenderData(
            chapterIndex = layout.chapterIndex,
            pageIndex = pageIndex,
            page = page,
            chapterTitle = chapterTitle,
            pageInChapter = contentPageZeroBased + 1,
            totalPagesInChapter = contentPageCount,
            progressPercent = progressPercent,
            images = pageImages,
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
                    emitPageTriple()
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

    private data class ProgressSnapshot(
        val chapterIndex: Int,
        val charOffset: Int,
        val progressPercent: Float,
        val finished: Boolean,
    )

    private companion object {
        const val SAVE_DEBOUNCE_MS = 500L
    }
}
