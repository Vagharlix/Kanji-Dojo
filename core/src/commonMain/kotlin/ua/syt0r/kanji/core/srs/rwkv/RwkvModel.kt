package ua.syt0r.kanji.core.srs.rwkv

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

const val RWKV_FEATURES_COUNT = 92

/**
 * Recurrent form of the "Small" and "Tiny" RWKV schedulers. Layer counts, optional channel mixers
 * and sizes are read from the weights. Instances are immutable and can be shared between threads,
 * each thread needs its own [Workspace].
 * Origine de l'architecture et licence : THIRD_PARTY_NOTICES.md.
 */
class RwkvModel internal constructor(
    private val inputHidden: Linear,
    private val inputNorm: Norm,
    private val inputOutput: Linear,
    private val blocks: Array<Array<RwkvBlock>>,
    private val outputNorm: Norm,
    private val curveHidden: Linear,
    private val curveNorm: Norm,
    private val curveProjection: Linear,
    private val curveWeights: Linear,
    private val curveScales: Linear,
    private val curveDecays: Linear,
    private val ratingHidden: Linear,
    private val ratingOutput: Linear,
    val layouts: Array<RwkvStateLayout>
) {

    private val width = inputOutput.outputs
    private val heads = layouts[0].heads
    private val headSize = layouts[0].headSize
    val curveSize = curveWeights.outputs * 3

    /** Pairs of (stream, layer): the first layer of each stream, then the second ones, ... */
    private val schedule: IntArray = buildList {
        for (layer in 0 until layouts.maxOf { it.layers }) {
            for (stream in 0 until RwkvStream.Count) {
                if (layer < layouts[stream].layers) {
                    add(stream)
                    add(layer)
                }
            }
        }
    }.toIntArray()

    /** Reusable buffers for one thread, so that a prediction allocates nothing. */
    inner class Workspace {
        internal val input = FloatArray(RWKV_FEATURES_COUNT)
        internal val hidden = FloatArray(inputHidden.outputs)
        internal val hiddenNormalized = FloatArray(inputHidden.outputs)
        internal val x = FloatArray(width)
        internal val normalized = FloatArray(width)
        internal val mixed = FloatArray(width)
        internal val receptance = FloatArray(width)
        internal val key = FloatArray(width)
        internal val value = FloatArray(width)
        internal val valueMix = FloatArray(width)
        internal val rate = FloatArray(width)
        internal val gate = FloatArray(width)
        internal val decay = FloatArray(width)
        internal val attention = FloatArray(width)
        internal val projected = FloatArray(width)
        internal val bonus = FloatArray(width)
        internal val keyScale = FloatArray(heads)
        internal val valueScale = FloatArray(heads)
        internal val small = FloatArray(blocks.maxOf { it.maxOf { block -> block.maxRank } })
        internal val channel = FloatArray(blocks.maxOf { it.maxOf { block -> block.channelWidth } })
        internal val zeroMatrix = FloatArray(heads * headSize * headSize)
        internal val firstLayerValues = Array(RwkvStream.Count) { FloatArray(width) }
        internal val curveHiddenValues = FloatArray(curveHidden.outputs)
        internal val curveNormalized = FloatArray(curveHidden.outputs)
        internal val curveProjected = FloatArray(curveProjection.outputs)
        internal val curvePart = FloatArray(curveWeights.outputs)
        internal val ratingHiddenValues = FloatArray(ratingHidden.outputs)
    }

    /**
     * @param states current state of the card, deck, note, preset and user (see [RwkvStream]),
     * null for entities without reviews
     * @param newStates receives the states after this row, null to only ask for a prediction
     */
    fun step(
        features: FloatArray,
        states: Array<FloatArray?>,
        newStates: Array<FloatArray>?,
        workspace: Workspace,
        output: RwkvOutput,
        withCurve: Boolean
    ) {
        val w = workspace
        features.copyInto(w.input)
        w.input[IGNORED_FEATURE] = 0f

        inputHidden.apply(w.input, w.hidden)
        silu(w.hidden)
        inputNorm.apply(w.hidden, w.hiddenNormalized)
        inputOutput.apply(w.hiddenNormalized, w.x)
        silu(w.x)

        var i = 0
        while (i < schedule.size) {
            val stream = schedule[i]
            val layer = schedule[i + 1]
            runBlock(stream, layer, states[stream], newStates?.get(stream), w)
            i += 2
        }

        val x = w.normalized
        outputNorm.apply(w.x, x)

        if (withCurve) {
            curveHidden.apply(x, w.curveHiddenValues)
            relu(w.curveHiddenValues)
            curveNorm.apply(w.curveHiddenValues, w.curveNormalized)
            curveProjection.apply(w.curveNormalized, w.curveProjected)
            val count = curveWeights.outputs
            curveWeights.apply(w.curveProjected, w.curvePart)
            w.curvePart.copyInto(output.curve, 0)
            curveScales.apply(w.curveProjected, w.curvePart)
            w.curvePart.copyInto(output.curve, count)
            curveDecays.apply(w.curveProjected, w.curvePart)
            w.curvePart.copyInto(output.curve, count * 2)
        }

        ratingHidden.apply(x, w.ratingHiddenValues)
        relu(w.ratingHiddenValues)
        ratingOutput.apply(w.ratingHiddenValues, output.ratings)
        softmax(output.ratings)
    }

    private fun runBlock(
        stream: Int,
        layer: Int,
        state: FloatArray?,
        newState: FloatArray?,
        w: Workspace
    ) {
        val block = blocks[stream][layer]
        val layout = layouts[stream]
        val shiftOffset = layout.shiftOffsets[layer]
        val matrixOffset = layout.matrixOffsets[layer]

        val current = w.normalized
        block.norm.apply(w.x, current)

        // An entity without history uses the current row as its previous one
        val previous = state ?: current
        val previousOffset = if (state != null) shiftOffset else 0

        fun mix(index: Int): FloatArray {
            val lerp = block.lerp
            val lerpOffset = index * width
            val mixed = w.mixed
            for (j in 0 until width) {
                val a = current[j]
                mixed[j] = a + lerp[lerpOffset + j] * (previous[previousOffset + j] - a)
            }
            return mixed
        }

        block.receptance.apply(mix(0), w.receptance)
        block.key.apply(mix(1), w.key)

        val valueInput = mix(2)
        block.value.apply(valueInput, w.value)
        if (layer == 0) {
            w.value.copyInto(w.firstLayerValues[stream])
        } else {
            block.valueMixDown!!.apply(valueInput, w.small)
            block.valueMixUp!!.apply(w.small, w.valueMix)
            sigmoid(w.valueMix)
            val first = w.firstLayerValues[stream]
            for (j in 0 until width) w.value[j] += w.valueMix[j] * (first[j] - w.value[j])
        }

        block.decayDown.apply(mix(3), w.small)
        for (j in 0 until block.decayDown.outputs) w.small[j] = tanh(w.small[j])
        block.decayUp.apply(w.small, w.decay)
        // exp(-exp(-0.5 - softplus(-d))) = exp(-exp(-0.5) * sigmoid(d))
        for (j in 0 until width) w.decay[j] = exp(-DECAY_SCALE * sigmoid(w.decay[j]))

        block.rateDown.apply(mix(4), w.small)
        block.rateUp.apply(w.small, w.rate)
        sigmoid(w.rate)

        block.gateDown.apply(mix(5), w.small)
        for (j in 0 until block.gateDown.outputs) w.small[j] = sigmoid(w.small[j])
        block.gateUp.apply(w.small, w.gate)

        block.keyScale.apply(mix(6), w.keyScale)
        sigmoid(w.keyScale)
        block.valueScale.apply(mix(7), w.valueScale)
        sigmoid(w.valueScale)

        attention(
            block = block,
            matrix = state ?: w.zeroMatrix,
            matrixOffset = if (state != null) matrixOffset else 0,
            newMatrix = newState,
            newMatrixOffset = matrixOffset,
            w = w
        )

        block.output.apply(w.attention, w.projected)
        for (j in 0 until width) w.x[j] += w.projected[j]

        newState?.let { current.copyInto(it, shiftOffset) }

        val mixer = block.channelMixer ?: return
        val channelOffset = layout.channelShiftOffsets[layer]
        mixer.norm.apply(w.x, current)
        val previousChannel = state ?: current
        val previousChannelOffset = if (state != null) channelOffset else 0
        for (j in 0 until width) {
            val a = current[j]
            w.mixed[j] = a + mixer.lerp[j] * (previousChannel[previousChannelOffset + j] - a)
        }
        mixer.key.apply(w.mixed, w.channel)
        for (j in 0 until mixer.key.outputs) {
            val positive = max(w.channel[j], 0f)
            w.channel[j] = positive * positive
        }
        mixer.value.apply(w.channel, w.projected)
        for (j in 0 until width) w.x[j] += w.projected[j]
        newState?.let { current.copyInto(it, channelOffset) }
    }

    private fun attention(
        block: RwkvBlock,
        matrix: FloatArray,
        matrixOffset: Int,
        newMatrix: FloatArray?,
        newMatrixOffset: Int,
        w: Workspace
    ) {
        val key = w.key
        val value = w.value
        val receptance = w.receptance
        val rate = w.rate
        val decay = w.decay
        val result = w.attention
        val size = headSize

        for (head in 0 until heads) {
            val base = head * size
            normalize(key, base, size, w.keyScale[head])
            normalize(value, base, size, w.valueScale[head])

            // From here `rate` holds key * rate, and `mixed` holds decay * receptance
            val decayedReceptance = w.mixed
            var bonusScale = 0f
            var receptanceRate = 0f
            for (j in base until base + size) {
                rate[j] = key[j] * rate[j]
                bonusScale += receptance[j] * block.bonus[j] * rate[j]
                receptanceRate += receptance[j] * rate[j]
                decayedReceptance[j] = decay[j] * receptance[j]
            }

            for (p in 0 until size) {
                val row = (base + p) * size
                val source = matrixOffset + row - base
                var recalled = 0f
                var kept = 0f
                for (j in base until base + size) {
                    val cell = matrix[source + j]
                    recalled += cell * key[j]
                    kept += cell * decayedReceptance[j]
                }
                val cellValue = value[base + p]
                val correction = cellValue - recalled
                w.bonus[base + p] = bonusScale * cellValue
                result[base + p] = kept + correction * receptanceRate
                if (newMatrix != null) {
                    val target = newMatrixOffset + row - base
                    for (j in base until base + size) {
                        newMatrix[target + j] =
                            matrix[source + j] * decay[j] + correction * rate[j]
                    }
                }
            }

            var mean = 0f
            for (j in base until base + size) mean += result[j]
            mean /= size
            var variance = 0f
            for (j in base until base + size) {
                val difference = result[j] - mean
                variance += difference * difference
            }
            val scale = 1f / sqrt(variance / size + GROUP_NORM_EPSILON)
            for (j in base until base + size) {
                val normalized = (result[j] - mean) * scale
                result[j] = (normalized * block.groupNorm.weight[j] + block.groupNorm.bias[j] +
                        w.bonus[j]) * w.gate[j]
            }
        }
    }

    companion object {

        private const val IGNORED_FEATURE = 22
        private const val GROUP_NORM_EPSILON = 6.4e-4f
        private const val DECAY_SCALE = 0.60653066f

        /** @throws RwkvInvalidModelException when the file is damaged or another architecture */
        fun load(bytes: ByteArray): RwkvModel = RwkvModelLoader(RwkvWeights.parse(bytes)).load()

    }

}
