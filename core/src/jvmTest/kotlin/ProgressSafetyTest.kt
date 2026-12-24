import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import ua.syt0r.kanji.core.app_data.AppDataRepository
import ua.syt0r.kanji.core.backup.BackupInfo
import ua.syt0r.kanji.core.backup.BackupRestoreObservable
import ua.syt0r.kanji.core.backup.DefaultBackupManager
import ua.syt0r.kanji.core.backup.JvmBackupArchiveHandler
import ua.syt0r.kanji.core.file.PlatformFile
import ua.syt0r.kanji.core.logger.LoggerConfiguration
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.time.DefaultTimeUtils
import ua.syt0r.kanji.core.user_data.JvmUserDataDatabasePlatformHandler
import ua.syt0r.kanji.core.user_data.database.DefaultMigrationObservable
import ua.syt0r.kanji.core.user_data.database.DefaultUserDataDatabaseManager
import ua.syt0r.kanji.core.user_data.database.migration.UserDataDatabaseMigrationProvider
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightFsrsCardRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightLetterPracticeRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.database.use_case.DefaultUpdateLocalDataTimestampUseCase
import ua.syt0r.kanji.core.user_data.preferences.DataStorePreferencesManager
import ua.syt0r.kanji.core.user_data.preferences.DefaultPreferencesBackupManager
import ua.syt0r.kanji.core.user_data.preferences.DefaultUserPreferencesMigrationManager
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * La progression survit à une mise à jour et à une sauvegarde. Les vrais fichiers sont utilisés :
 * base de données, réglages et archive.
 */
class ProgressSafetyTest {

    /** L'app installée sur un appareil, avec ses fichiers dans [directory]. */
    private class Device(directory: File, scope: CoroutineScope) {
        val databaseFile = File(directory, "user_data.sqlite")
        private val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(directory, "user.preferences_pb")
        }
        private val preferencesManager = DataStorePreferencesManager(
            dataStore = dataStore,
            timeUtils = DefaultTimeUtils,
            migrationManager = DefaultUserPreferencesMigrationManager(dataStore),
            coroutineScope = scope
        )
        val preferences = preferencesManager.appPreferences

        // Le dictionnaire ne sert qu'aux bases antérieures à la version 11
        private val noDictionary = Proxy.newProxyInstance(
            javaClass.classLoader, arrayOf(AppDataRepository::class.java)
        ) { _, method, _ -> error("Unexpected call to ${method.name}") } as AppDataRepository

        val database by lazy {
            DefaultUserDataDatabaseManager(
                databasePlatformHandler = JvmUserDataDatabasePlatformHandler(
                    migrationProvider = UserDataDatabaseMigrationProvider(
                        dataStore, noDictionary, DefaultMigrationObservable()
                    ),
                    databaseFile = databaseFile
                ),
                updateLocalDataTimestampUseCase =
                    DefaultUpdateLocalDataTimestampUseCase(preferences, DefaultTimeUtils)
            )
        }
        val backup by lazy {
            DefaultBackupManager(
                userDataDatabaseManager = database,
                preferencesBackupManager = DefaultPreferencesBackupManager(
                    preferencesManager, preferencesManager, DefaultTimeUtils
                ),
                archiveHandler = JvmBackupArchiveHandler(),
                restoreCompletionNotifier = BackupRestoreObservable()
            )
        }

        /** Ouvre la base, ce qui la met à jour si besoin. */
        suspend fun open() = SqlDelightReviewHistoryRepository(database).getAllReviews()

        fun <T> sql(block: Connection.() -> T): T =
            DriverManager.getConnection("jdbc:sqlite:$databaseFile").use(block)

