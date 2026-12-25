import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import ua.syt0r.kanji.core.logger.LoggerConfiguration
import ua.syt0r.kanji.core.srs.DailyLimitConfiguration
import ua.syt0r.kanji.core.srs.DefaultDailyLimitManager
import ua.syt0r.kanji.core.srs.DefaultLetterSrsManager
import ua.syt0r.kanji.core.srs.DefaultSrsCardRepository
import ua.syt0r.kanji.core.srs.DefaultSrsScheduler
import ua.syt0r.kanji.core.srs.LetterPracticeType
import ua.syt0r.kanji.core.srs.PracticeLimit
import ua.syt0r.kanji.core.srs.SrsCard
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.SrsCardRepository
import ua.syt0r.kanji.core.srs.SrsManagerDependencies
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurve
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.srs.use_case.ApplyFsrsParametersUseCase
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract
import ua.syt0r.kanji.core.user_data.database.UserDatabaseInfo
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightFsrsCardRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightLetterPracticeRepository
import ua.syt0r.kanji.core.user_data.database.sqldelight.SqlDelightReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.db.UserDataDatabase
import ua.syt0r.kanji.core.user_data.preferences.DataStorePreferencesManager
import ua.syt0r.kanji.core.user_data.preferences.DefaultPreferencesBackupManager
import ua.syt0r.kanji.core.user_data.preferences.UserPreferencesMigrationManager
import ua.syt0r.kanji.core.user_data.db.UserDataQueries
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.BasePracticeQueue
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.PracticeAnswer
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.PracticeAnswers
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.PracticeQueueItem
import ua.syt0r.kanji.presentation.screen.main.screen.practice_common.PracticeSummaryItem
import java.io.File
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Les révisions, sur une vraie base de données et de vrais réglages dans un dossier temporaire. */
class StudyDataTest {

    private class Clock : TimeUtils {
        var offset: Duration = Duration.ZERO
        override fun now(): Instant = kotlin.time.Clock.System.now() + offset
        override fun getCurrentTime() = now().toLocalDateTime(TimeZone.currentSystemDefault())
        override fun getCurrentDate() = getCurrentTime().date
    }

    private class Database(file: File) : UserDataDatabaseContract.Manager {
        private val driver = JdbcSqliteDriver("jdbc:sqlite:${file.path}")
        private val database = UserDataDatabase(driver).also { UserDataDatabase.Schema.create(driver) }
        override val databaseChangeEvents = MutableSharedFlow<Unit>()

        override suspend fun <T> readTransaction(block: UserDataQueries.() -> T): T =
            database.userDataQueries.run { transactionWithResult { block() } }

        override suspend fun <T> writeTransaction(block: UserDataQueries.() -> T): T =
            readTransaction(block)

        override suspend fun withDisconnectedDatabase(scope: suspend (info: UserDatabaseInfo) -> Unit) =
            error("unused")

        override suspend fun replaceDatabase(byteReadChannel: ByteReadChannel) = error("unused")

        fun execute(sql: String) = driver.execute(null, sql, 0)

        fun close() = driver.close()
    }

    private object NoRwkv : RwkvService {
        override val status = MutableStateFlow<RwkvStatus>(RwkvStatus.Idle)
        override val changes = emptyFlow<Unit>()
        override suspend fun recall(keys: Collection<SrsCardKey>, now: Instant) = null
        override suspend fun curvesAfterAnswer(key: SrsCardKey, deckId: Long?, now: Instant) = null
        override suspend fun currentCurves(keys: Collection<SrsCardKey>): Map<SrsCardKey, RwkvCurve>? = null
        override fun rebuild() = Unit
    }

    private class Setup(directory: File, val scope: CoroutineScope) {
        val clock = Clock()
        val database = Database(File(directory, "user_data.sqlite"))
        val preferencesManager = DataStorePreferencesManager(
            dataStore = PreferenceDataStoreFactory.create(scope = scope) {
                File(directory, "test.preferences_pb")
            },
            migrationManager = object : UserPreferencesMigrationManager {
                override suspend fun migrate() = Unit
            }
        )
        val preferences = preferencesManager.appPreferences
        val backup = DefaultPreferencesBackupManager(preferencesManager, preferencesManager)
        val fsrsCards = SqlDelightFsrsCardRepository(database)
        val cards = DefaultSrsCardRepository(fsrsCards)
        val history = SqlDelightReviewHistoryRepository(database)
        val decks = SqlDelightLetterPracticeRepository(database)
        val configuration = DefaultFsrsConfigurationRepository(preferences)
        val dailyLimit = DefaultDailyLimitManager(preferences)
        val scheduler = DefaultSrsScheduler(configuration, cards, preferences, NoRwkv)

