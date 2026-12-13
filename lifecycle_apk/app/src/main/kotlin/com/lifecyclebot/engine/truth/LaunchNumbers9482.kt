package com.lifecyclebot.engine.truth

/** Decode the fixed-width numeric vectors written by encode9073 directly
 * into primitive arrays. Preserve the old missing-value convention. */
internal object LaunchNumbers9482 {
    fun read(csv: String, width: Int): DoubleArray? {
        val result = DoubleArray(width)
        var start = 0
        for (i in result.indices) {
            val comma = csv.indexOf(',', start)
            if ((comma == -1) != (i == result.lastIndex)) return null
            val end = if (comma < 0) csv.length else comma
            val value = csv.substring(start, end)
            result[i] = when (value) {
                "", "NaN" -> Double.NaN
                "0.0" -> 0.0
                "1.0" -> 1.0
                else -> try { java.lang.Double.parseDouble(value) } catch (_: NumberFormatException) { Double.NaN }
            }
            start = end + 1
        }
        return result
    }
}
