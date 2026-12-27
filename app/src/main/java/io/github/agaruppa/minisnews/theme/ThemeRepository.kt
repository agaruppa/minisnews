package io.github.agaruppa.minisnews.theme

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import io.github.agaruppa.minisnews.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Тема приложения (п. 5 задания): читает палитру лончера из его ContentProvider,
 * кэширует её в DataStore на 12 часов, следит за изменениями через ContentObserver
 * (провайдер рассылает notifyChange) и за сменой дня/ночи в системе.
 *
 * Если лончера нет — светлая/тёмная по системе. Ничего не блокирует: чтение провайдера
 * идёт в IO с таймаутом 1.5 с.
 */
class ThemeRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    private val reader: LauncherThemeReader,
    private val scope: CoroutineScope,
) {
    private val _palette = MutableStateFlow(MinisPalette.lightDefault())
    val palette: StateFlow<MinisPalette> = _palette.asStateFlow()

    private var mode: String = ThemeRules.MODE_LAUNCHER
    private var systemDark: Boolean = false
    private var launcherPalette: MinisPalette? = null
    private var observer: ContentObserver? = null
    private var refreshJob: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        systemDark = isSystemDark(context.resources.configuration)
        context.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                val dark = isSystemDark(newConfig)
                if (dark != systemDark) {
                    systemDark = dark
                    emit()
                    scope.launch { refreshIfNeeded() }
                }
            }

            override fun onLowMemory() = Unit
        })
        observeLauncher()
        scope.launch {
            settings.settings.collect { s ->
                val switchedToLauncher = mode != ThemeRules.MODE_LAUNCHER && s.themeMode == ThemeRules.MODE_LAUNCHER
                mode = s.themeMode
                emit()
                if (switchedToLauncher) {
                    refresh()
                } else {
                    refreshIfNeeded()
                }
            }
        }
        scope.launch {
            loadFromCache()
            refreshIfNeeded()
        }
    }

    private fun observeLauncher() {
        val handler = Handler(Looper.getMainLooper())
        val obs = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                onChange(selfChange, null)
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scope.launch {
                    // Кэш устарел: провайдер сказал, что тема поменялась.
                    settings.clearLauncherTheme()
                    refresh()
                }
            }
        }
        observer = obs
        runCatching {
            context.contentResolver.registerContentObserver(
                LauncherThemeContract.ROOT_URI, true, obs
            )
            context.contentResolver.registerContentObserver(
                LauncherThemeContract.THEME_URI, true, obs
            )
        }
    }

    /** Мягкое обновление темы из лончера (например, при возврате в приложение в onResume). */
    fun refreshFromLauncherAsync() {
        if (mode != ThemeRules.MODE_LAUNCHER && mode.isNotEmpty()) return
        refreshJob?.cancel()
        refreshJob = scope.launch { refresh() }
    }

    private suspend fun loadFromCache() {
        val cached = MinisPalette.decode(settings.launcherTheme())
        if (cached != null) {
            launcherPalette = cached
            emit()
        }
    }

    private suspend fun refreshIfNeeded() {
        if (mode != ThemeRules.MODE_LAUNCHER && mode.isNotEmpty()) {
            emit()
            return
        }
        val now = System.currentTimeMillis()
        val cachedAt = settings.launcherThemeAt()
        val cachedNight = settings.launcherThemeNight()
        val night = if (systemDark) 1 else 0
        if (!ThemeRules.shouldRefresh(cachedAt, cachedNight, night, now) && launcherPalette != null) {
            emit()
            return
        }
        refresh()
    }

    /** Перечитать провайдер лончера (или убедиться, что его нет). */
    suspend fun refresh() {
        val fresh = reader.read()
        val now = System.currentTimeMillis()
        val night = if (systemDark) 1 else 0
        if (fresh != null) {
            launcherPalette = fresh
            settings.writeLauncherTheme(value = fresh.encode(), at = now, nightMask = night)
        } else {
            // Провайдера нет или он молчит: палитры нет, но время проверки пишем —
            // иначе тема будет опрашивать провайдер на каждый пересчёт.
            launcherPalette = null
            settings.markLauncherThemeChecked(now, night)
        }
        emit()
    }

    private fun emit() {
        _palette.value = ThemeRules.resolve(mode, launcherPalette, systemDark)
    }

    companion object {
        /** Configuration.UI_MODE_NIGHT_YES = 0x20. */
        fun isSystemDark(config: Configuration): Boolean =
            ThemeRules.nightMask(config.uiMode) == 1
    }
}
