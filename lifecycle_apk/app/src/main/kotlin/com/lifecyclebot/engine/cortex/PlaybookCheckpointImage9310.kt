package com.lifecyclebot.engine.cortex

/** Detached values only. Building JSON text cannot call a live model or acquire its monitor. */
internal class PlaybookCheckpointImage9310(
    private val books: Map<String, Map<String, CortexLedger7885.Stat>>,
    private val grades: List<Grade>,
    private val timing: Map<String, Map<String, CortexLedger7885.Stat>>,
    private val outcomes: List<Outcome>,
    private val episodes: LaneSetupEpisodes8372.FrozenSnapshot9310,
    private val pending: List<Pair<String, Pair<String, String>>>,
) {
    data class Grade(val key: String, val lane: String, val atMs: Long, val net: Double, val gross: Double,
                     val stamps: Map<String, Double>)
    data class Outcome(val key: String, val n: Double, val sum: Double, val wins: Double)

    fun booksText(timingKey: String, sizeHint: Int = 65_536): String {
        val out = StringBuilder(sizeHint.coerceIn(1_024, 96 * 1024 * 1024))
        out.append('{')
        books.forEach { (lane, stats) ->
            SnapshotEncoding9310.quote(out, lane); out.append(':')
            appendBook(out, stats); out.append(',')
        }
        out.append("\"_grades8077\":[")
        var first = true
        // Preserve the old cap-before-validity behavior and descending decision-time order.
        grades.sortedByDescending { it.atMs }.take(600).forEach { g ->
            if (!g.net.isFinite()) return@forEach
            if (!first) out.append(','); first = false
            out.append("{\"k\":"); SnapshotEncoding9310.quote(out, g.key)
            out.append(",\"l\":"); SnapshotEncoding9310.quote(out, g.lane)
            out.append(",\"at\":").append(g.atMs).append(",\"n\":")
            SnapshotEncoding9310.number(out, g.net)
            out.append(",\"g\":"); SnapshotEncoding9310.nullableNumber(out, g.gross)
            out.append(",\"s\":{")
            var firstStamp = true
            g.stamps.forEach { (id, stamp) ->
                if (stamp.isFinite()) {
                    if (!firstStamp) out.append(','); firstStamp = false
                    SnapshotEncoding9310.quote(out, id); out.append(':'); SnapshotEncoding9310.number(out, stamp)
                }
            }
            out.append("}}")
        }
        out.append("],"); SnapshotEncoding9310.quote(out, timingKey); out.append(":{")
        timing.entries.forEachIndexed { i, (lane, stats) ->
            if (i > 0) out.append(',')
            SnapshotEncoding9310.quote(out, lane); out.append(':'); appendBook(out, stats)
        }
        out.append("},\"_outcomeFwd8085\":{")
        first = true
        outcomes.forEach { o ->
            if (o.n > 0.0 && o.sum.isFinite()) {
                if (!first) out.append(','); first = false
                SnapshotEncoding9310.quote(out, o.key); out.append(":\"")
                out.append(o.n).append(',').append(o.sum).append(',').append(o.wins).append('"')
            }
        }
        return out.append("}}").toString()
    }

    fun episodesText(sizeHint: Int = 65_536): String = episodes.jsonText(sizeHint)

    fun pendingText(): String = buildString {
        append('{')
        pending.forEachIndexed { i, (key, value) ->
            if (i > 0) append(',')
            SnapshotEncoding9310.quote(this, key); append(':')
            // V5.0.9650 — avoid allocating "${value.first}|${value.second}" when values need no JSON escaping.
            val a = value.first; val b = value.second
            if (needsNoJsonEscape9650(a) && needsNoJsonEscape9650(b)) {
                append('"').append(a).append('|').append(b).append('"')
            } else {
                SnapshotEncoding9310.quote(this, "$a|$b")
            }
        }
        append('}')
    }

    private fun needsNoJsonEscape9650(s: String): Boolean {
        for (i in 0 until s.length) {
            val c = s[i]
            if (c < ' ' || c == '"' || c == '\\') return false
        }
        return true
    }

    private fun appendBook(out: StringBuilder, stats: Map<String, CortexLedger7885.Stat>) {
        out.append('{')
        stats.entries.forEachIndexed { i, (key, stat) ->
            if (i > 0) out.append(',')
            SnapshotEncoding9310.quote(out, key)
            // V5.0.9650 — stream directly via appendEnc9449 (digits, '.', '-', 'E', ',', '_', letters; never needs escaping).
            out.append(":\""); stat.appendEnc9449(out); out.append('"')
        }
        out.append('}')
    }
}