        fun rows(query: String): List<List<Any?>> = sql { rows(query) }
    }

    private class Setup(val directory: File, private val scope: CoroutineScope) {
        val archive = File(directory, "backup.zip")

        fun device(name: String) = Device(File(directory, name).apply { mkdirs() }, scope)

        fun originalApp(name: String) = device(name).apply {
            val script = ProgressSafetyTest::class.java.getResource("/user_data_v12.sql")!!.readText()
            sql { createStatement().executeUpdate(script) }
        }
    }

    private fun test(block: suspend Setup.() -> Unit) {
        val directory = kotlin.io.path.createTempDirectory("progress").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        startKoin { modules(module { single { LoggerConfiguration(false) } }) }
        try {
            runBlocking { withTimeout(30.seconds) { Setup(directory, scope).block() } }
        } finally {
            scope.cancel()
            stopKoin()
            directory.deleteRecursively()
        }
    }

    /** Ce qui ne doit jamais changer. L'état de mémoire d'une carte, lui, peut être recalculé. */
    private fun Device.progress() = listOf(
        "letter_deck", "letter_deck_entry", "vocab_deck", "vocab_deck_entry",
        "review_history", "text_analysis"
    ).associateWith { rows("SELECT * FROM $it ORDER BY 1, 2") } +
            ("due dates" to rows(
                "SELECT key, practice_type, status, last_review, interval FROM fsrs_card ORDER BY 1, 2"
            ))

    @Test
    fun upgradeKeepsTheProgress() = test {
        val device = originalApp("phone")
        val before = device.progress()
        assertTrue(before.values.all { it.isNotEmpty() })

        device.open()

        assertEquals(before, device.progress())
        // Les compteurs et la mémoire viennent de l'historique, une valeur négative serait un oubli
        assertEquals(
            listOf(
                listOf("1", 1, 0), listOf("あ", 3, 0), listOf("日", 2, 1), listOf("本", 1, 0)
            ),
            device.rows("SELECT key, repeats, lapses FROM fsrs_card ORDER BY key")
        )
        assertEquals(
            emptyList(),
            device.rows("SELECT key FROM fsrs_card WHERE stability <= 0 OR short_stability <= 0")
        )
    }

    /** Une colonne ajoutée à la base neuve mais oubliée dans une migration ferait planter l'app. */
    @Test
    fun upgradedDatabaseHasTheTablesOfANewOne() = test {
        fun Device.columns() = rows(
            "SELECT m.name, c.name, c.type, c.\"notnull\", c.dflt_value, c.pk " +
                    "FROM sqlite_master m JOIN pragma_table_info(m.name) c " +
                    "WHERE m.type = 'table' ORDER BY 1, 2"
        )

        val new = device("new").apply { open() }
        val upgraded = originalApp("old").apply { open() }
        assertEquals(new.columns(), upgraded.columns())
        assertEquals(new.rows("PRAGMA user_version"), upgraded.rows("PRAGMA user_version"))
    }

    @Test
    fun backupMovesTheProgressToAnotherDevice() = test {
        val phone = originalApp("phone").apply { open() }
        phone.preferences.fsrsLearningSteps.set("2m 15m")
        SqlDelightFsrsCardRepository(phone.database)
            .reset(listOf(SrsCardKey("日", 0)), DefaultTimeUtils.now())
        phone.backup.backupTo(PlatformFile(archive))

        val newPhone = device("new phone")
        SqlDelightLetterPracticeRepository(newPhone.database).createDeck("replaced", listOf("一"))
        newPhone.backup.restoreFrom(PlatformFile(archive))

        assertEquals(phone.progress(), newPhone.progress())
        val memory = "SELECT * FROM fsrs_card ORDER BY 1, 2"
        assertEquals(phone.rows(memory), newPhone.rows(memory))
        val resets = "SELECT * FROM fsrs_card_reset"
        assertEquals(1, newPhone.rows(resets).size)
        assertEquals(phone.rows(resets), newPhone.rows(resets))
        assertEquals("2m 15m", newPhone.preferences.fsrsLearningSteps.get())
        // La base restaurée est bien celle que l'app utilise
        assertEquals(6, newPhone.open().size)
    }

    @Test
    fun backupOfTheOriginalAppIsUpgraded() = test {
        val original = originalApp("original")
        val before = original.progress()
        JvmBackupArchiveHandler().writeBackupZip(
            backupInfo = BackupInfo(12, 0, "database.sqlite"),
            preferences = JsonObject(emptyMap()),
            database = PlatformFile(original.databaseFile),
            output = PlatformFile(archive)
        )

        val phone = device("phone").apply { open() }
        phone.backup.restoreFrom(PlatformFile(archive))
        assertEquals(6, phone.open().size)
        assertEquals(before, phone.progress())
    }

    /** Fichier mal copié, stockage retiré : la progression en place vaut mieux que rien. */
    @Test
    fun unreadableBackupChangesNothing() = test {
        val phone = originalApp("phone").apply { open() }
        phone.preferences.fsrsLearningSteps.set("2m 15m")
        phone.backup.backupTo(PlatformFile(archive))
        val bytes = archive.readBytes()

        phone.preferences.fsrsLearningSteps.set("1m 10m")
        SqlDelightLetterPracticeRepository(phone.database).createDeck("later", listOf("一"))
        val before = phone.progress()
        val memory = phone.rows("SELECT * FROM fsrs_card ORDER BY 1, 2")

        val cut = bytes.copyOf(bytes.size / 2)
        val altered = bytes.copyOf().also { it[bytes.size / 2] = (it[bytes.size / 2] + 1).toByte() }
        listOf(cut, altered).forEach {
            archive.writeBytes(it)
            assertFails { phone.backup.restoreFrom(PlatformFile(archive)) }
            assertEquals(6, phone.open().size)
            assertEquals(before, phone.progress())
            assertEquals(memory, phone.rows("SELECT * FROM fsrs_card ORDER BY 1, 2"))
            assertEquals("1m 10m", phone.preferences.fsrsLearningSteps.get())
        }
    }

    /** Une sauvegarde se partage, elle ne doit pas donner accès au compte. */
    @Test
    fun backupHasNoAccountTokens() = test {
        val phone = originalApp("phone").apply { open() }
        phone.preferences.refreshToken.set("secret-refresh")
        phone.preferences.idToken.set("secret-id")
        phone.backup.backupTo(PlatformFile(archive))
        ZipFile(archive).use { zip ->
            zip.entries().asSequence().forEach { entry ->
                val content = zip.getInputStream(entry).readBytes().decodeToString()
                assertFalse("secret-" in content, entry.name)
            }
        }
    }

}

private fun Connection.rows(query: String): List<List<Any?>> =
    createStatement().executeQuery(query).use { result ->
        buildList {
            while (result.next()) {
                add(List(result.metaData.columnCount) { result.getObject(it + 1) })
            }
        }
    }
