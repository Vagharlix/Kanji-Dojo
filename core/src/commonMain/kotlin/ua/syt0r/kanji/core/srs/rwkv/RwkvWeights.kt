package ua.syt0r.kanji.core.srs.rwkv

class RwkvInvalidModelException(message: String) : Exception(message)

/** Matrix stored by column: [columns] holds `rows` values for input 0, then input 1, ... */
class RwkvTensor(val dims: IntArray, val values: FloatArray) {

    val rows: Int get() = dims[0]
    val cols: Int get() = values.size / dims[0]

    /** Column-major copy, so that `y = W x` is a sum of scaled columns. */
    val columns: FloatArray by lazy {
        val result = FloatArray(values.size)
        for (r in 0 until rows) for (c in 0 until cols) {
            result[c * rows + r] = values[r * cols + c]
        }
        result
    }

}

/**
 * Reader for `weights.f32.bin` files: magic, tensor count, then for each tensor its name, shape
 * and little-endian float32 values.
 */
object RwkvWeights {

    private const val MAGIC = "ARWKVWEIGHTS1"
    private const val MAX_TENSORS = 5_000
    private const val MAX_RANK = 4

    /** @throws RwkvInvalidModelException when the bytes aren't a valid weights file */
    fun parse(bytes: ByteArray): Map<String, RwkvTensor> {
        val reader = LittleEndianReader(bytes)
        try {
            if (reader.ascii(MAGIC.length) != MAGIC) {
                throw RwkvInvalidModelException("Not an RWKV f32 weights file")
            }
            val count = reader.int()
            if (count !in 1..MAX_TENSORS) throw RwkvInvalidModelException("Bad tensor count")
            val tensors = HashMap<String, RwkvTensor>(count * 2)
            repeat(count) {
                val name = reader.ascii(reader.short())
                val rank = reader.byte()
                if (rank !in 1..MAX_RANK) throw RwkvInvalidModelException("Bad rank of $name")
                val dims = IntArray(rank) { reader.int() }
                val size = dims.fold(1L) { acc, dim ->
                    if (dim <= 0) throw RwkvInvalidModelException("Bad shape of $name")
                    acc * dim
                }
                if (size * 4 > reader.remaining) throw RwkvInvalidModelException("Truncated file")
                tensors[name] = RwkvTensor(dims, FloatArray(size.toInt()) { reader.float() })
            }
            if (reader.remaining != 0) throw RwkvInvalidModelException("Unexpected trailing data")
            return tensors
        } catch (e: IndexOutOfBoundsException) {
            throw RwkvInvalidModelException("Truncated file")
        }
    }

}

class LittleEndianReader(private val bytes: ByteArray) {

    private var position = 0

    val remaining: Int get() = bytes.size - position

    fun byte(): Int = bytes[position++].toInt() and 0xFF
    fun short(): Int = byte() or (byte() shl 8)
    fun int(): Int = byte() or (byte() shl 8) or (byte() shl 16) or (byte() shl 24)
    fun float(): Float = Float.fromBits(int())

    fun ascii(length: Int): String {
        if (length > remaining) throw IndexOutOfBoundsException()
        return CharArray(length) { byte().toChar() }.concatToString()
    }

}
