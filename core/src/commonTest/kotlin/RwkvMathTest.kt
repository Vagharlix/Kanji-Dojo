import ua.syt0r.kanji.core.srs.rwkv.RwkvCurve
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurveIntervals
import ua.syt0r.kanji.core.srs.rwkv.sha256Hex
import ua.syt0r.kanji.core.srs.rwkv.floatToHalf
import ua.syt0r.kanji.core.srs.rwkv.halfToFloat
import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RwkvMathTest {

    /** One component, its recall is (1 + t / scale) ^ -decay */
    private fun curve(scaleDays: Double, decay: Double = 1.0) = RwkvCurve(
        floatArrayOf(0f, ln(scaleDays * 86400).toFloat(), ln(decay).toFloat())
    )

    @Test
    fun sha256() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc".encodeToByteArray())
        )
    }

    @Test
    fun halfFloats() {
        listOf(0f, 1f, -1f, 0.5f, 65504f, 6.1035156e-5f, 5.9604645e-8f, -0.333251953125f).forEach {
            assertEquals(it, halfToFloat(floatToHalf(it)))
        }
        listOf(0.1f, 3.14159f, -1234.5f, 1e-3f).forEach {
            assertTrue(abs(halfToFloat(floatToHalf(it)) - it) <= abs(it) * 0.0005f, "$it")
        }
        assertEquals(Float.POSITIVE_INFINITY, halfToFloat(floatToHalf(1e6f)))
    }

    @Test
    fun intervalReachesTheTarget() {
        listOf(0.01, 1.0, 50.0).forEach { scale ->
            val curve = curve(scale)
            val days = RwkvCurveIntervals.interval(curve, 0.9, 36500.0)
            // 1 / (1 + t / scale) = 0.9
            assertTrue(abs(days - scale / 9) < scale * 0.001, "$scale: $days")
        }
        assertEquals(100.0, RwkvCurveIntervals.interval(curve(1e6), 0.9, 100.0))
    }

    @Test
    fun answersCanBeOrdered() {
        val curves = listOf(curve(9.0), curve(90.0), curve(45.0), curve(180.0))
        val free = RwkvCurveIntervals.intervals(curves, 0.9, 36500.0, ordered = false)
        assertTrue(free[2] < free[1])
        val ordered = RwkvCurveIntervals.intervals(curves, 0.9, 36500.0, ordered = true)
        assertTrue(ordered.zipWithNext().all { (a, b) -> a <= b }, "$ordered")
        assertTrue(abs(ordered[0] - free[0]) < 0.001 && abs(ordered[3] - free[3]) < 0.01)
    }

}
