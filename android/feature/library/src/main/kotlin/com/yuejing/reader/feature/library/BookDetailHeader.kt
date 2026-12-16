package com.yuejing.reader.feature.library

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .background(tokens.detailHeaderBackdrop),
    ) {
        if (coverModel != null) {
            AsyncImage(
                model = coverModel,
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
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.library_back),
                        tint = tokens.detailHeaderOnSurface,
                    )
                }
            }
            val fontScale = LocalDensity.current.fontScale
            var titleExpanded by rememberSaveable(title) { mutableStateOf(false) }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
            ) {
                val compact = maxWidth < 340.dp || fontScale >= 1.3f
                val coverWidth = if (compact) 76.dp else 92.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DetailCover(
                        title = title,
                        coverModel = coverModel,
                        modifier = Modifier.width(coverWidth),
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
                            fontSize = if (compact) 19.sp else 22.sp,
                            lineHeight = if (compact) 25.sp else 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.detailHeaderOnSurface,
                            maxLines = if (titleExpanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { titleExpanded = !titleExpanded },
                        )
                        if (author.isNotBlank() && author != "未知") {
                            Text(
                                text = author,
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
        return null
    }
    if (rankedDetail != null) {
        if (rankedDetail.book.platform == DiscoveryPlatform.QIDIAN) {
            val id = rankedDetail.book.id
            val covers = remember(context) { context.assets.list("qidian/covers").orEmpty().toSet() }
            if ("$id.jpg" in covers) {
                return "file:///android_asset/qidian/covers/$id.jpg"
            }
        }
        return rankedDetail.book.cover.takeIf { it.isNotBlank() }
    }
    return null
}
