package io.github.agaruppa.minisnews.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.ui.theme.MinisNewsTheme

/**
 * Единственная Activity. Тема — из палитры лончера (ThemeRepository), применяется ко всему
 * UI через MaterialTheme; при смене темы лончера палитра обновляется Flow-ом и экран
 * перерисовывается без перезапуска.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        setContent {
            val palette by app.themeRepository.palette.collectAsStateWithLifecycle()
            // Размер текста интерфейса (5.4) — из настроек, применяется ко всему UI.
            val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            MinisNewsTheme(palette, settings.uiTextScale) {
                AppNav(app)
            }
        }
    }
}
