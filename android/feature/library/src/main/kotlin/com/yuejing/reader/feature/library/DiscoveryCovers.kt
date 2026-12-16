package com.yuejing.reader.feature.library

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private object BundledCovers {
    @Volatile private var names: Set<String>? = null
    fun index(context: Context): Set<String> = names ?: synchronized(this) {
        names ?: context.assets.list("qidian/covers").orEmpty().toSet().also { names = it }
    }
}

internal fun coverModel(context: Context, book: RankedBook): String =
    if (book.platform == DiscoveryPlatform.QIDIAN && "${book.id}.jpg" in BundledCovers.index(context))
        "file:///android_asset/qidian/covers/${book.id}.jpg"
    else book.cover

internal fun thumbnail(context: Context, book: RankedBook): ImageRequest {
    val model = coverModel(context, book)
    val width = (context.resources.displayMetrics.density * 112).toInt().coerceIn(112, 448)
    return ImageRequest.Builder(context).data(model).size(width, width * 4 / 3)
        .memoryCacheKey("catalog:$width:$model")
        .crossfade(if (android.animation.ValueAnimator.areAnimatorsEnabled()) 180 else 0).build()
}

@Composable
internal fun PrefetchCovers(list: LazyListState, keys: List<String>, byKey: Map<String, List<RankedBook>>) {
    val context = LocalContext.current
    LaunchedEffect(list, keys, byKey) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collectLatest { end ->
            if (end == null) return@collectLatest
            delay(220)
            val next = keys.asSequence().drop(end + 1).flatMap { byKey[it].orEmpty() }
                .distinctBy { it.compositeId }.take(4)
            coroutineScope {
                next.forEach { book ->
                    if (book.cover.isNotBlank()) launch { context.imageLoader.execute(thumbnail(context, book)) }
                }
            }
        }
    }
}
