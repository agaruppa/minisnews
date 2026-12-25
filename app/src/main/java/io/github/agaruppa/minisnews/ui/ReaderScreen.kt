package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.TextRun

/**
 * Читалка (3.2): заголовок, канал, дата, текст статьи блоками (без WebView), картинки по месту.
 * Кнопки: звезда, поделиться, открыть в браузере, прочитано/непрочитано.
 * Перевод (этап 4): кнопка «Перевести» / «Перевести и очистить», состояния
 * «перевожу / ошибка / готово», переключатель «оригинал ↔ перевод».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(app: App, articleId: Long, onBack: () -> Unit) {
    val state = remember(articleId) {
        ReaderState(
            repo = app.feedRepository,
            settings = app.settings,
            fullTextService = app.fullTextService,
            translationEngine = app.translationEngine,
            scope = app.appScope,
            articleId = articleId,
        )
    }
    val ui by state.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(articleId) { state.load() }

    // Закрытие читалки (ТЗ §4.4): незавершённый перевод отменяем — запрос не висит
    // в фоне и дневной лимит символов не списывается.
    DisposableEffect(state) {
        onDispose { state.cancelTranslate() }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun share() {
        val text = ui.url ?: ui.title ?: return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, ui.title ?: "")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = ui.feedTitle?.takeIf { it.isNotBlank() } ?: "Статья",
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(onClick = { state.toggleStar() }) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = "Звезда",
                            tint = if (ui.isStarred) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { share() }, enabled = !ui.url.isNullOrBlank()) {
                        Icon(Icons.Default.Share, contentDescription = "Поделиться")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Ещё")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Открыть в браузере") },
                                enabled = !ui.url.isNullOrBlank(),
                                onClick = {
                                    menu = false
                                    ui.url?.let { openUrl(it) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (ui.isRead) "Отметить непрочитанной" else "Отметить прочитанной") },
                                onClick = {
                                    menu = false
                                    state.toggleRead()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                ui.loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                !ui.found -> Text(
                    text = "Статья не найдена",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item(key = "header") {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                text = (if (ui.showTranslation) ui.translatedTitle else null)
                                    ?.takeIf { it.isNotBlank() }
                                    ?: ui.title?.takeIf { it.isNotBlank() }
                                    ?: "(без заголовка)",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = buildString {
                                    ui.feedTitle?.takeIf { it.isNotBlank() }?.let { append(it).append(" · ") }
                                    if (ui.publishedAt > 0) append(fullDateLabel(ui.publishedAt))
                                    ui.author?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            HorizontalDivider()
                        }
                    }
                    item(key = "translate") {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            when {
                                ui.translating -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = "  Перевожу…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                ui.hasTranslation -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { state.toggleTranslation() }) {
                                        Text(if (ui.showTranslation) "Показать оригинал" else "Показать перевод")
                                    }
                                    Spacer(Modifier.size(8.dp))
                                    TextButton(onClick = { state.translate(force = true) }) {
                                        Text("Перевести заново")
                                    }
                                }

                                else -> OutlinedButton(onClick = { state.translate() }) {
                                    Text(if (ui.cleanArticles) "Перевести и очистить" else "Перевести")
                                }
                            }
                            ui.translateError?.let { message ->
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Перевод не удался: $message",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                if (!ui.translating) {
                                    TextButton(onClick = { state.translate() }) { Text("Повторить") }
                                }
                            }
                            if (ui.translateError == null) {
                                ui.translateNotice?.let { notice ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    if (ui.canLoadFullText || ui.loadingFullText || ui.fullTextError != null) {
                        item(key = "fulltext") {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                                if (ui.loadingFullText) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "  Загружаю полный текст…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else if (ui.canLoadFullText) {
                                    OutlinedButton(onClick = { state.loadFullText() }) {
                                        Text("Загрузить полный текст")
                                    }
                                }
                                ui.fullTextError?.let { message ->
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "Не удалось загрузить: $message",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                    if (ui.canLoadFullText) {
                                        TextButton(onClick = { state.loadFullText() }) {
                                            Text("Повторить")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val blocks = if (ui.showTranslation && ui.translatedBlocks.isNotEmpty()) {
                        ui.translatedBlocks
                    } else {
                        ui.blocks
                    }
                    items(count = blocks.size, key = { "b$it" }) { index ->
                        BlockView(block = blocks[index], onLink = { openUrl(it) })
                    }
                    if (blocks.isEmpty()) {
                        item(key = "empty") {
                            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(
                                    text = ui.plainFallback?.takeIf { it.isNotBlank() }
                                        ?: "В ленте нет текста этой статьи — откройте оригинал в браузере.",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (!ui.url.isNullOrBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = "Открыть в браузере",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { openUrl(ui.url!!) },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(32.dp)) }
                }
            }
        }
    }
}

@Composable
private fun BlockView(block: ArticleBlock, onLink: (String) -> Unit) {
    when (block) {
        is ArticleBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
            }
            RunsText(
                runs = block.runs,
                style = style.copy(fontWeight = FontWeight.Bold),
                onLink = onLink,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            )
        }

        is ArticleBlock.Paragraph -> RunsText(
            runs = block.runs,
            style = MaterialTheme.typography.bodyLarge,
            onLink = onLink,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )

        is ArticleBlock.Quote -> RunsText(
            runs = block.runs,
            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
            onLink = onLink,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 28.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        )

        is ArticleBlock.ListItem -> Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 3.dp, bottom = 3.dp),
        ) {
            Text(
                text = if (block.ordered) "${block.number ?: 1}." else "•",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(end = 8.dp),
            )
            RunsText(
                runs = block.runs,
                style = MaterialTheme.typography.bodyLarge,
                onLink = onLink,
                modifier = Modifier.weight(1f),
            )
        }

        is ArticleBlock.Image -> AsyncImage(
            model = block.url,
            contentDescription = block.alt,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/**
 * Текст с оформлением: жирный, курсив, ссылки (тап открывает ссылку в браузере).
 * ClickableText устарел в пользу LinkAnnotation, но работает и не требует
 * экспериментальных API — читалке этого достаточно.
 */
@Suppress("DEPRECATION")
@Composable
private fun RunsText(
    runs: List<TextRun>,
    style: TextStyle,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val text: AnnotatedString = remember(runs, linkColor) {
        buildAnnotatedString {
            for (run in runs) {
                val isLink = run.linkUrl != null
                if (isLink) pushStringAnnotation(tag = "URL", annotation = run.linkUrl!!)
                pushStyle(
                    SpanStyle(
                        fontWeight = if (run.bold) FontWeight.Bold else null,
                        fontStyle = if (run.italic) FontStyle.Italic else null,
                        color = if (isLink) linkColor else Color.Unspecified,
                        textDecoration = if (isLink) TextDecoration.Underline else null,
                    )
                )
                append(run.text)
                pop()
                if (isLink) pop()
            }
        }
    }
    ClickableText(
        text = text,
        style = style,
        modifier = modifier,
        onClick = { offset ->
            text.getStringAnnotations(tag = "URL", start = offset, end = offset)
                .firstOrNull()
                ?.let { onLink(it.item) }
        },
    )
}
