package com.lifecyclebot.engine.truth

/** Owns the path-label basis only. Original unversioned research totals remain read-only legacy evidence. */
internal object PerCoinPathStore9308 {
    private const val HEADER = "PER_COIN_PATHS_9308_V1"
    private const val MAX_SIDES = 10_000

    fun encode(sides: Map<String, EdgeTruth9248.Side9248>): String {
        val rows = sides.entries.map { (key, side) -> synchronized(side) { "$key,${side.n},${side.sum},${side.sumSq}\n" } }
        require(rows.size <= MAX_SIDES) { "path-side capacity exceeded" }
        return "$HEADER\nbasis=${EdgeTruth9248.PATH_BASIS_9308}\ncount=${rows.size}\n" + rows.joinToString("")
    }

    fun decode(text: String): Map<String, EdgeTruth9248.Side9248>? {
        val rows = text.lineSequence().iterator()
        if (!rows.hasNext() || rows.next() != HEADER || !rows.hasNext() || rows.next() != "basis=${EdgeTruth9248.PATH_BASIS_9308}") return null
        if (!rows.hasNext()) return null
        val count = rows.next().takeIf { it.startsWith("count=") }?.removePrefix("count=")?.toIntOrNull()?.takeIf { it in 0..MAX_SIDES } ?: return null
        val sides = LinkedHashMap<String, EdgeTruth9248.Side9248>()
        repeat(count) {
            if (!rows.hasNext() || !addRow(rows.next(), sides)) return null
        }
        while (rows.hasNext()) if (rows.next().isNotBlank()) return null
        return sides
    }

    fun decodeLegacy(text: String): Map<String, EdgeTruth9248.Side9248>? {
        val sides = LinkedHashMap<String, EdgeTruth9248.Side9248>()
        for (row in text.lineSequence()) {
            if (row.isBlank()) continue
            if (sides.size >= MAX_SIDES || !addRow(row, sides)) return null
        }
        return sides
    }

    private fun addRow(row: String, sides: MutableMap<String, EdgeTruth9248.Side9248>): Boolean {
        val columns = row.split(',')
        if (columns.size != 4 || columns[0].isBlank() || columns[0].length > 256 || sides.containsKey(columns[0])) return false
        val n = columns[1].toLongOrNull()?.takeIf { it >= 0L } ?: return false
        val sum = columns[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return false
        val sumSq = columns[3].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return false
        if (n == 0L && (sum != 0.0 || sumSq != 0.0)) return false
        if (n > 0L) {
            val minimum = (sum / n) * sum
            if (!minimum.isFinite() || sumSq + maxOf(1e-8, kotlin.math.abs(minimum) * 1e-10) < minimum) return false
        }
        sides[columns[0]] = EdgeTruth9248.Side9248(n, sum, sumSq)
        return true
    }
}
