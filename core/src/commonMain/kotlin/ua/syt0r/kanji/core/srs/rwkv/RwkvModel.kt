package ua.syt0r.kanji.core.srs.rwkv

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/** The five recurrent streams of the model, in the order used by the weights file. */
object RwkvStream {
    const val Card = 0
    const val Deck = 1
    const val Note = 2
    const val Preset = 3
    const val User = 4
    const val Count = 5
}

const val RWKV_FEATURES_COUNT = 92

/** Position of the parts of one entity's state inside a flat array, for one stream. */
class RwkvStateLayout(
    val width: Int,
    val heads: Int,
    val headSize: Int,
    val hasChannelMixer: BooleanArray
) {

    val layers: Int = hasChannelMixer.size
    val matrixSize: Int = heads * headSize * headSize

    val shiftOffsets = IntArray(layers)
    val matrixOffsets = IntArray(layers)
    val channelShiftOffsets = IntArray(layers)
    val size: Int

    init {
        var offset = 0
        for (layer in 0 until layers) {
            shiftOffsets[layer] = offset
            offset += width
            matrixOffsets[layer] = offset
            offset += matrixSize
            if (hasChannelMixer[layer]) {
                channelShiftOffsets[layer] = offset
                offset += width
            } else {
                channelShiftOffsets[layer] = -1
            }
        }
        size = offset
    }

}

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

/**
 * Recurrent form of the "Small" and "Tiny" RWKV schedulers. Layer counts, optional channel mixers
 * and sizes are read from the weights. Instances are immutable and can be shared between threads,
 * each thread needs its own [Workspace].
 * Origine de l'architecture et licence : THIRD_PARTY_NOTICES.md.
 */
