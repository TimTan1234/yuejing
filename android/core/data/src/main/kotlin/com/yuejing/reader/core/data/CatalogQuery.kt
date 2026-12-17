package com.yuejing.reader.core.data

import kotlinx.serialization.Serializable

@Serializable
data class CatalogOptions(
    val platforms: Map<String, String>, val sorts: List<String>, val defaultSort: String,
    val lengths: List<Int>, val choices: Map<String, List<String>>,
    val minimums: Map<String, List<Double>>, val genres: Map<String, List<String>>,
    val tags: List<String>, val sortLabels: Map<String, String>,
)

@Serializable
data class Minimum(val param: String, val value: Double)

@Serializable
data class CatalogFilters(
    val tags: List<String> = emptyList(), val excludeTags: List<String> = emptyList(),
    val tagMatch: String? = null, val genre: String? = null, val subgenre: String? = null,
    val status: String? = null, val minWords: Int? = null, val maxWords: Int? = null,
    val updated: String? = null, val hideDropped: Boolean = false,
    val audience: String? = null, val pov: String? = null, val access: String? = null,
    val minimum: Minimum? = null,
) {
    fun supported(o: CatalogOptions): CatalogFilters {
        val included = tags.intersect(o.tags.toSet()).toList()
        return copy(
            tags = included, excludeTags = excludeTags.filter { it in o.tags },
            tagMatch = tagMatch?.takeIf { included.size > 1 },
            genre = genre?.takeIf { it in o.genres },
            subgenre = subgenre?.takeIf { it in o.genres[genre].orEmpty() },
            audience = audience?.takeIf { it in o.choices["audience"].orEmpty() },
            pov = pov?.takeIf { it in o.choices["pov"].orEmpty() },
            access = access?.takeIf { it in o.choices["access"].orEmpty() },
            minimum = minimum?.takeIf { it.value in o.minimums[it.param].orEmpty() },
        )
    }
}

@Serializable
data class CatalogQuery(
    val source: String, val filters: CatalogFilters = CatalogFilters(),
    val sort: String? = null, val page: Int = 1,
    val action: String = "catalog", val id: String? = null, val title: String = "",
    val board: String? = null, val channel: String? = null, val listId: String? = null, val prefetch: String? = null,
) {
    fun supported(o: CatalogOptions) = copy(filters = filters.supported(o), sort = sort?.takeIf { it in o.sorts })
}

@Serializable
data class BookListRef(val source: String, val id: String, val title: String)

@Serializable
data class InsightBoard(val code: String, val title: String, val default: String, val channels: Map<String, String>)

fun relatedQuery(key: String, title: String, action: String = "like"): String =
    kotlinx.serialization.json.Json.encodeToString(CatalogQuery.serializer(),
        CatalogQuery(key.substringBefore(':'), action = action, id = key.substringAfter(':'), title = title))
