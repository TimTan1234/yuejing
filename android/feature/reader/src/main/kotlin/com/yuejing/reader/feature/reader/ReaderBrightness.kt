package com.yuejing.reader.feature.reader

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

private fun Window.applyBrightness(value: Float) {
    val params = attributes
    if (params.screenBrightness == value) return
    params.screenBrightness = value
    attributes = params
}

/** Activity and sheet windows share the setting; each restores its own original value. */
@Composable
internal fun ReaderWindowBrightnessEffect(window: Window?) {
    val brightness = rememberUpdatedState(normalizeReaderBrightness(LocalReaderBrightness.current))
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(window, lifecycle) {
        val target = window ?: return@DisposableEffect onDispose {}
        val original = target.attributes.screenBrightness
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> target.applyBrightness(brightness.value)
                Lifecycle.Event.ON_PAUSE -> target.applyBrightness(original)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            target.applyBrightness(original)
        }
    }
    SideEffect {
        if (window != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            window.applyBrightness(brightness.value)
        }
    }
}

@Composable
internal fun ReaderKeepScreenOnEffect(enabled: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle, enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val previous = view.keepScreenOn
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.keepScreenOn = true
                Lifecycle.Event.ON_PAUSE -> view.keepScreenOn = previous
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.keepScreenOn = previous
        }
    }
}
