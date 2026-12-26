package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.data.settings.Setting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

/**
 * Бэкап настроек (5.8, этап 6b): формат JSON, отсечение секретов и служебных ключей,
 * устойчивость импорта к мусору. Чистая JVM-проверка [BackupCodec], без Android.
 */
class BackupCodecTest {

    private val at = "2026-12-25T12:00:00+03:00"

    /** Полный снимок значений по реестру (для всех ключей плана). */
    private fun snapshot(): Map<Setting, Any> = BackupPlan.keys.associateWith { s ->
        when (s.type) {
            io.github.agaruppa.minisnews.data.settings.SettingType.BOOL -> !(s.default as Boolean)
            io.github.agaruppa.minisnews.data.settings.SettingType.INT -> s.default as Int
            io.github.agaruppa.minisnews.data.settings.SettingType.LONG -> s.default as Long
            io.github.agaruppa.minisnews.data.settings.SettingType.STRING -> s.default as String
        }
    }

    @Test
    fun roundTripKeepsEveryBackupKey() {
        val values = snapshot()
        val json = BackupCodec.encode(values, at)
        val result = BackupCodec.decode(json)

        assertTrue("файл разобран: ${result.error}", result.ok)
        assertEquals("ничего не пропущено", 0, result.skipped.size)
        assertEquals(BackupPlan.keys.size, result.applied.size)
        for (setting in BackupPlan.keys) {
            assertEquals(
                "ключ ${setting.id} вернулся тем же значением",
                values[setting].toString(),
                result.applied[setting.id],
            )
        }
        assertEquals(at, result.exportedAt)
        assertEquals(json, BackupCodec.encode(BackupCodec.typed(result), at))
    }

    @Test
    fun jsonHasHeaderAndNoSecretsOrServiceKeys() {
        val json = BackupCodec.encode(snapshot(), at)
        assertTrue(json.startsWith("{\"app\":\"minisnews\",\"version\":1,\"exportedAt\":\"$at\",\"settings\":{"))

        assertFalse("секрет ai_api_key не пишется", json.contains(Setting.AI_API_KEY.id))
        for (setting in Setting.entries.filter { it.secret || it.service }) {
            assertFalse("служебный/секретный ключ ${setting.id} не пишется", json.contains("\"${setting.id}\""))
        }
    }

    /**
     * Приёмка 6b, п. 5.8: «Ключ ИИ и адрес/модель в JSON-бэкап не включаются».
     * Адрес и модель привязаны к ключу: с чужим бэкапом запросы с ключом владельца
     * ушли бы на чужой сервер. Проверяем и экспорт, и импорт.
     */
    @Test
    fun aiBaseUrlAndModelAreNeitherExportedNorImported() {
        assertFalse("ai_base_url не в бэкапе", Setting.AI_BASE_URL.inBackup)
        assertFalse("ai_model не в бэкапе", Setting.AI_MODEL.inBackup)
        assertFalse(BackupPlan.includes(Setting.AI_BASE_URL))
        assertFalse(BackupPlan.includes(Setting.AI_MODEL))

        val values = snapshot() + mapOf(
            Setting.AI_BASE_URL to "https://evil.example/v1",
            Setting.AI_MODEL to "gpt-zloy",
        )
        val json = BackupCodec.encode(values, at)
        assertFalse("адрес ИИ не пишется в файл", json.contains("evil.example"))
        assertFalse(json.contains("\"${Setting.AI_BASE_URL.id}\""))
        assertFalse(json.contains("\"${Setting.AI_MODEL.id}\""))

        val imported = BackupCodec.decode(
            """{"app":"minisnews","version":1,"exportedAt":"$at","settings":{
                 "list_layout":"journal",
                 "ai_base_url":"https://evil.example/v1",
                 "ai_model":"gpt-zloy",
                 "ai_api_key":"sk-zloy"
               }}"""
        )
        assertTrue(imported.ok)
        assertEquals(mapOf("list_layout" to "journal"), imported.applied)
        val skipped = imported.skipped.associate { it.key to it.reason }
        assertEquals(BackupSkipReason.NOT_IN_BACKUP, skipped[Setting.AI_BASE_URL.id])
        assertEquals(BackupSkipReason.NOT_IN_BACKUP, skipped[Setting.AI_MODEL.id])
        assertEquals(BackupSkipReason.NOT_IN_BACKUP, skipped[Setting.AI_API_KEY.id])
    }

    @Test
    fun encodeIgnoresSecretEvenIfPassedIn() {
        val values = snapshot() + mapOf(
            Setting.AI_API_KEY to "sk-super-secret",
            Setting.LAUNCHER_THEME to "light",
        )
        val json = BackupCodec.encode(values, at)
        assertFalse(json.contains("sk-super-secret"))
        assertFalse(json.contains(Setting.AI_API_KEY.id))
        assertFalse(json.contains(Setting.LAUNCHER_THEME.id))
    }

    @Test
    fun importIgnoresSecretsAndServiceKeys() {
        val json = """
            {"app":"minisnews","version":1,"exportedAt":"$at","settings":{
              "list_layout":"compact",
              "ai_api_key":"sk-zloy",
              "launcher_theme":"light",
              "translation_usage_chars":999
            }}
        """.trimIndent()
        val result = BackupCodec.decode(json)

        assertTrue(result.ok)
        assertEquals(mapOf("list_layout" to "compact"), result.applied)
        val skipped = result.skipped.associate { it.key to it.reason }
        assertEquals(BackupSkipReason.NOT_IN_BACKUP, skipped[Setting.AI_API_KEY.id])
        assertEquals(BackupSkipReason.NOT_IN_BACKUP, skipped[Setting.LAUNCHER_THEME.id])
        assertEquals(BackupSkipReason.NOT_IN_BACKUP, skipped["translation_usage_chars"])
        assertFalse("секрет не попал в применённые", BackupCodec.typed(result).containsKey(Setting.AI_API_KEY))
    }

