import ua.syt0r.kanji.core.srs.rwkv.RWKV_FEATURES_COUNT
import ua.syt0r.kanji.core.srs.rwkv.RwkvCardRef
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurve
import ua.syt0r.kanji.core.srs.rwkv.RwkvEntities
import ua.syt0r.kanji.core.srs.rwkv.RwkvFeatures
import ua.syt0r.kanji.core.srs.rwkv.RwkvModel
import ua.syt0r.kanji.core.srs.rwkv.RwkvOutput
import ua.syt0r.kanji.core.srs.rwkv.RwkvReview
import ua.syt0r.kanji.core.srs.rwkv.RwkvStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Compares the model and its inputs with reference rows computed by the authors of the model.
 * The weights can't be distributed with the app, so these tests only run when the environment
 * variable KANJI_DOJO_RWKV_DIR points to a folder with the reference files.
 */
class RwkvReferenceTest {

    private class Row(buffer: ByteBuffer) {
        val features = FloatArray(RWKV_FEATURES_COUNT) { buffer.float }
        val ids = IntArray(RwkvStream.Count) { buffer.int }
        val isQuery = buffer.int != 0
        val curveSeconds = buffer.float
        val curveRecall = buffer.float
        val ratings = FloatArray(4) { buffer.float }
        val day = buffer.int
        val elapsedSeconds = buffer.int
        val rating = buffer.int
        val duration = buffer.int
    }

    private val directory = System.getenv("KANJI_DOJO_RWKV_DIR")?.let { File(it) }

    private fun readRows(name: String): List<Row> {
        val buffer = ByteBuffer.wrap(File(directory, name).readBytes())
            .order(ByteOrder.LITTLE_ENDIAN)
        return List(buffer.int) { Row(buffer) }
    }

    private fun forEachUser(block: (List<Row>) -> Unit) {
        if (directory == null) return println("Skipped: no RWKV reference files")
        listOf("user1.vectors", "user2.vectors").forEach { block(readRows(it)) }
    }

    @Test
    fun modelMatchesReference() = forEachUser { rows ->
        val model = RwkvModel.load(File(directory, "reference.weights.bin").readBytes())
        val workspace = model.Workspace()
        val output = RwkvOutput(model.curveSize)
        val states = Array(RwkvStream.Count) { HashMap<Int, FloatArray>() }
        var maxCurveError = 0.0
        var maxRatingError = 0f

        rows.forEach { row ->
            val current = Array(RwkvStream.Count) { states[it][row.ids[it]] }
            val updated = if (row.isQuery) null else {
                Array(RwkvStream.Count) { FloatArray(model.layouts[it].size) }
            }
            model.step(row.features, current, updated, workspace, output, withCurve = true)
            updated?.forEachIndexed { stream, state -> states[stream][row.ids[stream]] = state }

            val recall = RwkvCurve(output.curve.copyOf()).recall(row.curveSeconds.toDouble())
            maxCurveError = maxOf(maxCurveError, abs(recall - row.curveRecall))
            for (i in 0 until 4) {
                maxRatingError = maxOf(maxRatingError, abs(output.ratings[i] - row.ratings[i]))
            }
        }

        println("${rows.size} rows, max error: curve $maxCurveError, ratings $maxRatingError")
        assertTrue(maxCurveError < 1e-5, "curve error $maxCurveError")
        assertTrue(maxRatingError < 1e-5, "ratings error $maxRatingError")
    }

    @Test
    fun inputsMatchReference() = forEachUser { rows ->
        val entities = RwkvEntities()
        val builder = RwkvFeatures(entities)
        val target = FloatArray(RWKV_FEATURES_COUNT)
        val errors = FloatArray(24)

        rows.forEach { row ->
            val (card, deck, note, preset) = row.ids.map { it.toString() }
            val ref: RwkvCardRef = entities.ref(card, note, deck, preset)
            val previous = builder.lastAnsweredAtMillis(ref.card)
            val time = if (previous == null) 0L else previous + row.elapsedSeconds * 1000L

            if (row.isQuery) {
                builder.fillQuery(ref, time, row.day, target)
            } else {
                val duration = row.duration.toLong()
                builder.fillAnswer(ref, time, row.day, duration, row.rating, target)
                builder.commit(RwkvReview(ref, time, row.day, duration, row.rating))
            }
            for (i in 0 until 24) {
                if (i == 22) continue // Ignored by the model
                errors[i] = maxOf(errors[i], abs(target[i] - row.features[i]))
            }
        }

        println("Max input errors: ${errors.toList()}")
        assertTrue(errors.all { it < 1e-5 })
    }

}
