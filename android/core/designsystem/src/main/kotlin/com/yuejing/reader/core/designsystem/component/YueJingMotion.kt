package com.yuejing.reader.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Nested pages inherit an exiting parent's inactive state, including their BackHandlers.
val LocalPageActive = compositionLocalOf { true }

/** Render both pages during navigation. Keep the deeper page on top in either direction. */
@Composable
fun <T> YueJingPageTransition(
    target: T,
    depth: (T) -> Int,
    modifier: Modifier = Modifier,
    pageKey: (T) -> Any? = { it },
    content: @Composable (T) -> Unit,
) {
    // Changes within a page (typing, progress, etc.) must not start a navigation.
    // The previous holder keeps its last data until that page finishes sliding out.
    val current = key(pageKey(target)) { rememberUpdatedState(target) }
    AnimatedContent(
        targetState = current,
        contentKey = { pageKey(it.value) },
        modifier = modifier.fillMaxSize().clipToBounds(),
        label = "pageNavigation",
        transitionSpec = {
            val returning = depth(targetState.value) < depth(initialState.value)
            val enter = if (returning) {
                slideInHorizontally(tween(240, easing = LinearOutSlowInEasing)) { -it / 24 }
            } else {
                fadeIn(tween(200)) + slideInHorizontally(tween(240, easing = LinearOutSlowInEasing)) { it / 9 }
            }
            val exit = if (returning) {
                fadeOut(tween(230, easing = FastOutSlowInEasing)) +
                    slideOutHorizontally(tween(240, easing = LinearOutSlowInEasing)) { it / 9 }
            } else {
                slideOutHorizontally(tween(240)) { -it / 24 }
            }
            (enter togetherWith exit).apply {
                targetContentZIndex = depth(targetState.value).toFloat()
            }.using(null)
        },
    ) { page ->
        val active = LocalPageActive.current && page === current
        CompositionLocalProvider(LocalPageActive provides active) {
            Box(
                Modifier.fillMaxSize().background(YueJingThemeTokens.extendedColors.pageBackground)
                    .then(if (active) Modifier else Modifier.clearAndSetSemantics { }),
            ) {
                // A page may emit several children (a search bar above a list); stack them, never overlap.
                Column(Modifier.fillMaxSize()) { content(page.value) }
                // An outgoing top bar must not consume another tap on the way out.
                if (!active) Box(Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                })
            }
        }
    }
}

/** Keep only the active page composed so the previous page cannot retain back handlers or focus. */
@Composable
fun Modifier.pageChangeMotion(page: Any): Modifier {
    var previous by remember { mutableStateOf(page) }
    val progress = remember(page) { Animatable(if (page == previous) 1f else 0f) }
    LaunchedEffect(progress) {
        previous = page
        if (progress.value < 1f) progress.animateTo(1f, tween(190, easing = LinearOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = 0.65f + 0.35f * progress.value
        translationY = 8.dp.toPx() * (1f - progress.value)
    }
}

/** Only for explicit close buttons. Material already animates back, scrim and drag dismissals. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetClose(sheet: SheetState, onDismiss: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    return remember(sheet, scope) {
        var closing: Job? = null
        val close: () -> Unit = {
            if (closing?.isActive != true) {
                closing = scope.launch {
                    sheet.hide()
                    if (!sheet.isVisible) dismiss()
                }
            }
        }
        close
    }
}