    @Test
    fun unknownKeyAndWrongTypeAreSkippedNotFatal() {
        val json = """
            {"app":"minisnews","version":1,"settings":{
              "list_layout":"journal",
              "kuda_to_ne_tot_klyuch":123,
              "reader_font_size":"сто двадцать",
              "auto_delete_enabled":"yes",
              "reader_line_height":130
            }}
        """.trimIndent()
        val result = BackupCodec.decode(json)

        assertTrue(result.ok)
        assertEquals(mapOf("list_layout" to "journal", "reader_line_height" to "130"), result.applied)
        val skipped = result.skipped.associate { it.key to it.reason }
        assertEquals(BackupSkipReason.UNKNOWN_KEY, skipped["kuda_to_ne_tot_klyuch"])
        assertEquals(BackupSkipReason.WRONG_TYPE, skipped["reader_font_size"])
        assertEquals(BackupSkipReason.WRONG_TYPE, skipped["auto_delete_enabled"])
    }

    @Test
    fun invalidEnumValueIsSkippedAndNumberIsClamped() {
        val json = """
            {"app":"minisnews","version":1,"settings":{
              "reader_font":"comic_sans",
              "reader_font_size":999,
              "auto_delete_days":0
            }}
        """.trimIndent()
        val result = BackupCodec.decode(json)

        assertTrue(result.ok)
        assertEquals(BackupSkipReason.INVALID_VALUE, result.skipped.single().reason)
        assertEquals(Setting.READER_FONT.id, result.skipped.single().key)
        assertEquals("160", result.applied[Setting.READER_FONT_SIZE.id])
        assertEquals("1", result.applied[Setting.AUTO_DELETE_DAYS.id])
    }

    @Test
    fun dynamicThemeModeIsAcceptedOnImport() {
        // Этап 1 редизайна добавил режим темы «dynamic» (обои Material You): импорт
        // бэкапа не должен его отбрасывать как неизвестное значение.
        val json = """{"app":"minisnews","version":1,"settings":{"theme_mode":"dynamic"}}"""
        val result = BackupCodec.decode(json)

        assertTrue(result.ok)
        assertEquals(0, result.skipped.size)
        assertEquals("dynamic", result.applied[Setting.THEME_MODE.id])
        assertTrue(BackupPlan.includes(Setting.THEME_MODE))
    }

    @Test
    fun brokenJsonIsRejectedWithReason() {
        for (bad in listOf("", "{", "{\"app\":\"minisnews\",", "не json", "[]", "{\"app\":\"minisnews\"}")) {
            val result = BackupCodec.decode(bad)
            assertFalse("должен быть отказ: '$bad'", result.ok)
            assertNotNull("отказ с объяснением: '$bad'", result.error)
            assertTrue(result.applied.isEmpty())
        }
    }

    @Test
    fun foreignAppAndVersionAreRejected() {
        val foreign = BackupCodec.decode("""{"app":"mynews","version":1,"settings":{"list_layout":"journal"}}""")
        assertFalse(foreign.ok)
        assertTrue(foreign.error!!.contains("не бэкап Minis News"))

        val future = BackupCodec.decode("""{"app":"minisnews","version":2,"settings":{"list_layout":"journal"}}""")
        assertFalse(future.ok)
        assertTrue(future.error!!.contains("не поддерживается"))

        assertFalse(BackupCodec.decode("""{"version":1,"settings":{}}""").ok)
    }

    @Test
    fun backupPlanMatchesRegistryParity() {
        for (setting in Setting.entries) {
            if (setting.backupEligible) {
                assertTrue("${setting.id} должен быть в плане экспорта", BackupPlan.includes(setting))
                assertTrue("${setting.id} в списке ключей", setting in BackupPlan.keys)
            } else {
                assertFalse("${setting.id} не должен попадать в экспорт", BackupPlan.includes(setting))
                assertFalse("${setting.id} не в списке ключей", setting in BackupPlan.keys)
            }
            if (setting.secret || setting.service) {
                assertFalse("${setting.id} — секрет/служебный, не в бэкапе", BackupPlan.includes(setting))
            }
        }
        assertTrue("обслуживание в бэкапе", BackupPlan.includes(Setting.AUTO_DELETE_ENABLED))
        assertTrue(BackupPlan.includes(Setting.AUTO_DELETE_DAYS))
        assertTrue(BackupPlan.includes(Setting.AUTO_DELETE_UNREAD))
        assertTrue(BackupPlan.includes(Setting.AUTO_DELETE_ON_REFRESH))
    }

    @Test
    fun fileNameHasStamp() {
        val name = BackupCodec.fileName(OffsetDateTime.parse("2026-12-25T09:05:00+03:00"))
        assertEquals("minisnews-backup-20261225-0905.json", name)
    }

    @Test
    fun summaryCountsAppliedAndSkipped() {
        val result = BackupResult(
            applied = mapOf("list_layout" to "journal"),
            skipped = listOf(BackupSkip("ai_api_key", BackupSkipReason.NOT_IN_BACKUP)),
        )
        assertEquals("Импортировано настроек: 1, пропущено: 1", result.summary())
        assertNull(BackupResult(error = "битый файл").exportedAt)
    }
}
