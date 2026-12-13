package com.lifecyclebot.engine.cortex

/**
 * A private scratch buffer per detached checkpoint. Keep the existing sparse voter order,
 * nulls and six significant digits for pending data. Graded/reversible traces keep full
 * precision, including non-default edges and the three trailing lane scales.
 * No JSONObject trees of boxed numbers, and no live assessment escapes the capture lock.
 */
internal class PendingVectors9497 {
    private val ids = StringBuilder()
    private val raw = StringBuilder()
    private val predictions = StringBuilder()
    private val wins = StringBuilder()
    private val edges = StringBuilder()
    private val row = StringBuilder()

    class Revision(val scales: DoubleArray?, val scoreAt: IntArray?)
    private val scalesOut = StringBuilder()
    private val scores = StringBuilder()

    fun encode(
        metadata: String, dictionary: MutableMap<String, Int>,
        names: List<String>, values: DoubleArray, predicted: DoubleArray?, pWins: DoubleArray?,
        frozen: List<DoubleArray>, revision: Revision? = null, reference: (String) -> DoubleArray?
    ): String {
        require(metadata.length >= 2 && metadata.first() == '{' && metadata.last() == '}')
        ids.setLength(0)
        raw.setLength(0)
        predictions.setLength(0)
        wins.setLength(0)
        edges.setLength(0)
        row.setLength(0)
        scalesOut.setLength(0)
        scores.setLength(0)
        val pending = revision == null
        for (i in 0 until minOf(names.size, values.size)) {
            val value = values[i]
            if (!value.isFinite()) continue
            if (ids.isNotEmpty()) {
                ids.append(',')
                raw.append(',')
                predictions.append(',')
                wins.append(',')
                edges.append(',')
                if (!pending) scores.append(',')
            }
            val id = names[i]
            ids.append(dictionary.getOrPut(id) { dictionary.size })
            raw.number(value, pending)
            predictions.number(if (predicted != null && i < predicted.size) predicted[i] else Double.NaN, pending)
            wins.number(if (pWins != null && i < pWins.size) pWins[i] else Double.NaN, pending)
            if (revision != null) {
                scores.append(revision.scoreAt?.getOrNull(i) ?: -1)
                repeat(4) { scale(revision.scales, i * 4 + it) }
            }
            val e = frozen.getOrNull(i)
            if (e != null && reference(id)?.contentEquals(e) == true) {
                edges.append("null")
            } else {
                edges.append('[')
                if (e != null) for (j in e.indices) {
                    if (j != 0) edges.append(',')
                    edges.number(e[j], pending)
                }
                edges.append(']')
            }
        }
        row.append(metadata, 0, metadata.length - 1)
        if (metadata.length > 2) row.append(',')
        row.append("\"i\":[").append(ids).append("],\"x\":[").append(raw)
        if (revision == null) {
            row.append("],\"pr8076\":[").append(predictions).append("],\"pw8076\":[").append(wins)
        } else {
            repeat(3) { scale(revision.scales, names.size * 4 + it) }
            row.append("],\"pr\":[").append(predictions).append("],\"pw\":[").append(wins)
                .append("],\"sc\":[").append(scores).append("],\"rs\":[").append(scalesOut)
        }
        return row.append("],\"ee8372\":[").append(edges).append("]}").toString()
    }

    private fun scale(source: DoubleArray?, index: Int) {
        if (scalesOut.isNotEmpty()) scalesOut.append(',')
        scalesOut.number(if (source != null && index < source.size) source[index] else Double.NaN, false)
    }

    private fun StringBuilder.number(v: Double, pending: Boolean) {
        if (!v.isFinite()) {
            append("null")
            return
        }
        if (!pending) {
            append(v)
            return
        }
        val rounded = compact(v)
        // Write small integral values without decimal suffix. Double.toString preserves
        // subnormals and exponents without locale formatting or truncating large values.
        if (rounded == rounded.toInt().toDouble()) append(rounded.toInt()) else append(rounded)
    }

    companion object {
        private val scales = DoubleArray(25) { Math.pow(10.0, (17 - it).toDouble()) }

        fun compact(v: Double): Double {
            if (v == 0.0) return 0.0
            val mag = kotlin.math.floor(kotlin.math.log10(kotlin.math.abs(v))).toInt()
            if (mag !in -12..12) return v
            val scale = scales[mag + 12]
            val r = Math.round(v * scale) / scale
            return if (r.isFinite()) r else v
        }
    }
}
