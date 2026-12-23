package ua.syt0r.kanji.core.srs.rwkv

import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.readByteArray
import kotlin.math.E
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/** What a card belongs to. Dense numbers given by [RwkvEntities]. */
class RwkvCardRef(val card: Int, val note: Int, val deck: Int, val preset: Int)

/** An answered review, in the units used to train the model. */
class RwkvReview(
    val ref: RwkvCardRef,
    /** When the answer was given */
    val answeredAtMillis: Long,
    /** Number of the study day, any origin */
    val day: Int,
    val durationMillis: Long,
    /** 1 = Again, 4 = Easy */
    val rating: Int
)

/**
 * Builds the 92 inputs of the model and keeps the counters that they depend on. Must see every
 * review once, in order.
 */
class RwkvFeatures(private val entities: RwkvEntities) {

    private class CardCounters(
        val firstDay: Int,
        var lastDay: Int,
        var lastAnsweredAtMillis: Long,
        var lastReviewNumber: Int,
        var newCardsAtLastReview: Int,
        /** Running sums that start at -1, the value of a first review */
        var totalDays: Long,
        var totalSeconds: Long
    )

    private val cards = HashMap<Int, CardCounters>()
    private var firstDay = 0
    private var lastDay = 0
    private var reviews = 0
    private var newCards = 0
    private var newCardsToday = 0
    private var reviewsToday = 0

    fun hasReviews(card: Int): Boolean = card in cards
    fun lastAnsweredAtMillis(card: Int): Long? = cards[card]?.lastAnsweredAtMillis

    /** Inputs for "how likely is this card to be recalled if it's shown now?" */
    fun fillQuery(ref: RwkvCardRef, nowMillis: Long, day: Int, target: FloatArray) {
        fill(ref, nowMillis, day, target)
        target[8] = 0f
        for (i in 9..12) target[i] = 0f
        target[23] = 1f
    }

    /**
     * Inputs for an answer. Doesn't change the counters.
     * @param durationMillis null for an answer that is only simulated
     */
    fun fillAnswer(
        ref: RwkvCardRef,
        answeredAtMillis: Long,
        day: Int,
        durationMillis: Long?,
        rating: Int,
        target: FloatArray
    ) {
        fill(ref, answeredAtMillis, day, target)
        target[8] = durationMillis
            ?.let { ((ln(10.0 + it) - 8.9) / 1.07).toFloat() }
            ?: 0f
        for (i in 1..4) target[8 + i] = if (rating == i) 1f else 0f
        target[23] = 0f
    }

    fun commit(review: RwkvReview) {
        val day = effectiveDay(review.day)
        if (reviews == 0) {
            firstDay = day
            lastDay = day
        }
        if (day != lastDay) {
            newCardsToday = 0
            reviewsToday = 0
        }

        val counters = cards[review.ref.card]
        reviews++
        reviewsToday++
        if (counters == null) {
            newCards++
            newCardsToday++
            cards[review.ref.card] = CardCounters(
                firstDay = day,
                lastDay = day,
                lastAnsweredAtMillis = review.answeredAtMillis,
                lastReviewNumber = reviews,
                newCardsAtLastReview = newCards,
                totalDays = FIRST_REVIEW,
                totalSeconds = FIRST_REVIEW
            )
        } else {
            counters.totalDays += day - counters.lastDay
            counters.totalSeconds += elapsedSeconds(counters, review.answeredAtMillis)
            counters.lastDay = day
            counters.lastAnsweredAtMillis = review.answeredAtMillis
            counters.lastReviewNumber = reviews
            counters.newCardsAtLastReview = newCards
        }
        lastDay = day
    }

    private fun effectiveDay(day: Int): Int = if (reviews == 0) day else maxOf(day, lastDay)

    private fun elapsedSeconds(counters: CardCounters, atMillis: Long): Long =
        ((atMillis - counters.lastAnsweredAtMillis) / 1000).coerceAtLeast(0)

