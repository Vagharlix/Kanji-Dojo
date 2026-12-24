package ua.syt0r.kanji.core.srs.rwkv

import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.readByteArray

/**
 * What the model remembers after reading reviews one by one, and its predictions.
 *
 * [commit] must not run at the same time as anything else, but any number of [Predictor]s can
 * be used together between two commits.
 */
class RwkvHistory(private val model: RwkvModel) {

    val entities = RwkvEntities()
    private val features = RwkvFeatures(entities)

    private val cardPacking = RwkvStatePacking(model.layouts[RwkvStream.Card])
    private val notePacking = RwkvStatePacking(model.layouts[RwkvStream.Note])

    private val cardStates = ArrayList<ByteArray?>()
    private val noteStates = ArrayList<ByteArray?>()
    private val deckStates = ArrayList<FloatArray?>()
    private val presetStates = ArrayList<FloatArray?>()
    private var userState: FloatArray? = null

    /** Raw forgetting curve of each card since its last review */
    private val cardCurves = ArrayList<FloatArray?>()

    private val writer = Predictor()

    fun hasReviews(ref: RwkvCardRef): Boolean = features.hasReviews(ref.card)

    /** Forgetting curve since the last review of the card, null for a new one */
    fun currentCurve(ref: RwkvCardRef): RwkvCurve? =
        cardCurves.getOrNull(ref.card)?.let { RwkvCurve(it) }

    fun commit(review: RwkvReview) = writer.commit(review)

    /** Approximate memory used by the states, in bytes */
    fun statesSize(): Long =
        (cardStates + noteStates).sumOf { (it?.size ?: 0).toLong() } +
                (deckStates + presetStates + listOf(userState)).sumOf { (it?.size ?: 0) * 4L }

    /** Holds the buffers of one thread. */
    inner class Predictor {

        private val workspace = model.Workspace()
        private val output = RwkvOutput(model.curveSize)
        private val inputs = FloatArray(RWKV_FEATURES_COUNT)
        private val cardBuffer = FloatArray(model.layouts[RwkvStream.Card].size)
        private val noteBuffer = FloatArray(model.layouts[RwkvStream.Note].size)
        private val states = arrayOfNulls<FloatArray>(RwkvStream.Count)

        /** Chance to recall the card if it's shown now. */
        fun recall(ref: RwkvCardRef, nowMillis: Long, day: Int): Float {
            loadStates(ref)
            features.fillQuery(ref, nowMillis, day, inputs)
            model.step(inputs, states, null, workspace, output, withCurve = false)
            return output.recall
        }

        /** Forgetting curves after each possible answer, from Again to Easy. */
        fun curvesAfterAnswer(ref: RwkvCardRef, nowMillis: Long, day: Int): List<RwkvCurve> {
            loadStates(ref)
            return (1..4).map { rating ->
                features.fillAnswer(ref, nowMillis, day, null, rating, inputs)
                model.step(inputs, states, null, workspace, output, withCurve = true)
                RwkvCurve(output.curve.copyOf())
            }
        }

        internal fun commit(review: RwkvReview) {
            val ref = review.ref
            loadStates(ref)
            features.fillAnswer(
                ref = ref,
                answeredAtMillis = review.answeredAtMillis,
                day = review.day,
                durationMillis = review.durationMillis,
                rating = review.rating,
                target = inputs
            )
            // States can be updated in place, the model reads each part before writing it
            val newStates = Array(RwkvStream.Count) { stream ->
                states[stream] ?: when (stream) {
                    RwkvStream.Card -> cardBuffer
                    RwkvStream.Note -> noteBuffer
                    else -> FloatArray(model.layouts[stream].size)
                }
            }
            model.step(inputs, states, newStates, workspace, output, withCurve = true)

            cardStates.put(ref.card, cardPacking.pack(newStates[RwkvStream.Card]))
            noteStates.put(ref.note, notePacking.pack(newStates[RwkvStream.Note]))
            deckStates.put(ref.deck, newStates[RwkvStream.Deck])
            presetStates.put(ref.preset, newStates[RwkvStream.Preset])
            userState = newStates[RwkvStream.User]
            cardCurves.put(ref.card, output.curve.copyOf())
            features.commit(review)
        }

        private fun loadStates(ref: RwkvCardRef) {
            states[RwkvStream.Card] = cardStates.getOrNull(ref.card)
                ?.let { cardPacking.unpack(it, cardBuffer); cardBuffer }
            states[RwkvStream.Note] = noteStates.getOrNull(ref.note)
                ?.let { notePacking.unpack(it, noteBuffer); noteBuffer }
            states[RwkvStream.Deck] = deckStates.getOrNull(ref.deck)
            states[RwkvStream.Preset] = presetStates.getOrNull(ref.preset)
            states[RwkvStream.User] = userState
        }

    }

    fun write(sink: Sink) {
        entities.write(sink)
        features.write(sink)
        listOf(cardStates, noteStates).forEach { states ->
            sink.writeInt(states.size)
            states.forEach { state ->
                sink.writeInt(state?.size ?: 0)
                if (state != null) sink.write(state)
            }
        }
        listOf(deckStates, presetStates, listOf(userState), cardCurves).forEach { states ->
            sink.writeInt(states.size)
            states.forEach { state ->
                sink.writeInt(state?.size ?: 0)
                state?.forEach { sink.writeInt(it.toRawBits()) }
            }
        }
    }

    /** Only for an instance that wasn't used yet */
    fun read(source: Source) {
        entities.read(source)
        features.read(source)

        fun readPacked(states: MutableList<ByteArray?>, size: Int) = repeat(source.readInt()) {
            val stored = source.readInt()
            check(stored == 0 || stored == size) { "Unexpected state size" }
            states.add(if (stored == 0) null else source.readByteArray(stored))
        }

        fun readFloats(size: Int): FloatArray? {
            val stored = source.readInt()
            check(stored == 0 || stored == size) { "Unexpected state size" }
            return if (stored == 0) null
            else FloatArray(stored) { Float.fromBits(source.readInt()) }
        }

        readPacked(cardStates, cardPacking.packedSize)
        readPacked(noteStates, notePacking.packedSize)
        repeat(source.readInt()) {
            deckStates.add(readFloats(model.layouts[RwkvStream.Deck].size))
        }
        repeat(source.readInt()) {
            presetStates.add(readFloats(model.layouts[RwkvStream.Preset].size))
        }
        repeat(source.readInt()) {
            userState = readFloats(model.layouts[RwkvStream.User].size)
        }
        repeat(source.readInt()) { cardCurves.add(readFloats(model.curveSize)) }
    }

    private fun <T> MutableList<T?>.put(index: Int, value: T) {
        while (size <= index) add(null)
        this[index] = value
    }

}
