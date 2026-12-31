package io.github.agaruppa.minisnews.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.TrackedTopic
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.launch

/**
 * Нижняя шторка создания или редактирования отслеживаемого новостного сюжета.
 * При переданном [sourceArticleId] ИИ автоматически подбирает короткое название и RU/EN запросы.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackTopicSheet(
    app: App,
    onDismiss: () -> Unit,
    onSaved: (TrackedTopic) -> Unit,
    sourceArticleId: Long? = null,
    editing: TrackedTopic? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf(editing?.title.orEmpty()) }
    var query by remember { mutableStateOf(editing?.query.orEmpty()) }
    var queryEn by remember { mutableStateOf(editing?.queryEn.orEmpty()) }
    var intervalHours by remember { mutableIntStateOf(editing?.checkIntervalHours ?: 24) }
    var durationDays by remember {
        mutableIntStateOf(
            when {
                editing == null -> 14
                editing.expiresAt == null -> 0
                else -> (((editing.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)) / 86_400_000L)
                    .toInt()
                    .let { rem -> if (rem <= 7) 7 else if (rem <= 14) 14 else 30 }
            }
        )
    }
    var proposing by remember { mutableStateOf(sourceArticleId != null && editing == null) }
    var saving by remember { mutableStateOf(false) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* результат не блокирует создание сюжета */ }

    LaunchedEffect(sourceArticleId, editing?.id) {
        val prefs = app.settings.current()
        if (editing == null) {
            intervalHours = prefs.trackCheckIntervalHours
            durationDays = prefs.trackDefaultDays
        }
        if (sourceArticleId != null && editing == null) {
            proposing = true
            val proposal = runCatching { app.topicTracker.proposeFromArticle(sourceArticleId) }.getOrNull()
            if (proposal != null) {
                if (title.isBlank()) title = proposal.title
                if (query.isBlank()) query = proposal.query
                if (queryEn.isBlank()) queryEn = proposal.queryEn.orEmpty()
            }
            proposing = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = Dimensions.CornerExtraLarge,
            topEnd = Dimensions.CornerExtraLarge,
        ),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = Dimensions.ScreenWide)
                .padding(bottom = Dimensions.ScreenWide),
        ) {
            Text(
                text = if (editing != null) "Настроить сюжет" else "Отслеживать сюжет",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(Dimensions.GapHalf))
            Text(
                text = "Сюжет появится в отдельной папке «Отслеживаемые» и не смешается с основной лентой.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            if (proposing) {
                Spacer(Modifier.height(Dimensions.CardPadding))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(Dimensions.Gap))
                    Text(
                        text = "Подбираем название и поисковый запрос…",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(Dimensions.CardPadding))
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Название темы") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.Gap))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Поисковый запрос") },
                placeholder = { Text("Ключевые слова новости") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.Gap))
            OutlinedTextField(
                value = queryEn,
                onValueChange = { queryEn = it },
                label = { Text("Запрос на английском (опционально)") },
                placeholder = { Text("Для мировых источников") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(Dimensions.CardPadding))
            Text(
                text = "Частота проверок",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimensions.GapHalf))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap)) {
                FilterChip(
                    selected = intervalHours == 24,
                    onClick = { intervalHours = 24 },
                    label = { Text("1 раз в день") },
                )
                FilterChip(
                    selected = intervalHours == 12,
                    onClick = { intervalHours = 12 },
                    label = { Text("2 раза в день") },
                )
            }

            Spacer(Modifier.height(Dimensions.Gap))
            Text(
                text = "Срок отслеживания",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimensions.GapHalf))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap)) {
                listOf(7 to "7 дн.", 14 to "14 дн.", 30 to "30 дн.", 0 to "Бессрочно").forEach { (d, label) ->
                    FilterChip(
                        selected = durationDays == d,
                        onClick = { durationDays = d },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(Modifier.height(Dimensions.SectionTop))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, enabled = !saving) {
                    Text("Отмена")
                }
                Spacer(Modifier.width(Dimensions.Gap))
                Button(
                    enabled = !saving && query.isNotBlank(),
                    onClick = {
                        saving = true
                        scope.launch {
                            val prefs = app.settings.current()
                            if (editing == null && prefs.trackNotifyEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (!granted) {
                                    notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            val saved = if (editing != null) {
                                val exp = if (durationDays > 0) System.currentTimeMillis() + durationDays * 86_400_000L else null
                                app.trackedTopics.updateTopicSettings(
                                    topicId = editing.id,
                                    title = title.ifBlank { query },
                                    query = query,
                                    queryEn = queryEn,
                                    checkIntervalHours = intervalHours,
                                    expiresAt = exp,
                                )
                                app.trackedTopics.byId(editing.id) ?: editing
                            } else {
                                app.topicTracker.createTopic(
                                    title = title.ifBlank { query },
                                    query = query,
                                    queryEn = queryEn,
                                    durationDays = durationDays,
                                    checkIntervalHours = intervalHours,
                                    sourceArticleId = sourceArticleId,
                                )
                            }
                            saving = false
                            onSaved(saved)
                        }
                    },
                ) {
                    Text(if (editing != null) "Сохранить" else "Начать")
                }
            }
        }
    }
}

/**
 * Шторка завершения отслеживания: предлагает сохранить живую «Хронику сюжета» на диск (.md)
 * перед удалением, чтобы собранная история фактов не потерялась случайно.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishTopicSheet(
    topic: TrackedTopic,
    onDismiss: () -> Unit,
    onSaveAndDelete: () -> Unit,
    onDeleteOnly: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = Dimensions.CornerExtraLarge,
            topEnd = Dimensions.CornerExtraLarge,
        ),
        containerColor = scheme.surfaceContainerLow,
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Dimensions.ScreenWide)
                .padding(bottom = Dimensions.ScreenWide),
        ) {
            Text(
                text = "Завершить отслеживание?",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(Dimensions.Gap))
            Text(
                text = "Сюжет «${topic.title}», его статьи и живая хроника будут удалены из папки «Отслеживаемые». Сохранить хронику в Markdown (.md) на диск перед удалением?",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimensions.SectionTop))
            Button(
                onClick = {
                    onDismiss()
                    onSaveAndDelete()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Сохранить хронику на диск и удалить")
            }
            Spacer(Modifier.height(Dimensions.Gap))
            Button(
                onClick = {
                    onDismiss()
                    onDeleteOnly()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.errorContainer,
                    contentColor = scheme.onErrorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Удалить без сохранения")
            }
            Spacer(Modifier.height(Dimensions.GapHalf))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Отмена")
            }
        }
    }
}
