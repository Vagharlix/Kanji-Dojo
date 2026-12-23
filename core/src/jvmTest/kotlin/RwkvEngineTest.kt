import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.io.files.Path
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import ua.syt0r.kanji.core.logger.LoggerConfiguration
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfiguration
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurveIntervals
import ua.syt0r.kanji.core.srs.rwkv.RwkvDirectory
import ua.syt0r.kanji.core.srs.rwkv.RwkvEngine
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.Predictor
import ua.syt0r.kanji.core.srs.rwkv.RwkvInvalidModelException
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelKind
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelStore
import ua.syt0r.kanji.core.srs.rwkv.RwkvReviewSource
import ua.syt0r.kanji.core.srs.rwkv.RwkvRole
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Life of the states of a model: first read, cache, new answers, changes of the past. Needs the
 * same files as [RwkvReferenceTest], with sm113 and sm118 released by the author.
 */
class RwkvEngineTest {

    private val modelsDirectory = System.getenv("KANJI_DOJO_RWKV_DIR")?.let { File(it) }

    private class FakeSource(var reviews: List<ReviewHistoryItem>) : RwkvReviewSource {
        var resets = mapOf<SrsCardKey, Instant>()
        var fullReads = 0
        var isBroken = false

        override suspend fun count(): Long {
            if (isBroken) error("Broken")
            return reviews.size.toLong()
        }

        override suspend fun all() = reviews.also { fullReads++ }
        override suspend fun after(time: Instant) = reviews.filter { it.timestamp > time }
        override suspend fun resets() = resets
        override suspend fun calendar() = StudyCalendar(LocalTime(4, 0), TimeZone.UTC)
    }

    private val start = Instant.parse("2025-01-01T10:00:00Z")

    private fun history(days: Int): List<ReviewHistoryItem> {
        val random = Random(1)
        return (0 until days).flatMap { day ->
            (0 until 12).map { index ->
                ReviewHistoryItem(
                    key = "k${random.nextInt(40)}",
                    practiceType = if (index % 3 == 0) 1 else 0,
                    timestamp = start + day.days + (index * 90).seconds,
                    duration = (3 + random.nextInt(20)).seconds,
                    grade = if (random.nextInt(6) == 0) 1 else 3,
                    mistakes = 0,
                    deckId = random.nextLong(3)
                )
            }
        }
    }

