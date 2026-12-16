@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.yuejing.reader.feature.library

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

private val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
private val LocalPage = compositionLocalOf<AnimatedVisibilityScope?> { null }
internal class CoverOrigin { var slot by mutableStateOf("") }
internal val LocalOrigin = compositionLocalOf<CoverOrigin?> { null }

@Composable
fun CoverTransitions(content: @Composable () -> Unit) {
    val origin = remember { CoverOrigin() }
    SharedTransitionLayout {
        CompositionLocalProvider(LocalShared provides this, LocalOrigin provides origin, content = content)
    }
}

@Composable
fun CoverPage(scope: AnimatedVisibilityScope, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPage provides scope, content = content)
}

@Composable
internal fun Modifier.coverTransition(id: String?, slot: String?): Modifier {
    val shared = LocalShared.current ?: return this
    val page = LocalPage.current ?: return this
    if (id == null || slot.isNullOrBlank() || !ValueAnimator.areAnimatorsEnabled()) return this
    return with(shared) {
        this@coverTransition.sharedElement(
            rememberSharedContentState("cover:$slot:$id"), page,
            boundsTransform = { _, _ -> tween(280) },
        )
    }
}
