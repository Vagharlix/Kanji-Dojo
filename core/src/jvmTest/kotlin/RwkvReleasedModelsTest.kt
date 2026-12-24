import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurveIntervals
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.Predictor
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelKind
import ua.syt0r.kanji.core.srs.rwkv.RwkvRole
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Ce que seuls les modèles publiés par leur auteur peuvent montrer. Sauté sans leurs fichiers. */
class RwkvReleasedModelsTest {

    private fun test(block: suspend RwkvTestSetup.() -> Unit) =
        rwkvTest(listOf("sm113", "sm118").map { rwkvFile("$it.weights.bin").readBytes() }, block)

    private val start = rwkvStart
    private val keys = rwkvKeys

    @Test
    fun recognizesModels() = test {
        assertEquals(
            listOf(RwkvModelKind.SmallInstant, RwkvModelKind.SmallTwoHead),
            store.models.value.map { it.kind }
        )
        assertEquals(RwkvModelKind.SmallInstant, store.modelFor(RwkvRole.Instant)?.kind)
        assertEquals(RwkvModelKind.SmallTwoHead, store.modelFor(RwkvRole.Curve)?.kind)
        store.delete(store.modelFor(RwkvRole.Instant)!!)
        assertEquals(RwkvModelKind.SmallTwoHead, store.modelFor(RwkvRole.Instant)?.kind)
    }

    @Test
    fun goodAnswersRaiseTheRecall() = test {
        val now = start + 61.days
        val engine = engine().apply { awaitReady() }
        val key = keys.first()
        val before = engine.recall(listOf(key), now)!!.getValue(key)
        source.reviews += ReviewHistoryItem(key.itemKey, 0, now, 5.seconds, 3, 0, 0)
        val after = engine.recall(listOf(key), now + 10.minutes)!!.getValue(key)
        println("Recall before $before, 10 minutes after Good $after")
        assertTrue(after > before)
    }

    @Test
    fun curvesGiveIntervals() = test {
        val now = start + 61.days
        val engine = engine(store.modelFor(RwkvRole.Curve)!!).apply { awaitReady() }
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
        val result = evaluate()
        println(result)
        val losses = result.scores.mapValues { it.value.logLoss }
        // FSRS-7 is the truth here: the others can't win, but must get close
        assertEquals(Predictor.entries.toSet(), losses.keys)
        listOf(Predictor.RwkvInstant, Predictor.RwkvCurve).forEach {
            assertTrue(losses.getValue(it) < losses.getValue(Predictor.Fsrs7) * 1.15, "$losses")
        }

        val now = start + 91.days
        val engine = engine(store.modelFor(RwkvRole.Curve)!!).apply { awaitReady() }
        fun print(name: String, key: SrsCardKey) = runBlocking {
            val intervals = RwkvCurveIntervals
                .intervals(engine.curvesAfterAnswer(key, 0, now)!!, 0.9, 36500.0, ordered = true)
            println("$name: " + intervals.map { (it * 1440).minutes })
        }
        print("New card", SrsCardKey("new", 0))
        listOf("c0", "c100", "c300", "c500").forEach { print(it, SrsCardKey(it, 0)) }
    }

}
