package com.yuejing.reader.feature.library

import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.ShelfBookDetail
import java.io.File

@Composable
internal fun DetailHeader(
    title: String,
    author: String,
    coverModel: Any?,
    meta: String,
    rankedId: String?,
    interactive: Boolean,
    scrollOffset: () -> Int,
    onAuthor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val context = LocalContext.current
    var coverTint by remember(coverModel) { mutableStateOf(androidx.compose.ui.graphics.Color.Transparent) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .background(tokens.detailHeaderBackdrop),
    ) {
        if (coverModel != null) {
            AsyncImage(
                model = remember(context, coverModel) {
                    coil.request.ImageRequest.Builder(context).data(coverModel)
                        .allowHardware(false).size(128, 128).build()
                },
                onSuccess = { state ->
                    val bitmap = (state.result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    if (bitmap != null && !bitmap.isRecycled && bitmap.config != android.graphics.Bitmap.Config.HARDWARE) {
                        // Quantize a small grid; tint the backdrop with its most frequent color family.
                        val pixels = IntArray(64) { i ->
                            bitmap.getPixel((i % 8) * bitmap.width / 8, (i / 8) * bitmap.height / 8) and 0x00E0E0E0
                        }
                        pixels.toList().groupingBy { it }.eachCount().maxByOrNull { it.value }?.let {
                            coverTint = androidx.compose.ui.graphics.Color(it.key or 0xFF000000.toInt()).copy(alpha = 0.26f)
                        }
                    }
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .scale(1.18f)
                    .blur(22.dp),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(coverTint)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            tokens.detailHeaderScrimTop,
                            tokens.detailHeaderScrimBottom,
                        ),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(bottom = 32.dp),
        ) {
            Spacer(Modifier.height(56.dp))
            val fontScale = LocalDensity.current.fontScale
            var titleExpanded by rememberSaveable(title) { mutableStateOf(false) }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val offset = scrollOffset().toFloat()
                        translationY = offset * 0.65f
                        alpha = (1f - (offset - 24.dp.toPx()) / 48.dp.toPx()).coerceIn(0f, 1f)
                    }
                    .padding(horizontal = 16.dp),
            ) {
                val compact = maxWidth < 288.dp || fontScale >= 1.5f
                val coverWidth = if (compact) 76.dp else 94.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DetailCover(
                        title = title,
                        coverModel = coverModel,
                        modifier = Modifier.width(coverWidth).coverTransition(rankedId, LocalOrigin.current?.slot).graphicsLayer {
                            val progress = (scrollOffset() / 72.dp.toPx()).coerceIn(0f, 1f)
                            scaleX = 1f - 0.35f * progress
                            scaleY = scaleX
                        },
                    )
                    Spacer(modifier = Modifier.width(if (compact) 12.dp else 16.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            fontSize = if (compact) 19.sp else 21.sp,
                            lineHeight = if (compact) 25.sp else 28.sp,
                            fontWeight = FontWeight.Medium,
                            color = tokens.detailHeaderOnSurface,
                            maxLines = if (titleExpanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(enabled = interactive) { titleExpanded = !titleExpanded },
                        )
                        if (author.isNotBlank() && author != "未知") {
                            Text(
                                text = "$author ›",
                                modifier = Modifier.clickable(enabled = interactive, onClick = onAuthor).padding(vertical = 4.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.detailHeaderSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.detailHeaderSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(18.dp)
                .background(tokens.cardSurface, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
        )
    }
}

@Composable
internal fun DetailToolbar(
    collapsed: Boolean,
    showSummary: Boolean,
    onShare: (() -> Unit)?,
    title: String,
    meta: String,
    coverModel: Any?,
    onBack: () -> Unit,
    onEdit: (() -> Unit)?,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val background = animateColorAsState(
        if (collapsed) tokens.cardSurface else tokens.cardSurface.copy(alpha = 0f),
        tween(160), label = "detailToolbarBackground",
    )
    val foreground = animateColorAsState(
        if (collapsed) colors.onSurface else tokens.detailHeaderOnSurface,
        tween(160), label = "detailToolbarContent",
    ).value
    Row(
        Modifier.fillMaxWidth()
            .background(background.value)
            .statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.library_back),
                tint = foreground)
        }
        Box(Modifier.weight(1f)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = showSummary,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(140)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(100)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DetailCover(title, coverModel, Modifier.width(26.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, color = foreground,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (onEdit != null) IconButton(onClick = onEdit) {
            Icon(Icons.Default.Edit, stringResource(R.string.book_detail_edit), tint = foreground)
        }
        if (onShare != null) IconButton(onClick = onShare) {
            Icon(Icons.Default.Share, "分享作品", tint = foreground)
        }
    }
}

@Composable
internal fun DetailCover(
    title: String,
    coverModel: Any?,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = modifier
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(8.dp))
            .background(androidx.compose.ui.graphics.Color(com.yuejing.reader.core.model.bookCoverPlaceholderArgb(title))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(8.dp),
            color = androidx.compose.ui.graphics.Color.White,
            fontFamily = FontFamily.Serif,
            maxLines = 3,
            fontSize = 14.sp,
            overflow = TextOverflow.Ellipsis,
        )
        if (coverModel != null) {
            AsyncImage(
                model = coverModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun resolveDetailCoverModel(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
): Any? {
    val context = LocalContext.current
    if (shelfDetail != null) {
        val localPath = shelfDetail.coverPath?.takeIf { it.isNotBlank() && File(it).exists() }
        if (localPath != null) return File(localPath)
        val remoteUrl = shelfDetail.coverUrl?.takeIf { it.isNotBlank() }
        if (remoteUrl != null) return remoteUrl
    }
    if (rankedDetail != null) {
        return coverModel(context, rankedDetail.book).takeIf { it.isNotBlank() }
    }
    return null
}
