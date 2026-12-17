package com.yuejing.reader.feature.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import com.yuejing.reader.core.data.CatalogOptions
import com.yuejing.reader.core.data.CatalogQuery
import com.yuejing.reader.core.data.InsightBook
import com.yuejing.reader.core.data.InsightResponse
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Owned by the view model: searching sources replaces the whole discovery page, so the page cannot keep it. */
internal class CatalogState(private val saved: SavedStateHandle) {
    private var openState by mutableStateOf(saved.get<Boolean>(OPEN) ?: (saved.get<String>(ROUTE) != null))
    var open: Boolean
        get() = openState
        set(value) {
            openState = value
            saved[OPEN] = value
        }

    private var queryState by mutableStateOf(
        (saved.get<String>(QUERY) ?: saved.get<String>(ROUTE))?.let { runCatching { Json.decodeFromString<CatalogQuery>(it) }.getOrNull() }
            ?: CatalogQuery("fanqie"),
    )
    var query: CatalogQuery
        get() = queryState
        set(value) {
            if (value == queryState) return
            if (value.source != queryState.source) options = null
            queryState = value
            results = CatalogResultsState()
            saved[QUERY] = Json.encodeToString(value)
        }

    /** Options of the current platform, null until loaded. */
    var options by mutableStateOf<CatalogOptions?>(null)
    /** Kept when one platform fails to load, so another can still be chosen. */
    var platforms by mutableStateOf<Map<String, String>>(emptyMap())
    var results by mutableStateOf(CatalogResultsState())
        private set

    var boards by mutableStateOf<List<com.yuejing.reader.core.data.InsightBoard>?>(null)
    var selected by mutableStateOf<com.yuejing.reader.core.data.BookListRef?>(null)
    var members by mutableStateOf(CatalogResultsState())
    fun openList(ref: com.yuejing.reader.core.data.BookListRef) {
        selected = ref
        members = CatalogResultsState()
    }

    private var revision = -1L

    /** Drops everything fetched with an earlier access code. */
    fun useSession(current: Long) {
        if (revision != -1L && revision != current) {
            options = null
            boards = null
            selected = null
            members = CatalogResultsState()
            platforms = emptyMap()
            results = CatalogResultsState()
        }
        revision = current
    }

    private companion object {
        const val OPEN = "catalog.open"
        const val QUERY = "catalog.query"
        /** Argument of the page when it is opened for a tag. */
        const val ROUTE = "catalog"
    }
}

internal class CatalogResultsState {
    val books = mutableStateListOf<InsightBook>()
    val lists = mutableStateListOf<com.yuejing.reader.core.data.BookListRef>()
    val list = LazyListState()
    var response by mutableStateOf<InsightResponse?>(null)
        private set
    var page by mutableIntStateOf(1)
    var loadedPage by mutableIntStateOf(0)
        private set

    fun add(number: Int, value: InsightResponse) {
        lists.addAll(value.lists)
        val seen = books.mapTo(mutableSetOf()) { it.source to it.id }
        books.addAll(value.books.filter { seen.add(it.source to it.id) })
        response = value
        loadedPage = number
    }
}
