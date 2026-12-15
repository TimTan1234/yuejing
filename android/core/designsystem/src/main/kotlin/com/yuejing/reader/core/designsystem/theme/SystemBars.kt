package com.yuejing.reader.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf

/**
 * Single-owner callback provided by YueJingApp so screens report their desired
 * status bar icon polarity (`darkIcons = true` -> dark icons on light surface;
 * `darkIcons = false` -> light/white icons on dark artwork or dark surface)
 * without directly mutating `WindowInsetsControllerCompat`.
 */
fun interface StatusBarAppearanceReporter {
    fun report(routeKey: String, darkIcons: Boolean?)
}

val LocalStatusBarAppearanceReporter = compositionLocalOf<StatusBarAppearanceReporter> {
    StatusBarAppearanceReporter { _, _ -> }
}

object SystemBarRouteKeys {
    const val BOOKSHELF = "bookshelf"
    const val LIBRARY = "library"
    const val MINE = "mine"
    const val BOOK_DETAIL = "book_detail"
    const val READER = "reader"
}

/**
 * Reports [darkIcons] for [routeKey] to the single window owner in YueJingApp.
 * Clears its override on dispose so tab switches and back navigation restore cleanly.
 */
@Composable
fun ReportStatusBarAppearance(
    routeKey: String,
    darkIcons: Boolean,
) {
    val reporter = LocalStatusBarAppearanceReporter.current
    DisposableEffect(reporter, routeKey) {
        onDispose {
            reporter.report(routeKey, null)
        }
    }
    LaunchedEffect(reporter, routeKey, darkIcons) {
        reporter.report(routeKey, darkIcons)
    }
}

/**
 * Single-owner callback provided by YueJingApp so screens in transient selection/batch modes
 * can temporarily hide the root bottom navigation bar and avoid stacked bottom bars.
 */
fun interface BottomBarVisibilityReporter {
    fun reportHidden(routeKey: String, hidden: Boolean)
}

val LocalBottomBarVisibilityReporter = compositionLocalOf<BottomBarVisibilityReporter> {
    BottomBarVisibilityReporter { _, _ -> }
}

@Composable
fun ReportBottomBarHidden(
    routeKey: String,
    hidden: Boolean,
) {
    val reporter = LocalBottomBarVisibilityReporter.current
    DisposableEffect(reporter, routeKey) {
        onDispose {
            reporter.reportHidden(routeKey, false)
        }
    }
    LaunchedEffect(reporter, routeKey, hidden) {
        reporter.reportHidden(routeKey, hidden)
    }
}