        fun letterManager() = DefaultLetterSrsManager(
            practiceRepository = decks,
            srsCardRepository = cards,
            dependencies = SrsManagerDependencies(
                dailyLimitManager = dailyLimit,
                timeUtils = clock,
                appPreferences = preferences,
                fsrsConfigurationRepository = configuration,
                srsScheduler = scheduler,
                srsCardRepository = cards,
                rwkvService = NoRwkv
            ),
            appPreferences = preferences,
            reviewHistoryRepository = history,
            coroutineScope = scope
        )

        fun learningCard(delay: Duration) = SrsCard(
            FsrsCard(
                status = FsrsCardStatus.Learning,
                params = FsrsCardParams.Existing(
                    difficulty = 5.0,
                    stability = 1.0,
                    shortStability = 1.0,
                    reviewTime = clock.now()
                ),
                interval = delay,
                lapses = 0,
                repeats = 1
            )
        )

        fun review(key: SrsCardKey, time: Instant) =
            ReviewHistoryItem(key.itemKey, key.practiceType, time, 5.seconds, 3, 0, 1)
    }

    private fun test(block: suspend Setup.() -> Unit) {
        val directory = kotlin.io.path.createTempDirectory("study").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        startKoin { modules(module { single { LoggerConfiguration(false) } }) }
        val setup = Setup(directory, scope)
        try {
            runBlocking { withTimeout(30.seconds) { setup.block() } }
        } finally {
            scope.cancel()
            setup.database.close()
            stopKoin()
            directory.deleteRecursively()
        }
    }

    private fun writing(letter: String) = LetterPracticeType.Writing.toSrsKey(letter)

    /** Un délai d'une minute part de la réponse, pas du moment où la carte est apparue. */
    @Test
    fun stepsStartWhenTheUserAnswers() = test {
        val queue = TestQueue(this)
        queue.initialize(listOf(writing("一"), writing("二")))
        val first = queue.state.filterIsInstance<QueueState.Review>().first()
        assertEquals("一", first.key.itemKey)

        // Écrire le caractère a pris plus longtemps que le premier délai
        clock.offset += 90.seconds
        val answerTime = clock.now()
        queue.submitAnswer(first.answers.again)

        val next = queue.state.filterIsInstance<QueueState.Review>().first { it !== first }
        assertEquals("二", next.key.itemKey)
        val saved = cards.get(writing("一"))!!.lastReview!!
        assertEquals(0L, (saved - answerTime).inWholeSeconds)
        assertEquals(saved.toEpochMilliseconds(), history.getAllReviews().single().timestamp.toEpochMilliseconds())
    }

    /** Sinon la carte avance alors que la révision manque dans l'historique. */
    @Test
    fun anAnswerIsNeverHalfSaved() = test {
        val key = writing("一")
        database.execute(
            """
            CREATE TRIGGER broken_history BEFORE INSERT ON review_history
            BEGIN SELECT RAISE(ABORT, 'disk full'); END
            """.trimIndent()
        )
        assertFailsWith<SQLException> {
            cards.saveAnswer(learningCard(1.minutes), review(key, clock.now()))
        }
        assertEquals(emptyList(), database.readTransaction { getFsrsCards().executeAsList() })

        database.execute("DROP TRIGGER broken_history")
        cards.saveAnswer(learningCard(1.minutes), review(key, clock.now()))
        assertEquals(1, database.readTransaction { getFsrsCards().executeAsList() }.size)
        assertEquals(key.itemKey, history.getAllReviews().single().key)
    }

    /** Les cartes en apprentissage ne comptent pas dans la limite, le rappel doit les annoncer. */
    @Test
    fun reminderCountsCardsOutsideTheLimit() = test {
        val letters = listOf("一", "二", "三")
        decks.createDeck("test", letters)
        cards.updateAll(letters.associate { writing(it) to learningCard(1.minutes) })
        listOf(true, false).forEach { isCombined ->
            dailyLimit.update(
                isEnabled = true,
                configuration = DailyLimitConfiguration(
                    isLetterLimitCombined = isCombined,
                    letterCombinedLimit = PracticeLimit(new = 0, due = 1),
                    letterSeparatedLimit = LetterPracticeType.entries
                        .associateWith { PracticeLimit(new = 0, due = 1) }
                )
            )
            val progress = letterManager().getDecks().dailyProgress
            assertEquals(3, progress.leftoversByPracticeTypeMap.getValue(LetterPracticeType.Writing).due)
            assertEquals(3, progress.totalLeftover.due)
        }
    }

