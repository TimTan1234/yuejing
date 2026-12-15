package com.yuejing.reader.feature.reader

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal val LocalReaderBrightness = staticCompositionLocalOf { -1f }

internal fun normalizeReaderBrightness(value: Float): Float = when {
    !value.isFinite() || value < 0f -> -1f
    else -> value.coerceIn(0.05f, 1f)
}

/** Activity and sheet windows share the setting; each restores its own original value. */
@Composable
internal fun ReaderWindowBrightnessEffect(window: Window?) {
    val brightness = rememberUpdatedState(normalizeReaderBrightness(LocalReaderBrightness.current))
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(window, lifecycle) {
        val target = window ?: return@DisposableEffect onDispose {}
        val original = target.attributes.screenBrightness
        fun apply(value: Float) {
            target.attributes = target.attributes.apply { screenBrightness = value }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> apply(brightness.value)
                Lifecycle.Event.ON_STOP -> apply(original)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            apply(original)
        }
    }
    SideEffect {
        if (window != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            window.attributes = window.attributes.apply { screenBrightness = brightness.value }
        }
    }
}