class RwkvModel private constructor(
    private val inputHidden: Linear,
    private val inputNorm: Norm,
    private val inputOutput: Linear,
    private val blocks: Array<Array<Block>>,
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
        block: Block,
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

    private class ChannelMixer(
        val norm: Norm,
        val lerp: FloatArray,
        val key: Linear,
        val value: Linear
    )

    private class Block(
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
        val channelMixer: ChannelMixer?
    ) {
        val maxRank = listOfNotNull(valueMixDown, rateDown, decayDown, gateDown)
            .maxOf { it.outputs }
        val channelWidth = channelMixer?.key?.outputs ?: 0
    }

    companion object {

        private const val IGNORED_FEATURE = 22
        private const val GROUP_NORM_EPSILON = 6.4e-4f
        private const val DECAY_SCALE = 0.60653066f
        private const val MAX_LAYERS = 16

        /** @throws RwkvInvalidModelException when the file is damaged or another architecture */
        fun load(bytes: ByteArray): RwkvModel = Loader(RwkvWeights.parse(bytes)).load()

        private class Loader(private val tensors: Map<String, RwkvTensor>) {

            fun load(): RwkvModel {
                val width = tensor("features2card.3.weight").rows
                val bonus = tensor("rwkv_modules.0.blocks.0.time_mixer.bonus")
                if (bonus.dims.size != 4) unsupported("bonus")
                val heads = bonus.dims[2]
                val headSize = bonus.dims[3]
                if (heads * headSize != width) unsupported("head size")

                val inputHidden = linear("features2card.0", inputs = RWKV_FEATURES_COUNT)
                val inputOutput = linear("features2card.3", inputHidden.outputs, width)
                val blocks = Array(RwkvStream.Count) { stream ->
                    val layers = (0 until MAX_LAYERS).takeWhile {
                        "rwkv_modules.$stream.blocks.$it.time_mixer.layer_norm.weight" in tensors
                    }
                    if (layers.isEmpty()) unsupported("stream $stream")
                    Array(layers.size) { block(stream, it, width, heads) }
                }
                val curveHidden = linear("head_w.0", width)
                val curveProjection = linear("head_w.4", curveHidden.outputs)
                val curveWeights = curveHead("gru_w", curveProjection.outputs)
                val ratingHidden = linear("head_p.0", width)

                return RwkvModel(
                    inputHidden = inputHidden,
                    inputNorm = norm("features2card.2", inputHidden.outputs),
                    inputOutput = inputOutput,
                    blocks = blocks,
                    outputNorm = norm("prehead_norm", width),
                    curveHidden = curveHidden,
                    curveNorm = norm("head_w.2", curveHidden.outputs),
                    curveProjection = curveProjection,
                    curveWeights = curveWeights,
                    curveScales = curveHead("gru_s", curveProjection.outputs, curveWeights.outputs),
                    curveDecays = curveHead("gru_d", curveProjection.outputs, curveWeights.outputs),
                    ratingHidden = ratingHidden,
                    ratingOutput = linear("p_linear", ratingHidden.outputs, 4),
                    layouts = Array(RwkvStream.Count) { stream ->
                        RwkvStateLayout(
                            width = width,
                            heads = heads,
                            headSize = headSize,
                            hasChannelMixer = BooleanArray(blocks[stream].size) {
                                blocks[stream][it].channelMixer != null
                            }
                        )
                    }
                )
            }

            private fun block(stream: Int, layer: Int, width: Int, heads: Int): Block {
                val time = "rwkv_modules.$stream.blocks.$layer.time_mixer"
                val channel = "rwkv_modules.$stream.blocks.$layer.channel_mixer"

                val valueMixDown = if (layer == 0) null else linear("$time.v_lora_simple.A", width)
                val rateDown = linear("$time.a_lora_simple.A", width)
                val decayDown = linear("$time.d_lora_mlp.A", width)
                val gateDown = linear("$time.lora_A_g", width)

                // Layers without a channel mixer keep 1x1 placeholders in the file
                val hasChannelMixer = tensor("$channel.W_k.weight").cols == width
                val channelMixer = if (hasChannelMixer) {
                    val key = linear("$channel.W_k", width)
                    ChannelMixer(
                        norm = norm("$channel.layer_norm", width),
                        lerp = vector("$channel.lerp_k", width),
                        key = key,
                        value = linear("$channel.W_v", key.outputs, width)
                    )
                } else {
                    null
                }

                return Block(
                    norm = norm("$time.layer_norm", width),
                    lerp = vector("$time.rkvdag_lerp", width * 8),
                    receptance = linear("$time.W_r", width, width),
                    key = linear("$time.W_k", width, width),
                    value = linear("$time.W_v", width, width),
                    output = linear("$time.W_o", width, width),
                    keyScale = linear("$time.k_scale_linear", width, heads),
                    valueScale = linear("$time.v_scale_linear", width, heads),
                    valueMixDown = valueMixDown,
                    valueMixUp = valueMixDown
                        ?.let { linear("$time.v_lora_simple.B_and_lamb", it.outputs, width) },
                    rateDown = rateDown,
                    rateUp = linear("$time.a_lora_simple.B_and_lamb", rateDown.outputs, width),
                    decayDown = decayDown,
                    decayUp = linear("$time.d_lora_mlp.B_and_lamb", decayDown.outputs, width),
                    gateDown = gateDown,
                    gateUp = linear("$time.lora_B_g", gateDown.outputs, width),
                    groupNorm = norm("$time.out_group_norm", width),
                    bonus = vector("$time.bonus", width),
                    channelMixer = channelMixer
                )
            }

            private fun tensor(name: String): RwkvTensor = tensors[name] ?: unsupported(name)

            private fun linear(name: String, inputs: Int, outputs: Int? = null): Linear =
                matrix("$name.weight", "$name.bias", inputs, outputs)

            private fun curveHead(name: String, inputs: Int, outputs: Int? = null): Linear =
                matrix("${name}_weight", "${name}_bias", inputs, outputs)

            private fun matrix(
                weightName: String,
                biasName: String,
                inputs: Int,
                outputs: Int?
            ): Linear {
                val weight = tensor(weightName)
                if (weight.dims.size != 2 || weight.cols != inputs) unsupported(weightName)
                if (outputs != null && weight.rows != outputs) unsupported(weightName)
                val bias = tensors[biasName]?.values
                if (bias != null && bias.size != weight.rows) unsupported(biasName)
                return Linear(weight.columns, bias, weight.rows, inputs)
            }

            private fun norm(name: String, size: Int) =
                Norm(vector("$name.weight", size), vector("$name.bias", size))

            private fun vector(name: String, size: Int): FloatArray = tensor(name).values
                .also { if (it.size != size) unsupported(name) }

            private fun unsupported(name: String): Nothing =
                throw RwkvInvalidModelException("Unsupported model architecture: $name")

        }

        private fun sigmoid(x: Float): Float = 1f / (1f + exp(-x))

        private fun sigmoid(x: FloatArray) {
            for (i in x.indices) x[i] = sigmoid(x[i])
        }

        private fun silu(x: FloatArray) {
            for (i in x.indices) x[i] *= sigmoid(x[i])
        }

        private fun relu(x: FloatArray) {
            for (i in x.indices) x[i] = max(x[i], 0f)
        }

        private fun softmax(x: FloatArray) {
            var highest = x[0]
            for (value in x) highest = max(highest, value)
            var total = 0f
            for (i in x.indices) {
                x[i] = exp(x[i] - highest)
                total += x[i]
            }
            for (i in x.indices) x[i] /= total
        }

        private fun normalize(x: FloatArray, offset: Int, size: Int, scale: Float) {
            var squares = 0f
            for (i in offset until offset + size) squares += x[i] * x[i]
            val factor = scale / max(sqrt(squares), 1e-12f)
            for (i in offset until offset + size) x[i] *= factor
        }

    }

}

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
