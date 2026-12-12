package com.yuejing.reader

import android.os.Bundle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yuejing.reader.core.designsystem.theme.AppAppearance
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var appearance by remember {
                mutableStateOf(AppAppearance.entries.find { it.name == preferences.getString("mode", null) }
                    ?: AppAppearance.SYSTEM)
            }
            val dark = when (appearance) {
                AppAppearance.SYSTEM -> isSystemInDarkTheme()
                AppAppearance.LIGHT -> false
                AppAppearance.DARK -> true
            }
            YueJingTheme(darkTheme = dark) {
                YueJingApp(window, appearance) { mode ->
                    appearance = mode
                    preferences.edit().putString("mode", mode.name).apply()
                }
            }
        }
    }
}
