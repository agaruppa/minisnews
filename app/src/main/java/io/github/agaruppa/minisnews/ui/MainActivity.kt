package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.ui.theme.MinisNewsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Единственная Activity. Тема — из палитры лончера (ThemeRepository), применяется ко всему
 * UI через MaterialTheme; при смене темы лончера палитра обновляется Flow-ом и экран
 * перерисовывается без перезапуска.
 *
 * Сюда же приходит OPML из других приложений: «Открыть с помощью» (ACTION_VIEW) и
 * «Поделиться» (ACTION_SEND). Файл читается в IO-потоке, импорт — тем же путём, что в
 * подписках, результат показывается общим снэкбаром (см. [AppNav]).
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        handleOpmlIntent(app, intent)
        setContent {
            val palette by app.themeRepository.palette.collectAsStateWithLifecycle()
            // Размер текста интерфейса (5.4) — из настроек, применяется ко всему UI.
            val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            MinisNewsTheme(palette, settings.uiTextScale) {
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
        lifecycleScope.launch {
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
