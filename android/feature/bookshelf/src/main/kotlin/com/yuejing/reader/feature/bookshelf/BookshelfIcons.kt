package com.yuejing.reader.feature.bookshelf

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 书架专用轻量矢量图标（无需引入 material-icons-extended）。
 */
internal object BookshelfIcons {

    val GridView: ImageVector by lazy {
        ImageVector.Builder(
            name = "GridView",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black), pathFillType = PathFillType.NonZero) {
                // Top-left
                moveTo(3f, 3f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(3f); close()
                moveTo(5f, 5f); verticalLineTo(9f); horizontalLineTo(9f); verticalLineTo(5f); close()
                // Top-right
                moveTo(13f, 3f); horizontalLineTo(21f); verticalLineTo(11f); horizontalLineTo(13f); close()
                moveTo(15f, 5f); verticalLineTo(9f); horizontalLineTo(19f); verticalLineTo(5f); close()
                // Bottom-left
                moveTo(3f, 13f); horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(3f); close()
                moveTo(5f, 15f); verticalLineTo(19f); horizontalLineTo(9f); verticalLineTo(15f); close()
                // Bottom-right
                moveTo(13f, 13f); horizontalLineTo(21f); verticalLineTo(21f); horizontalLineTo(13f); close()
                moveTo(15f, 15f); verticalLineTo(19f); horizontalLineTo(19f); verticalLineTo(15f); close()
            }
        }.build()
    }

    val ListView: ImageVector by lazy {
        ImageVector.Builder(
            name = "ListView",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 5f); horizontalLineTo(7f); verticalLineTo(7f); horizontalLineTo(3f); close()
                moveTo(9f, 5f); horizontalLineTo(21f); verticalLineTo(7f); horizontalLineTo(9f); close()
                moveTo(3f, 11f); horizontalLineTo(7f); verticalLineTo(13f); horizontalLineTo(3f); close()
                moveTo(9f, 11f); horizontalLineTo(21f); verticalLineTo(13f); horizontalLineTo(9f); close()
                moveTo(3f, 17f); horizontalLineTo(7f); verticalLineTo(19f); horizontalLineTo(3f); close()
                moveTo(9f, 17f); horizontalLineTo(21f); verticalLineTo(19f); horizontalLineTo(9f); close()
            }
        }.build()
    }

    val Sort: ImageVector by lazy {
        ImageVector.Builder(
            name = "Sort",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(3f, 6f); horizontalLineTo(21f); verticalLineTo(8f); horizontalLineTo(3f); close()
                moveTo(3f, 11f); horizontalLineTo(15f); verticalLineTo(13f); horizontalLineTo(3f); close()
                moveTo(3f, 16f); horizontalLineTo(9f); verticalLineTo(18f); horizontalLineTo(3f); close()
            }
        }.build()
    }
}
