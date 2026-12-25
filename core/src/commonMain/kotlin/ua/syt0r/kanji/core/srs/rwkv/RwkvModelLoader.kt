package ua.syt0r.kanji.core.srs.rwkv

private const val MAX_LAYERS = 16

internal class RwkvModelLoader(private val tensors: Map<String, RwkvTensor>) {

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

    private fun block(stream: Int, layer: Int, width: Int, heads: Int): RwkvBlock {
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
            RwkvChannelMixer(
                norm = norm("$channel.layer_norm", width),
                lerp = vector("$channel.lerp_k", width),
                key = key,
                value = linear("$channel.W_v", key.outputs, width)
            )
        } else {
            null
        }

        return RwkvBlock(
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
