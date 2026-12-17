package com.yuejing.reader

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.yuejing.reader.core.data.ThemeConfigRepository
import com.yuejing.reader.core.designsystem.theme.AppAppearance
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.model.ThemePreferences
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var themeConfigRepository: ThemeConfigRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var appearance by remember {
                mutableStateOf(AppAppearance.entries.find { it.name == preferences.getString("mode", null) }
                    ?: AppAppearance.SYSTEM)
            }
            val themePreferences by themeConfigRepository.preferences.collectAsState(
                initial = ThemePreferences(),
            )
            val dark = when (appearance) {
                AppAppearance.SYSTEM -> isSystemInDarkTheme()
                AppAppearance.LIGHT -> false
                AppAppearance.DARK -> true
            }
            val activeCustomTheme = themePreferences.activeTheme(isDark = dark)
            YueJingTheme(
                darkTheme = dark,
                customTheme = activeCustomTheme,
            ) {
                YueJingApp(window, appearance) { mode ->
                    appearance = mode
                    preferences.edit().putString("mode", mode.name).apply()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Leaving the app while the system bars animate can freeze Compose's insets midway. Ask for the real ones.
        window.decorView.requestApplyInsets()
    }
}
