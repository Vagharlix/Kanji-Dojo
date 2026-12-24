package ua.syt0r.kanji.core.srs.rwkv

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Compact copy of a card's or a note's state, about a third of its size in memory: 8 bit
 * integers with one scale per row for the matrices, half precision for the other values.
 */
internal class RwkvStatePacking(private val layout: RwkvStateLayout) {

    private val rowSize = layout.headSize
    private val rows = layout.matrixSize / rowSize

    val packedSize: Int = (0 until layout.layers).sumOf { layer ->
        val vectors = if (layout.hasChannelMixer[layer]) 2 else 1
        vectors * layout.width * 2 + layout.matrixSize + rows * 4
    }

    fun pack(state: FloatArray): ByteArray {
        val writer = LittleEndianWriter(packedSize)
        for (layer in 0 until layout.layers) {
            packVector(state, layout.shiftOffsets[layer], writer)
            for (row in 0 until rows) {
                packRow(state, layout.matrixOffsets[layer] + row * rowSize, writer)
            }
            if (layout.hasChannelMixer[layer]) {
                packVector(state, layout.channelShiftOffsets[layer], writer)
            }
        }
        return writer.bytes
    }

    fun unpack(packed: ByteArray, target: FloatArray) {
        val reader = LittleEndianReader(packed)

        fun unpackVector(offset: Int) {
            for (i in offset until offset + layout.width) target[i] = halfToFloat(reader.short())
        }

        for (layer in 0 until layout.layers) {
            unpackVector(layout.shiftOffsets[layer])
            for (row in 0 until rows) {
                val offset = layout.matrixOffsets[layer] + row * rowSize
                val scale = reader.float()
                for (i in 0 until rowSize) {
                    target[offset + i] = reader.byte().toByte() * scale
                }
            }
            if (layout.hasChannelMixer[layer]) unpackVector(layout.channelShiftOffsets[layer])
        }
    }

    private fun packVector(state: FloatArray, offset: Int, writer: LittleEndianWriter) {
        for (i in offset until offset + layout.width) writer.short(floatToHalf(state[i]))
    }

    private fun packRow(state: FloatArray, offset: Int, writer: LittleEndianWriter) {
        var highest = 0f
        for (i in offset until offset + rowSize) highest = max(highest, abs(state[i]))
        val scale = if (highest == 0f) 1f else highest / 127
        writer.int(scale.toRawBits())
        for (i in offset until offset + rowSize) {
            writer.byte(kotlin.math.round(state[i] / scale).roundToInt().coerceIn(-127, 127))
        }
    }

}

/** Fixed size counterpart of [LittleEndianReader]. */
internal class LittleEndianWriter(size: Int) {

    val bytes = ByteArray(size)
    private var position = 0

    fun byte(value: Int) {
        bytes[position++] = value.toByte()
    }

    fun short(value: Int) {
        byte(value)
        byte(value shr 8)
    }

    fun int(value: Int) {
        short(value)
        short(value shr 16)
    }

}

/** IEEE half precision, rounded to the nearest value (ties to even). */
internal fun floatToHalf(value: Float): Int {
    val bits = value.toRawBits()
    val sign = (bits ushr 16) and 0x8000
    val magnitude = bits and 0x7FFFFFFF
    return when {
        magnitude > 0x7F800000 -> sign or 0x7E00
        magnitude >= 0x47800000 -> sign or 0x7C00
        magnitude < 0x33000000 -> sign
        magnitude < 0x38800000 -> {
            val mantissa = (magnitude and 0x7FFFFF) or 0x800000
            sign or roundedShift(mantissa, 126 - (magnitude ushr 23))
        }

        else -> sign or roundedShift(magnitude - 0x38000000, 13)
    }
}

private fun roundedShift(value: Int, shift: Int): Int {
    val result = value ushr shift
    val remainder = value and ((1 shl shift) - 1)
    val halfway = 1 shl (shift - 1)
    return when {
        remainder > halfway || (remainder == halfway && result and 1 == 1) -> result + 1
        else -> result
    }
}

internal fun halfToFloat(half: Int): Float {
    val sign = (half and 0x8000) shl 16
    val exponent = (half ushr 10) and 0x1F
    val mantissa = half and 0x3FF
    return when (exponent) {
        0 -> {
            val value = mantissa * SMALLEST_HALF
            if (sign != 0) -value else value
        }

        31 -> Float.fromBits(sign or 0x7F800000 or (mantissa shl 13))
        else -> Float.fromBits(sign or ((exponent + 112) shl 23) or (mantissa shl 13))
    }
}

/** 2^-24 */
private const val SMALLEST_HALF = 5.9604645e-8f
