package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.theme.ThemeRules
import io.github.agaruppa.minisnews.ui.theme.MinisNewsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Единственная Activity. Тема — из палитры лончера (ThemeRepository), применяется ко всему
 * UI через MaterialTheme; при смене темы лончера палитра обновляется Flow-ом и экран
 * перерисовывается без перезапуска.
 *
 * Экран рисуется под системными полосами (edge-to-edge): полосы прозрачные, а иконки
 * полос — контрастные к полярности палитры (светлые на тёмной теме и наоборот).
 *
 * Сюда же приходит OPML из других приложений: «Открыть с помощью» (ACTION_VIEW) и
 * «Поделиться» (ACTION_SEND). Файл читается в IO-потоке, импорт — тем же путём, что в
 * подписках, результат показывается общим снэкбаром (см. [AppNav]).
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        // Полярность известна до первой отрисовки: берём её из текущей палитры, чтобы
        // иконки системных полос не мигали при старте.
        val startDark = app.themeRepository.palette.value.dark
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { startDark },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { startDark },
        )
        handleOpmlIntent(app, intent)
        setContent {
            val palette by app.themeRepository.palette.collectAsStateWithLifecycle()
            // Размер текста интерфейса (5.4) — из настроек, применяется ко всему UI.
            val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val context = LocalContext.current
            // Смена темы на ходу (лончер / система / режим «Обои») — перекрашиваем иконки полос.
            LaunchedEffect(palette.dark) {
                val window = (context as? ComponentActivity)?.window ?: return@LaunchedEffect
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !palette.dark
                controller.isAppearanceLightNavigationBars = !palette.dark
            }
            MinisNewsTheme(
                palette = palette,
                textScalePercent = settings.uiTextScale,
                dynamicColors = ThemeRules.usesDynamicColors(settings.themeMode),
            ) {
                AppNav(app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpmlIntent(application as App, intent)
    }

    /**
     * Разбирает входящий intent один раз: полезную нагрузку забираем, а сам intent
     * подменяем пустым — иначе при повороте экрана (повторный onCreate) файл
     * импортировался бы снова.
     */
    private fun handleOpmlIntent(app: App, intent: Intent?) {
        val payload = OpmlImport.payloadOf(intent) ?: return
        setIntent(Intent(Intent.ACTION_MAIN))
        // Запускаем в appScope, чтобы поворот экрана во время импорта не обрывал его.
        app.appScope.launch {
            val text = withContext(Dispatchers.IO) { OpmlImport.read(app, payload) }
            val xml = text.getOrNull()
            if (xml == null) {
                app.uiMessages.value = ImportMessages.readFailed(text.exceptionOrNull()?.message)
                return@launch
            }
            ImportMessages.check(xml)?.let { problem ->
                app.uiMessages.value = problem
                return@launch
            }
            app.uiMessages.value = runCatching {
                OpmlImport.importText(app.feedRepository, app.refreshManager, xml, app.appScope)
            }.getOrElse { ImportMessages.readFailed(it.message) }
        }
    }
}