    private class Setup(val directory: File, val source: FakeSource) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val rwkvDirectory = RwkvDirectory(Path(directory.path))
        val store = RwkvModelStore(rwkvDirectory)
        fun engine(role: RwkvRole) =
            RwkvEngine(store.modelFor(role)!!, store, rwkvDirectory, source, scope)
    }

    private fun test(block: suspend Setup.() -> Unit) {
        if (modelsDirectory == null) return println("Skipped: no RWKV files")
        val directory = kotlin.io.path.createTempDirectory("rwkv").toFile()
        val setup = Setup(directory, FakeSource(history(60)))
        // Needed by the logger
        startKoin { modules(module { single { LoggerConfiguration(false) } }) }
        try {
            runBlocking {
                withTimeout(60.seconds) {
                    listOf("sm113", "sm118").forEach {
                        setup.store.import(File(modelsDirectory, "$it.weights.bin").readBytes())
                    }
                    setup.block()
                }
            }
        } finally {
            setup.scope.cancel()
            stopKoin()
            directory.deleteRecursively()
        }
    }

    private suspend fun RwkvEngine.awaitReady() {
        start()
        status.first { it == RwkvStatus.Ready || it is RwkvStatus.Failed }
            .let { assertEquals(RwkvStatus.Ready, it) }
    }

    private val keys = (0 until 40).map { SrsCardKey("k$it", 0) } + SrsCardKey("unknown", 0)

    private fun assertSame(expected: Map<SrsCardKey, Float>, actual: Map<SrsCardKey, Float>?) {
        assertEquals(expected.keys, actual?.keys)
        expected.forEach { (key, value) ->
            assertTrue(abs(value - actual!!.getValue(key)) < 1e-6, "$key")
        }
    }

    @Test
    fun recognizesModels() = test {
        assertEquals(
            listOf(RwkvModelKind.SmallInstant, RwkvModelKind.SmallTwoHead),
            store.models.value.map { it.kind }
        )
        assertEquals(RwkvModelKind.SmallInstant, store.modelFor(RwkvRole.Instant)?.kind)
        assertEquals(RwkvModelKind.SmallTwoHead, store.modelFor(RwkvRole.Curve)?.kind)
        assertFailsWith<RwkvInvalidModelException> { store.import(ByteArray(1000)) }
        val bytes = File(modelsDirectory, "sm113.weights.bin").readBytes()
        assertFailsWith<RwkvInvalidModelException> { store.import(bytes.copyOf(bytes.size - 4)) }
        store.delete(store.modelFor(RwkvRole.Instant)!!)
        assertEquals(RwkvModelKind.SmallTwoHead, store.modelFor(RwkvRole.Instant)?.kind)
    }

    @Test
    fun cacheGivesTheSamePredictions() = test {
        val now = start + 61.days
        val engine = engine(RwkvRole.Instant).apply { awaitReady() }
        val expected = assertNotNull(engine.recall(keys, now))
        assertTrue(SrsCardKey("unknown", 0) !in expected)
        println("Recall from ${expected.values.min()} to ${expected.values.max()}")

        // New process: the cache is used, then a new answer is added
        val restarted = engine(RwkvRole.Instant).apply { awaitReady() }
        assertSame(expected, restarted.recall(keys, now))

        source.reviews += history(1).first().copy(timestamp = now)
        val later = now + 1.hours
        val updated = assertNotNull(restarted.recall(keys, later))
        assertSame(updated, engine.recall(keys, later))
        // Same thing as reading everything again
        restarted.rebuild()
        restarted.awaitReady()
        assertSame(updated, restarted.recall(keys, later))
    }

    @Test
    fun answersChangeTheRecall() = test {
        val now = start + 61.days
        val engine = engine(RwkvRole.Instant).apply { awaitReady() }
        val key = keys.first()
        val before = engine.recall(listOf(key), now)!!.getValue(key)
        source.reviews += ReviewHistoryItem(key.itemKey, 0, now, 5.seconds, 3, 0, 0)
        val after = engine.recall(listOf(key), now + 10.minutes)!!.getValue(key)
        println("Recall before $before, 10 minutes after Good $after")
        assertTrue(after > before)
    }

    @Test
    fun resetCardsAreForgotten() = test {
        val now = start + 61.days
        val engine = engine(RwkvRole.Instant).apply { awaitReady() }
        assertTrue(keys.first() in engine.recall(keys, now)!!)
        source.resets = mapOf(keys.first() to now - 1.hours)
        // The past changed, everything is read again in the background
        assertNull(engine.recall(keys, now))
        engine.awaitReady()
        assertTrue(keys.first() !in engine.recall(keys, now)!!)
    }

    /**
     * Une question posée dès l'annonce « prêt » ne doit pas rester sans réponse. Sans changement
     * de thread, elle part au milieu de l'annonce, avant la fin de la tâche de fond.
     */
    @Test
    fun answersAsSoonAsItIsReady() = test {
        val engine = engine(RwkvRole.Instant)
        val answer = withContext(Dispatchers.Unconfined) {
            engine.awaitReady()
            engine.recall(keys, start + 61.days)
        }
        assertNotNull(answer)
    }

    @Test
    fun givesUpAfterTheSecondFailure() = test {
        val now = start + 61.days
        val engine = engine(RwkvRole.Instant).apply { awaitReady() }
        source.isBroken = true
        assertNull(engine.recall(keys, now))
        engine.awaitReady()
        assertNull(engine.recall(keys, now))
        assertTrue(engine.status.value is RwkvStatus.Failed)
        assertNull(engine.recall(keys, now))
        source.isBroken = false
        // Only the user can start it again
        assertNull(engine.recall(keys, now))
        engine.rebuild()
        engine.awaitReady()
        assertNotNull(engine.recall(keys, now))
    }

    @Test
    fun curvesGiveIntervals() = test {
        val now = start + 61.days
        val engine = engine(RwkvRole.Curve).apply { awaitReady() }
        val answers = engine.curvesAfterAnswer(keys.first(), 0, now)!!
        val intervals = RwkvCurveIntervals.intervals(answers, 0.9, 36500.0, ordered = true)
        println("Intervals of a known card: $intervals")
        println("New card: " + engine.curvesAfterAnswer(SrsCardKey("new", 0), 0, now)!!
            .let { RwkvCurveIntervals.intervals(it, 0.9, 36500.0, ordered = true) })
        assertTrue(intervals.first() < intervals.last())
        // Answering for real gives the same curve, apart from the answer duration
        val current = engine.currentCurves(keys)!!
        assertEquals(keys.size - 1, current.size)
    }

    /** Someone whose memory follows FSRS-7 exactly, with [cardsPerDay] new cards per day */
    private fun realisticHistory(days: Int, cardsPerDay: Int): List<ReviewHistoryItem> {
        val fsrs = Fsrs7()
        val random = Random(2)
        val states = HashMap<String, Pair<Fsrs7.MemoryState, Instant>>()
        val due = HashMap<String, Int>()
        val result = mutableListOf<ReviewHistoryItem>()
        repeat(days) { day ->
            var time = start + day.days
            val new = (0 until cardsPerDay).map { "c${day * cardsPerDay + it}" }
            val queue = ArrayDeque(due.filterValues { it <= day }.keys.sorted().shuffled(random) + new)
            while (queue.isNotEmpty()) {
                val key = queue.removeFirst()
                time += 12.seconds
                val previous = states[key]
                val isRecalled = random.nextDouble() < when (previous) {
                    null -> 0.6
                    else -> fsrs.retrievability(previous.first, (time - previous.second) / 1.days)
                }
                val rating = if (isRecalled) FsrsReviewRating.Good else FsrsReviewRating.Again
                val state = when (previous) {
                    null -> fsrs.initialState(rating)
                    else -> fsrs.nextState(previous.first, (time - previous.second) / 1.days, rating)
                }
                states[key] = state to time
                result += ReviewHistoryItem(
                    key, 0, time, (if (isRecalled) 6 else 11).seconds, if (isRecalled) 3 else 1, 0, 0
                )
                if (isRecalled) due[key] = day + fsrs.interval(state, 0.9).toInt().coerceAtLeast(1)
                else queue.add(minOf(queue.size, 8), key)
            }
        }
        return result
    }

    @Test
    fun evaluationComparesModels() = test {
        source.reviews = realisticHistory(days = 90, cardsPerDay = 6)
        val configuration = FsrsConfiguration(
            fsrs = Fsrs7(),
            parameters = Fsrs7.DEFAULT_PARAMETERS.toList(),
            desiredRetention = 0.9,
            maxInterval = 36500.days,
            passFailMode = false,
            learningSteps = emptyList(),
            relearningSteps = emptyList()
        )
        val repository = object : FsrsConfigurationRepository {
            override val changes = emptyFlow<Unit>()
            override suspend fun get() = configuration
        }
        val result = RwkvEvaluation(store, source, repository).evaluate { }!!
        println(result)
        val losses = result.scores.mapValues { it.value.logLoss }
        // FSRS-7 is the truth here: the others can't win, but must get close
        assertEquals(Predictor.entries.toSet(), losses.keys)
        listOf(Predictor.RwkvInstant, Predictor.RwkvCurve).forEach {
            assertTrue(losses.getValue(it) < losses.getValue(Predictor.Fsrs7) * 1.15, "$losses")
        }

        val now = start + 91.days
        val engine = engine(RwkvRole.Curve).apply { awaitReady() }
        fun print(name: String, key: SrsCardKey) = runBlocking {
            val intervals = RwkvCurveIntervals
                .intervals(engine.curvesAfterAnswer(key, 0, now)!!, 0.9, 36500.0, ordered = true)
            println("$name: " + intervals.map { (it * 1440).minutes })
        }
        print("New card", SrsCardKey("new", 0))
        listOf("c0", "c100", "c300", "c500").forEach { print(it, SrsCardKey(it, 0)) }
    }

}
