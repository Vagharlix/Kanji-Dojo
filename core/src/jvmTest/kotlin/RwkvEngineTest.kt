import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.Predictor
import ua.syt0r.kanji.core.srs.rwkv.RwkvInvalidModelException
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelKind
import ua.syt0r.kanji.core.srs.rwkv.RwkvRole
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Life of the states of a model: first read, cache, new answers, changes of the past. The weights
 * are random: these tests say nothing about the quality of the predictions, see
 * [RwkvReleasedModelsTest].
 */
class RwkvEngineTest {

    private fun test(block: suspend RwkvTestSetup.() -> Unit) = rwkvTest(listOf(syntheticModel()), block)

    private val start = rwkvStart
    private val keys = rwkvKeys

    private fun assertSame(expected: Map<SrsCardKey, Float>, actual: Map<SrsCardKey, Float>?) {
        assertEquals(expected.keys, actual?.keys)
        expected.forEach { (key, value) ->
            assertTrue(abs(value - actual!!.getValue(key)) < 1e-6, "$key")
        }
    }

    @Test
    fun damagedModelsAreRefused() = test {
        val model = store.models.value.single()
        assertEquals(RwkvModelKind.Unknown, model.kind)
        assertEquals(model, store.modelFor(RwkvRole.Instant))
        assertNull(store.modelFor(RwkvRole.Curve))

        val bytes = syntheticModel()
        assertFailsWith<RwkvInvalidModelException> { store.import(ByteArray(1000)) }
        assertFailsWith<RwkvInvalidModelException> { store.import(bytes.copyOf(bytes.size - 4)) }
        store.delete(model)
        assertNull(store.modelFor(RwkvRole.Instant))
    }

    /**
     * Valeurs relevées quand le calcul redonnait les résultats de référence de l'auteur. Un écart
     * veut dire que les prédictions ont changé : vérifier avec [RwkvReferenceTest] avant de les
     * remplacer.
     */
    @Test
    fun predictionsStayTheSame() = test {
        val now = start + 61.days
        val engine = engine().apply { awaitReady() }
        val recall = engine.recall(keys.take(4), now)!!.values.map { it.toDouble() }
        val curves = engine.curvesAfterAnswer(keys.first(), 0, now)!!.map { it.recall(10.0) }
        val expected = listOf(
            0.3765240, 0.3043265, 0.7782224, 0.4729106,
            0.0759514, 0.0743534, 0.0666086, 0.0587694
        )
        val actual = recall + curves
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (a, b) -> assertTrue(abs(a - b) < 1e-5, "$actual") }
    }

    @Test
    fun cacheGivesTheSamePredictions() = test {
        val now = start + 61.days
        val engine = engine().apply { awaitReady() }
        val expected = assertNotNull(engine.recall(keys, now))
        assertTrue(SrsCardKey("unknown", 0) !in expected)

        // New process: the cache is used, then a new answer is added
        val restarted = engine().apply { awaitReady() }
        assertSame(expected, restarted.recall(keys, now))

        source.reviews += rwkvReviews(1).first().copy(timestamp = now)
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
        val engine = engine().apply { awaitReady() }
        val key = keys.first()
        val before = engine.recall(listOf(key), now)!!.getValue(key)
        source.reviews += ReviewHistoryItem(key.itemKey, 0, now, 5.seconds, 3, 0, 0)
        val after = engine.recall(listOf(key), now + 10.minutes)!!.getValue(key)
        assertNotEquals(before, after)
    }

    @Test
    fun resetCardsAreForgotten() = test {
        val now = start + 61.days
        val engine = engine().apply { awaitReady() }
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
        val engine = engine()
        val answer = withContext(Dispatchers.Unconfined) {
            engine.awaitReady()
            engine.recall(keys, start + 61.days)
        }
        assertNotNull(answer)
    }

    @Test
    fun givesUpAfterTheSecondFailure() = test {
        val now = start + 61.days
        val engine = engine().apply { awaitReady() }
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
    fun evaluationMeasuresEachScheduler() = test {
        val scores = evaluate().scores
        assertEquals(setOf(Predictor.RwkvInstant, Predictor.Fsrs7), scores.keys)
        assertTrue(scores.values.all { it.logLoss.isFinite() && it.logLoss > 0 }, "$scores")
    }

}
