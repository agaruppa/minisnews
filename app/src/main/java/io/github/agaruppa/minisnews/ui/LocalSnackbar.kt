package io.github.agaruppa.minisnews.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf

/**
 * Один снэкбар на всё приложение (этап 3): `SnackbarHost` живёт только в `AppNav.kt`,
 * экраны берут его состояние отсюда. Поэтому позиция, отступы и длительность показа
 * одинаковые на всех вкладках, а сообщения не накладываются друг на друга.
 *
 * Значение всегда предоставлено в `AppNav` — вне `AppNav` (тесты, превью) падать нельзя,
 * поэтому по умолчанию создаётся отдельное состояние.
 */
val LocalSnackbarHostState = compositionLocalOf { SnackbarHostState() }
