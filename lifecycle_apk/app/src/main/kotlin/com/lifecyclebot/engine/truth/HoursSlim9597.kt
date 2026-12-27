package com.lifecyclebot.engine.truth

import java.io.File

/**
 * V5.0.9596 §AN_HOURS_FILE_SMALL_ENOUGH_TO_SEND — owner, 17 Dec: "we have data to hours yeah not 15 minutes"; "everything
 * needs that"; "I cant send it its too big". The research rows (ResearchRows8877: each decision's 1 h / 4 h / 24 h read, peak,
 * low, end, verdict) carry nested diagnostics that make the file too large to upload. This writes the same rows with only
 * the fields a per-coin replay over hours reads. Nothing is pooled, averaged or dropped: one output line per input row that
 * parses and names a coin and a time. A record only; no decision reads it.
 */
object HoursSlim9597 {
    private val NUMBERS = arrayOf("t", "horizonMs", "mcap", "liq", "cost", "net", "gross", "peakPct", "heldPeakPct", "minPct",
        "age", "pred", "v3", "observationMs9480")
    private val TEXTS = arrayOf("lane", "stage", "setup", "quality9043", "witness9075", "verdict9075", "mkt9107", "mode9347",
        "pathKind9050", "originalReason9043", "clockBasis9480", "labelRecipeOrigin9043")

    /** Pure: the slim form of one research row, or null when the line is not a row (no coin, no time, not JSON). */
    fun slimLine9597(line: String): String? {
        val o = try { org.json.JSONObject(line) } catch (_: Throwable) { return null }
        val mint = o.optString("mint", "")
        if (mint.isEmpty() || !o.has("t") || o.isNull("t")) return null
        val out = org.json.JSONObject()
        out.put("mint", mint)   // the full, case-sensitive mint: never shortened
        for (k in NUMBERS) if (o.has(k) && !o.isNull(k)) out.put(k, o.get(k))
        // Keep the writer's clock and recipe provenance. Older rows cannot recover absent fields.
        for (k in TEXTS) {
            val value = o.opt(k) as? String ?: continue
            if (value.isNotEmpty()) out.put(k, value)
        }
        (o.opt("reason") as? String)?.takeIf { it.isNotEmpty() }?.let { out.put("reason", it.take(80)) }
        // optBoolean defaults unreadable values to false, which looks like an observed refusal.
        when (val value = o.opt("admitted")) {
            is Boolean -> out.put("admitted", value)
            is String -> if (value.equals("true", true) || value.equals("false", true)) {
                out.put("admitted", value.equals("true", true))
            }
        }
        o.optJSONObject("path9013")?.let { out.put("path9013", it) }   // dip before the peak, seconds to the peak, giveback
        return out.toString()
    }

    /** [src]'s rows in slim form in a new file under [dir]; null when nothing could be written. Reads one line at a time. */
    fun export9597(src: File, dir: File): File? {
        if (!src.exists()) return null
        val out = File.createTempFile("hours_9597_", ".jsonl", dir)
        var rows = 0L
        try {
            out.bufferedWriter().use { w ->
                src.bufferedReader().use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        val slim = slimLine9597(line) ?: continue
                        w.write(slim); w.newLine(); rows++
                    }
                }
            }
        } catch (_: Throwable) { out.delete(); return null }
        if (rows == 0L) { out.delete(); return null }
        return out
    }

    const val RUNNER_TRACE_9719 = "RUNNER_TRACE_8144"
    const val RUNNER_CHART_9719 = "RUNNER_CHART_9521"

    /** Pure: one record of another store as a line of the hours file: its [kind] and the record unchanged. Null when it is not a JSON object. */
    internal fun tagged9719(kind: String, line: String): String? {
        val o = try { org.json.JSONObject(line) } catch (_: Throwable) { return null }
        return org.json.JSONObject().put("kind9719", kind).put("row", o).toString()
    }

    /**
     * V5.0.9719 — the hours file says a lane said yes to a coin and not which later step stopped it, nor how its price moved
     * second by second. The phone keeps both ([RUNNER_TRACE_9719]: every lane's verdict, the binding refusal and the downstream
     * stop of each 4x coin, never exported before; [RUNNER_CHART_9719]: the kept price paths, a separate file). Both ride at
     * the end of the one file the owner uploads. Returns the lines added to [hours]; [src] is read one line at a time.
     */
    fun append9719(hours: File, kind: String, src: File?): Int {
        if (src == null || !src.exists()) return 0
        var n = 0
        java.io.FileOutputStream(hours, true).bufferedWriter().use { w ->
            src.bufferedReader().use { r ->
                while (true) {
                    val line = tagged9719(kind, r.readLine() ?: break) ?: continue
                    w.write(line); w.newLine(); n++
                }
            }
        }
        return n
    }
}