    private fun fill(ref: RwkvCardRef, atMillis: Long, dayNumber: Int, target: FloatArray) {
        val counters = cards[ref.card]
        val day = effectiveDay(dayNumber)
        val firstDay = if (reviews == 0) day else firstDay
        val lastDay = if (reviews == 0) day else lastDay
        val isSameDay = reviews != 0 && day == lastDay
        val dayOffset = day - firstDay

        val elapsedDays: Long
        val elapsedSeconds: Long
        val totalDays: Long
        val totalSeconds: Long
        val newCardsSince: Int
        val reviewsSince: Int
        if (counters == null) {
            elapsedDays = FIRST_REVIEW
            elapsedSeconds = FIRST_REVIEW
            totalDays = FIRST_REVIEW
            totalSeconds = FIRST_REVIEW
            newCardsSince = 0
            reviewsSince = 0
        } else {
            elapsedDays = (day - counters.lastDay).toLong()
            elapsedSeconds = elapsedSeconds(counters, atMillis)
            totalDays = counters.totalDays + elapsedDays
            totalSeconds = counters.totalSeconds + elapsedSeconds
            newCardsSince = newCards - counters.newCardsAtLastReview
            reviewsSince = reviews - counters.lastReviewNumber
        }
        val newToday = (if (isSameDay) newCardsToday else 0) + (if (counters == null) 1 else 0)
        val today = if (isSameDay) reviewsToday else 0

        target[0] = ((logElapsed(elapsedDays) - 1.51) / 1.62).toFloat()
        target[1] = ((logElapsed(totalDays) - 2.14) / 2.25).toFloat()
        target[2] = ((logElapsed(elapsedSeconds) - 9.96) / 5.21).toFloat()
        val phase = elapsedSeconds.mod(SECONDS_IN_DAY) * 2 * PI / SECONDS_IN_DAY
        target[3] = sin(phase).toFloat()
        target[4] = cos(phase).toFloat()
        target[5] = ((logElapsed(totalSeconds) - 10.86) / 5.80).toFloat()
        val totalPhase = totalSeconds.mod(SECONDS_IN_DAY) * 2 * PI / SECONDS_IN_DAY
        target[6] = sin(totalPhase).toFloat()
        target[7] = cos(totalPhase).toFloat()
        // 13..15: missing note, deck and preset, never the case here. 22: ignored by the model
        for (i in 13..15) target[i] = 0f
        target[22] = 0f
        target[16] = ln(ln(E + (day - lastDay))).toFloat()
        target[17] = ((dayOffset.mod(7) - 3) / 3.0).toFloat()
        target[18] = ((ln(3.0 + newCardsSince) - 2.945) / 2.011).toFloat()
        target[19] = ((ln(3.0 + reviewsSince) - 4.64) / 2.59).toFloat()
        target[20] = ((ln(3.0 + newToday) - 2.55) / 1.41).toFloat()
        target[21] = ((ln(3.0 + today) - 4.59) / 1.30).toFloat()

        entities.cardCode(ref.card).copyInto(target, 24)
        entities.noteCode(ref.note).copyInto(target, 36)
        entities.deckCode(ref.deck).copyInto(target, 48)
        entities.presetCode(ref.preset).copyInto(target, 56)

        val firstReviewOffset = (counters?.firstDay ?: day) - firstDay
        var index = 64
        for (period in CALENDAR_PERIODS) {
            val factor = 2 * PI / period
            val now = factor * dayOffset.mod(period)
            val first = factor * firstReviewOffset.mod(period)
            target[index++] = sin(now).toFloat()
            target[index++] = cos(now).toFloat()
            target[index++] = sin(first).toFloat()
            target[index++] = cos(first).toFloat()
        }
    }

    fun write(sink: Sink) {
        sink.writeInt(firstDay)
        sink.writeInt(lastDay)
        sink.writeInt(reviews)
        sink.writeInt(newCards)
        sink.writeInt(newCardsToday)
        sink.writeInt(reviewsToday)
        sink.writeInt(cards.size)
        cards.forEach { (card, counters) ->
            sink.writeInt(card)
            sink.writeInt(counters.firstDay)
            sink.writeInt(counters.lastDay)
            sink.writeLong(counters.lastAnsweredAtMillis)
            sink.writeInt(counters.lastReviewNumber)
            sink.writeInt(counters.newCardsAtLastReview)
            sink.writeLong(counters.totalDays)
            sink.writeLong(counters.totalSeconds)
        }
    }

