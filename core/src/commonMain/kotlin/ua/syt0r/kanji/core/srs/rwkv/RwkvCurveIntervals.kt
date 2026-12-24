package ua.syt0r.kanji.core.srs.rwkv

/**
 * Turns forgetting curves into intervals: the first moment the chance to recall the card falls
 * to the desired retention.
 */
object RwkvCurveIntervals {

    private const val SECONDS_PER_DAY = 86_400.0
    private const val SHORTEST_DAYS = 1.0 / SECONDS_PER_DAY
    private const val MAX_BISECTIONS = 60

    /** Growth between two points checked before refining, about 20 points per factor of 10 */
    private const val SEARCH_GROWTH = 1.12

    /**
     * @param curves one curve per answer, from Again to Easy
     * @param ordered makes sure that a better answer never gets a shorter interval, by averaging
     * curves that contradict each other
     * @return days, from one second to [maxDays], which is also used when it's never reached
     */
    fun intervals(
        curves: List<RwkvCurve>,
        desiredRetention: Double,
        maxDays: Double,
        ordered: Boolean
    ): List<Double> {

        fun margins(days: Double): DoubleArray {
            val margins = DoubleArray(curves.size) {
                curves[it].recall(days * SECONDS_PER_DAY) - desiredRetention
            }
            if (ordered) makeNonDecreasing(margins)
            return margins
        }

        val results = arrayOfNulls<Double>(curves.size)
        var previousDays = SHORTEST_DAYS
        val first = margins(previousDays)
        for (i in curves.indices) if (first[i] <= 0) results[i] = SHORTEST_DAYS

        while (results.any { it == null } && previousDays < maxDays) {
            val days = minOf(previousDays * SEARCH_GROWTH, maxDays)
            val current = margins(days)
            for (i in curves.indices) {
                if (results[i] == null && current[i] <= 0) {
                    results[i] = refine(previousDays, days) { margins(it)[i] }
                }
            }
            previousDays = days
        }
        return results.map { it ?: maxDays }
    }

    fun interval(curve: RwkvCurve, desiredRetention: Double, maxDays: Double): Double =
        intervals(listOf(curve), desiredRetention, maxDays, ordered = false).first()

    /** @param low has a positive margin, [high] doesn't */
    private inline fun refine(low: Double, high: Double, margin: (Double) -> Double): Double {
        var a = low
        var b = high
        var steps = 0
        while (steps++ < MAX_BISECTIONS && b - a > maxOf(SHORTEST_DAYS, b * 1e-6)) {
            val middle = (a + b) / 2
            if (margin(middle) > 0) a = middle else b = middle
        }
        return b
    }

    /** Pool adjacent violators: the closest non-decreasing values, in the least squares sense. */
    internal fun makeNonDecreasing(values: DoubleArray) {
        val sums = DoubleArray(values.size)
        val counts = IntArray(values.size)
        var blocks = 0
        for (value in values) {
            sums[blocks] = value
            counts[blocks] = 1
            blocks++
            while (blocks > 1 &&
                sums[blocks - 2] / counts[blocks - 2] > sums[blocks - 1] / counts[blocks - 1]
            ) {
                sums[blocks - 2] += sums[blocks - 1]
                counts[blocks - 2] += counts[blocks - 1]
                blocks--
            }
        }
        var index = 0
        for (block in 0 until blocks) {
            val mean = sums[block] / counts[block]
            repeat(counts[block]) { values[index++] = mean }
        }
    }

}