    /** Un écran occupé ne doit pas rater l'arrivée d'une carte due. */
    @Test
    fun everyScreenLearnsThatACardBecameDue() = test {
        preferences.learnAheadMinutes.set(0)
        decks.createDeck("test", listOf("一"))
        cards.updateAll(mapOf(writing("一") to learningCard(2.seconds)))
        val manager = letterManager()
        val busyScreenEvents = MutableStateFlow(0)
        scope.launch { manager.dataChangeFlow.collect { manager.getDecks() } }
        scope.launch {
            manager.dataChangeFlow.collect {
                busyScreenEvents.value++
                delay(2500.milliseconds)
            }
        }
        delay(200.milliseconds)
        dailyLimit.update(isEnabled = false, configuration = DailyLimitConfiguration())
        withTimeout(10.seconds) { busyScreenEvents.first { it == 2 } }
    }

    /** Une liste déjà lue ne change pas quand une carte est ajoutée ou réinitialisée. */
    @Test
    fun cardListsAreSnapshots() = test {
        val old = SrsCardKey("一", 0)
        val new = SrsCardKey("二", 0)
        fsrsCards.updateAll(mapOf(old to learningCard(1.minutes).fsrsCard))
        val snapshot = fsrsCards.getAll()
        fsrsCards.updateAll(mapOf(new to learningCard(1.minutes).fsrsCard))
        fsrsCards.reset(listOf(old), clock.now())
        assertEquals(setOf(old), snapshot.keys)
        assertEquals(setOf(new), fsrsCards.getAll().keys)
    }

    /** Si les cartes ne peuvent pas être recalculées, les anciens paramètres restent. */
    @Test
    fun parametersAreSavedWithTheCards() = test {
        val key = writing("一")
        listOf(clock.now() - 3.days, clock.now())
            .forEach { cards.saveAnswer(learningCard(1.minutes), review(key, it)) }
        val parameters = Fsrs7.DEFAULT_PARAMETERS.toMutableList().also { it[2] = 5.0 }

        val brokenCards = object : SrsCardRepository by cards {
            override suspend fun updateAll(cards: Map<SrsCardKey, SrsCard>) = error("disk full")
        }
        assertFailsWith<IllegalStateException> {
            ApplyFsrsParametersUseCase(preferences, configuration, history, brokenCards)
                .invoke(parameters, reschedule = false)
        }
        assertEquals(Fsrs7.DEFAULT_PARAMETERS, configuration.get().parameters)

        val before = cards.get(key)
        ApplyFsrsParametersUseCase(preferences, configuration, history, cards)
            .invoke(parameters, reschedule = false)
        assertEquals(parameters, configuration.get().parameters)
        assertFalse(before == cards.get(key))
    }

    /** Les cartes d'une sauvegarde sans paramètres ont été calculées avec ceux par défaut. */
    @Test
    fun restoredCardsUseTheirOwnParameters() = test {
        val oldBackup = backup.exportPreferences()
        val custom = Fsrs7.DEFAULT_PARAMETERS.joinToString(", ")
        preferences.fsrsParameters.set(custom)
        val newBackup = backup.exportPreferences()

        backup.importPreferences(oldBackup)
        assertEquals("", preferences.fsrsParameters.get())
        backup.importPreferences(newBackup)
        assertEquals(custom, preferences.fsrsParameters.get())
    }

    private sealed interface QueueState {
        data object Other : QueueState
        class Review(val key: SrsCardKey, val answers: PracticeAnswers) : QueueState
    }

    private class TestItem(
        override val srsCardKey: SrsCardKey,
        override val srsCard: SrsCard,
        override val repeats: Int = 0
    ) : PracticeQueueItem<TestItem> {
        override val deckId: Long = 1
        override val totalMistakes: Int = 0
        override val data: Deferred<Any> = CompletableDeferred(Unit)
        override fun copyForRepeat(answer: PracticeAnswer) =
            TestItem(srsCardKey, answer.srsAnswer.card, repeats + 1)
    }

    private class TestSummary(
        override val totalReviews: Deferred<Int>,
        override val nextInterval: Duration
    ) : PracticeSummaryItem

    private class TestQueue(setup: Setup) :
        BasePracticeQueue<QueueState, SrsCardKey, TestItem, TestSummary>(
            setup.scope, setup.clock, setup.scheduler, setup.cards, setup.history
        ) {
        override suspend fun SrsCardKey.toQueueItem() =
            TestItem(this, srsCardRepository.get(this) ?: srsScheduler.newCard())

        override fun createSummaryItem(queueItem: TestItem, totalReviews: Deferred<Int>) =
            TestSummary(totalReviews, queueItem.srsCard.interval)

        override fun getLoadingState() = QueueState.Other
        override fun getWaitingState(until: Instant) = QueueState.Other
        override fun getSummaryState() = QueueState.Other
        override suspend fun getReviewState(item: TestItem, answers: PracticeAnswers) =
            QueueState.Review(item.srsCardKey, answers)
    }

}
