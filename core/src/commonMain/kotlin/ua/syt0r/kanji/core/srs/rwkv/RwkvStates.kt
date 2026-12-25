package ua.syt0r.kanji.core.srs.rwkv

/** The five recurrent streams of the model, in the order used by the weights file. */
object RwkvStream {
    const val Card = 0
    const val Deck = 1
    const val Note = 2
    const val Preset = 3
    const val User = 4
    const val Count = 5
}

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