    fun read(source: Source) {
        firstDay = source.readInt()
        lastDay = source.readInt()
        reviews = source.readInt()
        newCards = source.readInt()
        newCardsToday = source.readInt()
        reviewsToday = source.readInt()
        cards.clear()
        repeat(source.readInt()) {
            cards[source.readInt()] = CardCounters(
                firstDay = source.readInt(),
                lastDay = source.readInt(),
                lastAnsweredAtMillis = source.readLong(),
                lastReviewNumber = source.readInt(),
                newCardsAtLastReview = source.readInt(),
                totalDays = source.readLong(),
                totalSeconds = source.readLong()
            )
        }
    }

    companion object {

        /** Increase when the inputs change: states computed before are then useless */
        const val VERSION = 1

        private const val FIRST_REVIEW = -1L
        private const val SECONDS_IN_DAY = 86_400L
        private val CALENDAR_PERIODS = intArrayOf(3, 7, 30, 100, 365, 3650, 36500)

        /** The model was trained with running sums that equal -1 handled like first reviews */
        private fun logElapsed(value: Long): Double =
            if (value == FIRST_REVIEW) 0.0 else ln(1 + 1e-5 + value)

    }

}

/**
 * Gives a number and a fixed code to each card, note, deck and preset. The codes only let the
 * model tell entities apart. They are derived from the names, so that they never change.
 */
class RwkvEntities {

    private class Table(private val prefix: String, private val codeSize: Int) {

        private val indexes = LinkedHashMap<String, Int>()
        private val codes = ArrayList<FloatArray>()

        fun index(name: String): Int = indexes.getOrPut(name) {
            codes.add(createCode("$prefix:$name", codeSize))
            codes.size - 1
        }

        fun code(index: Int): FloatArray = codes[index]

        fun write(sink: Sink) {
            sink.writeInt(indexes.size)
            indexes.keys.forEach { name ->
                val bytes = name.encodeToByteArray()
                sink.writeInt(bytes.size)
                sink.write(bytes)
            }
        }

        fun read(source: Source) = repeat(source.readInt()) {
            index(source.readByteArray(source.readInt()).decodeToString())
        }

    }

    private val cards = Table("card", 12)
    private val notes = Table("note", 12)
    private val decks = Table("deck", 8)
    private val presets = Table("preset", 8)

    fun ref(card: String, note: String, deck: String, preset: String) = RwkvCardRef(
        card = cards.index(card),
        note = notes.index(note),
        deck = decks.index(deck),
        preset = presets.index(preset)
    )

    fun write(sink: Sink) = listOf(cards, notes, decks, presets).forEach { it.write(sink) }

    /** Only for an instance that wasn't used yet */
    fun read(source: Source) = listOf(cards, notes, decks, presets).forEach { it.read(source) }

    fun cardCode(index: Int): FloatArray = cards.code(index)
    fun noteCode(index: Int): FloatArray = notes.code(index)
    fun deckCode(index: Int): FloatArray = decks.code(index)
    fun presetCode(index: Int): FloatArray = presets.code(index)

    private companion object {

        /** Values in {-1.5, -0.5, 0.5, 1.5}, from an FNV-1a hash expanded with SplitMix64 */
        fun createCode(name: String, size: Int): FloatArray {
            var hash = -0x340d631b7bdddcdbL
            for (byte in name.encodeToByteArray()) {
                hash = (hash xor (byte.toLong() and 0xFF)) * 0x100000001b3L
            }
            return FloatArray(size) {
                hash += -0x61c8864680b583ebL
                var mixed = hash
                mixed = (mixed xor (mixed ushr 30)) * -0x40a7b892e31b1a47L
                mixed = (mixed xor (mixed ushr 27)) * -0x6b2fb644ecceee15L
                mixed = mixed xor (mixed ushr 31)
                (mixed ushr 62).toInt() - 1.5f
            }
        }

    }

}
