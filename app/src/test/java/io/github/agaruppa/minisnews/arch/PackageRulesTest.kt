package io.github.agaruppa.minisnews.arch

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Границы пакетов (правило — MinisNews-Project.md, §6.5 «Границы пакетов»).
 *
 * Gradle-модуль один, поэтому границы держит не компилятор, а этот тест: любой новый
 * импорт «вверх по слоям» (экран → Room-сущность, parse → data, ai → data) краснеет
 * в `sh tools/test.sh`.
 */
class PackageRulesTest {

    private val base = "io.github.agaruppa.minisnews"

    /** Корень main-исходников: рабочий каталог юнит-теста — каталог модуля `app/`. */
    private val srcRoot: File = listOf(File("src/main/java"), File("app/src/main/java"))
        .map { File(it, base.replace('.', '/')) }
        .firstOrNull { it.isDirectory }
        ?: error("не найден src/main/java (user.dir=${File("").absolutePath})")

    /** Что кому можно импортировать (ключ — пакет файла, значение — разрешённые пакеты-цели). */
    private val allow: Map<String, Set<String>> = mapOf(
        "ui" to setOf("ui", "ui.theme", "App", "ai", "data", "data.db", "net", "parse", "refresh", "theme"),
        "ui.theme" to setOf("ui.theme", "theme"),
        "data" to setOf("data", "data.db", "net", "parse"),
        "data.db" to setOf("data.db"),
        // Шаг 4 плана A+: сузить до setOf("ai", "parse") — пока движок знает репозитории.
        "ai" to setOf("ai", "parse", "data"),
        // Шаг 3 плана A+: сузить до setOf("parse") — пока Opml знает Room-сущности.
        "parse" to setOf("parse", "data.db"),
        "net" to setOf("net", "parse"),
        "theme" to setOf("theme", "data"),
        "refresh" to setOf("refresh", "App", "data", "data.db", "net", "parse"),
        "App" to setOf("App", "ai", "data", "data.db", "net", "parse", "refresh", "theme"),
    )

    /** Точечные исключения: полный FQCN импорта, разрешённый из пакета. */
    private val allowExact: Map<String, Set<String>> = mapOf(
        "parse" to setOf("$base.net.FeedCharsets"),
    )

    /** Замороженный список `ui → data.db`: 4 типа-проекции и 6 файлов, больше — красный тест. */
    private val frozenUiDbTypes = setOf("ArticleCard", "FeedEntity", "FolderEntity", "FeedUnread")
    private val frozenUiDbFiles = setOf(
        "ui/Common.kt",
        "ui/JournalScreen.kt",
        "ui/JournalState.kt",
        "ui/SearchScreen.kt",
        "ui/SubscriptionsScreen.kt",
        "ui/SubscriptionsState.kt",
    )

    private data class Src(val pkg: String, val path: String, val imports: List<String>)

    private fun sources(): List<Src> = srcRoot.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .map { f ->
            val text = f.readText()
            val pkg = Regex("(?m)^package\\s+(\\S+)").find(text)?.groupValues?.get(1).orEmpty()
            val imports = Regex("(?m)^import\\s+([\\w.]+)").findAll(text)
                .map { it.groupValues[1] }
                .filter { it.startsWith("$base.") }
                .toList()
            Src(unit(pkg), f.relativeTo(srcRoot).path, imports)
        }
        .toList()

    /** Пакет верхнего уровня: `…data.db` → `data.db`, `…App` → `App`, `…ui.theme` → `ui.theme`. */
    private fun unit(pkgOrFqcn: String): String {
        val rest = pkgOrFqcn.removePrefix(base).trimStart('.')
        val parts = rest.split('.')
        return when {
            rest.isEmpty() || parts[0] == "App" -> "App"
            parts.size > 1 && parts[0] == "data" && parts[1] == "db" -> "data.db"
            parts.size > 1 && parts[0] == "ui" && parts[1] == "theme" -> "ui.theme"
            else -> parts[0]
        }
    }

    @Test
    fun packageBoundaries() {
        val violations = ArrayList<String>()
        for (src in sources()) {
            val allowed = allow[src.pkg] ?: error("пакет '${src.pkg}' не описан в allow-list (${src.path})")
            for (imp in src.imports) {
                if (imp in allowExact[src.pkg].orEmpty()) continue
                val target = unit(imp)
                if (target == src.pkg) continue
                if (target !in allowed) violations += "${src.path}: ${src.pkg} -> $imp"
            }
        }
        assertTrue("нарушены границы пакетов:\n" + violations.joinToString("\n"), violations.isEmpty())

        // ui -> data.db заморожен: только перечисленные типы и только в перечисленных файлах.
        val uiDb = sources().filter { it.pkg == "ui" }
            .flatMap { s -> s.imports.filter { it.startsWith("$base.data.db.") }.map { s.path to it.removePrefix("$base.data.db.") } }
        val extra = uiDb.filter { (path, type) -> path !in frozenUiDbFiles || type !in frozenUiDbTypes }
        assertTrue(
            "ui -> data.db вырос за замороженный список:\n" + extra.joinToString("\n") { "${it.first}: ${it.second}" },
            extra.isEmpty(),
        )
    }

    @Test
    fun noPackageCycles() {
        // App — composition root: ему можно всё, из графа циклов он исключён.
        val graph = HashMap<String, MutableSet<String>>()
        for (src in sources()) {
            if (src.pkg == "App") continue
            for (imp in src.imports) {
                val target = unit(imp)
                if (target == "App" || target == src.pkg) continue
                graph.getOrPut(src.pkg) { HashSet() } += target
            }
        }
        val state = HashMap<String, Int>() // 1 — в обходе, 2 — проверен
        val cycles = ArrayList<String>()

        fun dfs(node: String, trail: List<String>) {
            if (state[node] == 1) {
                cycles += (trail.dropWhile { it != node } + node).joinToString(" -> ")
                return
            }
            if (state[node] == 2) return
            state[node] = 1
            for (next in graph[node].orEmpty()) dfs(next, trail + node)
            state[node] = 2
        }
        for (node in graph.keys.toList()) dfs(node, emptyList())
        assertTrue("циклы между пакетами:\n" + cycles.joinToString("\n"), cycles.isEmpty())
    }
}
