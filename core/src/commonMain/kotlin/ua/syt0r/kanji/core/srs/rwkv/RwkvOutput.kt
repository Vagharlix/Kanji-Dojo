package ua.syt0r.kanji.core.srs.rwkv

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/** Prediction for one row: chance of each answer now, and optionally the forgetting curve. */
class RwkvOutput(curveSize: Int) {
    val ratings = FloatArray(4)
    val curve = FloatArray(curveSize)

    /** Chance to recall the card, i.e. to answer anything but Again */
    val recall: Float
        get() = (1f - ratings[0]).coerceIn(PROBABILITY_CLAMP, 1f - PROBABILITY_CLAMP)

    private companion object {
        const val PROBABILITY_CLAMP = 1e-5f
    }
}

/** Mixture of power curves: chance to recall the card after some time without a review. */
class RwkvCurve(private val values: FloatArray) {

    private val count = values.size / 3
    private val weights = DoubleArray(count)
    private val scales = DoubleArray(count)
    private val decays = DoubleArray(count)

    init {
        val highest = (0 until count).maxOf { values[it].toDouble() }
        for (i in 0 until count) {
            weights[i] = exp(values[i] - highest)
            scales[i] = 1e-7 + exp(values[count + i].toDouble().coerceIn(-25.0, 25.0))
            decays[i] = exp(values[2 * count + i].toDouble().coerceIn(-25.0, 25.0))
        }
        val total = weights.sum()
        for (i in 0 until count) weights[i] /= total
    }

    fun recall(seconds: Double): Double {
        val time = max(seconds, 1.0)
        var result = 0.0
        for (i in 0 until count) {
            result += weights[i] * exp(-decays[i] * ln(1 + time / scales[i]))
        }
        return 1e-5 + (1 - 2e-5) * result
    }

}
