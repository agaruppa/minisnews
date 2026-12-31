package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.TrackingNavTarget
import io.github.agaruppa.minisnews.refresh.TrackingNotifier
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

    @Volatile
    private var lastDark: Boolean = true

    @Volatile
    private var lastFullscreen: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        // Полярность известна до первой отрисовки: берём её из текущей палитры, чтобы
        // иконки системных полос не мигали при старте.
        val startDark = app.themeRepository.palette.value.dark
        lastDark = startDark
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { startDark },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { startDark },
        )
        handleTrackingIntent(app, intent)
        handleOpmlIntent(app, intent)
        setContent {
            val palette by app.themeRepository.palette.collectAsStateWithLifecycle()
            // Размер текста интерфейса (5.4) — из настроек, применяется ко всему UI.
            val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            // Смена темы и полноэкранного режима на ходу.
            LaunchedEffect(palette.dark, settings.fullscreen) {
                lastDark = palette.dark
                lastFullscreen = settings.fullscreen
                applySystemBars(dark = palette.dark, fullscreen = settings.fullscreen)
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

    override fun onResume() {
        super.onResume()
        (application as App).themeRepository.refreshFromLauncherAsync()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applySystemBars(dark = lastDark, fullscreen = lastFullscreen)
        }
    }

    private fun applySystemBars(dark: Boolean, fullscreen: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        if (fullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val app = application as App
        handleTrackingIntent(app, intent)
        handleOpmlIntent(app, intent)
    }

    private fun handleTrackingIntent(app: App, intent: Intent?) {
        if (intent == null) return
        val feedId = intent.getLongExtra(TrackingNotifier.EXTRA_OPEN_TRACKED_FEED_ID, -1L)
        val openFolder = intent.getBooleanExtra(TrackingNotifier.EXTRA_OPEN_TRACKED_FOLDER, false)
        if (feedId > 0L) {
            intent.removeExtra(TrackingNotifier.EXTRA_OPEN_TRACKED_FEED_ID)
            app.pendingTrackingNav.value = TrackingNavTarget.Topic(feedId)
        } else if (openFolder) {
            intent.removeExtra(TrackingNotifier.EXTRA_OPEN_TRACKED_FOLDER)
            app.pendingTrackingNav.value = TrackingNavTarget.Folder
        }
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
