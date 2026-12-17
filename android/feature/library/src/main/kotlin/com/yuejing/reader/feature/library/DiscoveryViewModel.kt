package com.yuejing.reader.feature.library

import com.yuejing.reader.core.data.CatalogQuery
import com.yuejing.reader.core.data.InsightBook
import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.data.DiscoveryRefreshOutcome
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ReadStatus
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class DiscoveryUiState(
    val availablePlatforms: List<DiscoveryPlatform> = listOf(DiscoveryPlatform.QIDIAN),
    val selectedPlatform: DiscoveryPlatform = DiscoveryPlatform.QIDIAN,
    val boards: List<BookBoard>? = null,
    val matchedLocalBookIds: Map<String, String> = emptyMap(),
    val isRefreshing: Boolean = false,
    val isInitialLoading: Boolean = true,
    val lastRefreshFailed: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val picks: List<PersonalPick> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class DiscoveryViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val discoveryRepository: DiscoveryRepository,
    val insights: com.yuejing.reader.core.data.DiscoveryInsights,
    shelf: BookshelfRepository,
    stats: com.yuejing.reader.core.data.ReadingStatsRepository,
) : ViewModel() {
    private val platformKeys = shelf.platformKeys(discoveryRepository)
    val catalogShelf = combine(platformKeys, shelf.observeBooks()) { keys, books ->
        keys.values.toSet() to books.map { it.title.trim() to it.author.trim() }.toSet()
    }
    val boards = CatalogState(SavedStateHandle()).apply { query = CatalogQuery("fanqie", action = "board") }
    val bookLists = CatalogState(SavedStateHandle()).apply { query = CatalogQuery("fanqie", action = "favorites") }
    val catalog = CatalogState(savedStateHandle)
    fun savePosition(context: String, itemKey: String, offset: Int, index: Int, groupKey: String = "") {
        savedStateHandle["discovery.position.$context"] =
            arrayListOf(itemKey, offset.toString(), index.toString(), groupKey)
    }

    fun restorePosition(context: String, keys: List<String>, groupFallbacks: Map<String, String> = emptyMap()): Pair<Int, Int> {
        val saved = savedStateHandle.get<ArrayList<String>>("discovery.position.$context")
            ?.takeIf { it.size >= 3 } ?: return 0 to 0
        return restoreDiscoveryPosition(DiscoveryPosition(saved[0], saved[1].toIntOrNull() ?: 0,
            saved[2].toIntOrNull() ?: 0, saved.getOrNull(3).orEmpty()), keys, groupFallbacks)
    }
    private val availablePlatforms: List<DiscoveryPlatform> = discoveryRepository.availablePlatforms()
    private val selectedPlatform = MutableStateFlow(discoveryRepository.readSavedPlatform())
    private val pullRefreshingPlatforms = MutableStateFlow<Set<DiscoveryPlatform>>(emptySet())
    private val autoRefreshingPlatforms = MutableStateFlow<Set<DiscoveryPlatform>>(emptySet())
    private val failedPlatforms = MutableStateFlow<Set<DiscoveryPlatform>>(emptySet())
    private val recentSearches = MutableStateFlow(
        savedStateHandle.get<ArrayList<String>>(RECENT_SEARCHES_KEY).orEmpty().toList(),
    )

    // Pair platform and its boards atomically inside flatMapLatest so platform and boards never desync.
    private val currentPlatformBoards = selectedPlatform.flatMapLatest { platform ->
        discoveryRepository.observeBoards(platform)
            .map<List<BookBoard>, Pair<DiscoveryPlatform, List<BookBoard>?>> { boards ->
                platform to boards.filter { it.platform == platform }
            }
            .onStart { emit(platform to null) }
    }

    private val localPreferences = combine(
        shelf.observeShelfItems().map { items ->
            items.flatMap {
                when (it) {
                    is ShelfItem.BookItem -> listOf(it)
                    is ShelfItem.GroupItem -> it.books
                }
            }.map { it.book to (it.progressPercent ?: 0f) }
        }.distinctUntilChanged(),
        stats.observeTopBooks(100),
    ) { items, totals ->
        val time = totals.associate { it.bookId to it.seconds }
        val engagement = items.associate { (book, percent) ->
            book.id to readingWeight(book.readStatus, percent, time[book.id] ?: 0L)
        }
        items.map { it.first } to engagement
    }

    val recommendations = combine(localPreferences, platformKeys, insights.sessionRevision) { (books, weights), ids, _ ->
        if (!insights.connected) return@combine emptyList()
        val keys = books.filter { it.lastReadAt != null && it.id in ids }
            .sortedByDescending { it.lastReadAt }.take(10).sortedByDescending { weights[it.id] }.mapNotNull { ids[it.id] }
        try {
            mergePicks(insights.recommendations(keys), ids.values.toSet(), books.map { it.title.trim() to it.author.trim() }.toSet())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val baseUiState = combine(
        currentPlatformBoards,
        localPreferences,
        pullRefreshingPlatforms,
        autoRefreshingPlatforms,
        failedPlatforms,
    ) { (platform, boards), (shelfBooks, engagement), pullRefreshingSet, autoRefreshingSet, failedSet ->
        val isPullRefreshing = platform in pullRefreshingSet
        val isAutoRefreshing = platform in autoRefreshingSet
        val isInitialLoading = boards == null || (boards.isEmpty() && (isAutoRefreshing || isPullRefreshing))
        DiscoveryUiState(
            availablePlatforms = availablePlatforms,
            selectedPlatform = platform,
            boards = boards,
            matchedLocalBookIds = matchShelfBooks(boards.orEmpty(), shelfBooks),
            picks = personalPicks(boards.orEmpty().flatMap { it.books }, shelfBooks, engagement),
            isRefreshing = isPullRefreshing,
            isInitialLoading = isInitialLoading,
            lastRefreshFailed = platform in failedSet,
        )
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    val uiState: StateFlow<DiscoveryUiState> = combine(baseUiState, recentSearches) { state, searches ->
        state.copy(recentSearches = searches)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiscoveryUiState(
            availablePlatforms = availablePlatforms,
            selectedPlatform = selectedPlatform.value,
            isInitialLoading = true,
        ),
    )

    fun selectPlatform(platform: DiscoveryPlatform) {
        if (platform !in availablePlatforms || platform == selectedPlatform.value) return
        selectedPlatform.value = platform
        discoveryRepository.saveSelectedPlatform(platform)
        refreshIfStale(platform)
    }

    fun recordSearch(query: String) {
        val trimmed = query.trim().takeIf { it.isNotEmpty() } ?: return
        val updated = (listOf(trimmed) + recentSearches.value.filterNot { it.equals(trimmed, true) }).take(8)
        recentSearches.value = updated
        savedStateHandle[RECENT_SEARCHES_KEY] = ArrayList(updated)
    }

    fun clearRecentSearches() {
        recentSearches.value = emptyList()
        savedStateHandle[RECENT_SEARCHES_KEY] = arrayListOf<String>()
    }

    fun refreshIfStale(platform: DiscoveryPlatform = selectedPlatform.value) {
        if (platform in autoRefreshingPlatforms.value) return
        autoRefreshingPlatforms.update { it + platform }
        viewModelScope.launch {
            try {
                val outcome = discoveryRepository.refresh(force = false, platform = platform)
                failedPlatforms.update { current ->
                    if (outcome == DiscoveryRefreshOutcome.FAILED) current + platform else current - platform
                }
            } finally {
                autoRefreshingPlatforms.update { it - platform }
            }
        }
    }

    fun refresh() {
        val platform = selectedPlatform.value
        if (platform in pullRefreshingPlatforms.value) return
        pullRefreshingPlatforms.update { it + platform }
        viewModelScope.launch {
            try {
                val outcome = discoveryRepository.refresh(force = true, platform = platform)
                failedPlatforms.update { current ->
                    if (outcome == DiscoveryRefreshOutcome.FAILED) current + platform else current - platform
                }
            } finally {
                pullRefreshingPlatforms.update { it - platform }
            }
        }
    }

    private fun matchShelfBooks(
        boards: List<BookBoard>,
        shelfBooks: List<Book>,
    ): Map<String, String> = buildMap {
        boards.asSequence()
            .flatMap { it.books }
            .distinctBy(RankedBook::compositeId)
            .forEach { ranked ->
                if (ranked.author.isNotBlank()) {
                    val matched = shelfBooks.singleOrNull {
                        it.title.trim() == ranked.title.trim() &&
                            it.author.trim() == ranked.author.trim()
                    }
                    if (matched != null) {
                        put(ranked.compositeId, matched.id)
                    }
                }
            }
    }

    private companion object {
        const val RECENT_SEARCHES_KEY = "discovery.recentSearches"
    }
}

internal data class PersonalPick(val book: RankedBook, val reason: String)

internal fun readingWeight(status: ReadStatus, percent: Float, seconds: Long): Int {
    val progress = when {
        status == ReadStatus.FINISHED || percent >= 90f -> 3
        percent >= 30f -> 2
        status == ReadStatus.READING || percent > 0f -> 1
        else -> 0
    }
    return progress + (seconds / 1800L).coerceIn(0L, 3L).toInt()
}

internal fun personalPicks(pool: List<RankedBook>, shelf: List<Book>, engagement: Map<String, Int> = emptyMap()): List<PersonalPick> {
    val saved = shelf.filterNot { it.isDeleted }
    val titles = saved.map { it.title.trim() }.toSet()
    val authors = mutableMapOf<String, Int>()
    val categories = mutableMapOf<String, Int>()
    val tags = mutableMapOf<String, Int>()
    val unique = pool.distinctBy { it.compositeId }
    saved.sortedByDescending { it.lastReadAt ?: it.addedAt }.take(20).forEachIndexed { i, book ->
        val weight = engagement.getOrDefault(book.id, 0) + (if (book.lastReadAt != null) 3 else 1) + (if (book.isPinned) 2 else 0) +
            (if (i < 3) 1 else 0)
        val author = book.author.trim()
        if (author.isNotEmpty() && author !in setOf("未知", "未知作者", "佚名")) authors[author] = authors.getOrDefault(author, 0) + weight
        val match = unique.singleOrNull {
            it.title.trim() == book.title.trim() && (author.isEmpty() || it.author.trim() == author)
        } ?: return@forEachIndexed
        if (match.category.isNotBlank()) categories[match.category] = categories.getOrDefault(match.category, 0) + weight
        match.tags.filter(String::isNotBlank).distinct().forEach { tags[it] = tags.getOrDefault(it, 0) + weight }
    }
    return unique.filterNot { it.title.trim() in titles }.mapNotNull { candidate ->
        val author = authors[candidate.author.trim()] ?: 0
        val genre = categories[candidate.category] ?: 0
        val tag = candidate.tags.maxByOrNull { tags[it] ?: 0 }
        val affinity = tags[tag] ?: 0
        val reason = when {
            author > 0 -> "书架作者 · ${candidate.author}"
            affinity > 0 -> "相同标签 · $tag"
            genre > 0 -> "常读分类 · ${candidate.category}"
            else -> return@mapNotNull null
        }
        (author * 4 + affinity * 2 + genre) to PersonalPick(candidate, reason)
    }.sortedByDescending { it.first }.take(12).map { it.second }
}

internal fun mergePicks(rows: List<InsightBook>, keys: Set<String>, titles: Set<Pair<String, String>>) =
    rows.filterNot { "${it.source}:${it.id}" in keys || it.author.isNotBlank() && (it.title to it.author) in titles }
        .groupBy { it.source to it.id }.values.sortedByDescending { it.size }.map { it.first() }
