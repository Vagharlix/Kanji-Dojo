package ua.syt0r.kanji.core.srs.rwkv

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/** y = W x + b, with the weights stored by column so that the inner loop can be vectorized. */
internal class Linear(
    private val columns: FloatArray,
    private val bias: FloatArray?,
    val outputs: Int,
    private val inputs: Int
) {

    fun apply(x: FloatArray, y: FloatArray) {
        val n = outputs
        if (bias != null) bias.copyInto(y, 0, 0, n) else y.fill(0f, 0, n)
        val columns = columns
        var column = 0
        while (column + 4 <= inputs) {
            val a = x[column]
            val b = x[column + 1]
            val c = x[column + 2]
            val d = x[column + 3]
            val offsetA = column * n
            val offsetB = offsetA + n
            val offsetC = offsetB + n
            val offsetD = offsetC + n
            for (i in 0 until n) {
                y[i] = y[i] + a * columns[offsetA + i] + b * columns[offsetB + i] +
                        c * columns[offsetC + i] + d * columns[offsetD + i]
            }
            column += 4
        }
        while (column < inputs) {
            val a = x[column]
            val offset = column * n
            for (i in 0 until n) y[i] += a * columns[offset + i]
            column++
        }
    }

}

/** Layer normalization with learned scale and offset. */
internal class Norm(val weight: FloatArray, val bias: FloatArray) {

    fun apply(x: FloatArray, y: FloatArray) {
        val n = weight.size
        var mean = 0f
        for (i in 0 until n) mean += x[i]
        mean /= n
        var variance = 0f
        for (i in 0 until n) {
            val difference = x[i] - mean
            variance += difference * difference
        }
        val scale = 1f / sqrt(variance / n + 1e-5f)
        for (i in 0 until n) y[i] = (x[i] - mean) * scale * weight[i] + bias[i]
    }

}

internal class RwkvChannelMixer(
    val norm: Norm,
    val lerp: FloatArray,
    val key: Linear,
    val value: Linear
)

internal class RwkvBlock(
    val norm: Norm,
    val lerp: FloatArray,
    val receptance: Linear,
    val key: Linear,
    val value: Linear,
    val output: Linear,
    val keyScale: Linear,
    val valueScale: Linear,
    val valueMixDown: Linear?,
    val valueMixUp: Linear?,
    val rateDown: Linear,
    val rateUp: Linear,
    val decayDown: Linear,
    val decayUp: Linear,
    val gateDown: Linear,
    val gateUp: Linear,
    val groupNorm: Norm,
    val bonus: FloatArray,
    val channelMixer: RwkvChannelMixer?
) {
    val maxRank = listOfNotNull(valueMixDown, rateDown, decayDown, gateDown)
        .maxOf { it.outputs }
    val channelWidth = channelMixer?.key?.outputs ?: 0
}

internal fun sigmoid(x: Float): Float = 1f / (1f + exp(-x))

internal fun sigmoid(x: FloatArray) {
    for (i in x.indices) x[i] = sigmoid(x[i])
}

internal fun silu(x: FloatArray) {
    for (i in x.indices) x[i] *= sigmoid(x[i])
}

internal fun relu(x: FloatArray) {
    for (i in x.indices) x[i] = max(x[i], 0f)
}

internal fun softmax(x: FloatArray) {
    var highest = x[0]
    for (value in x) highest = max(highest, value)
    var total = 0f
    for (i in x.indices) {
        x[i] = exp(x[i] - highest)
        total += x[i]
    }
    for (i in x.indices) x[i] /= total
}

internal fun normalize(x: FloatArray, offset: Int, size: Int, scale: Float) {
    var squares = 0f
    for (i in offset until offset + size) squares += x[i] * x[i]
    val factor = scale / max(sqrt(squares), 1e-12f)
    for (i in offset until offset + size) x[i] *= factor
}
