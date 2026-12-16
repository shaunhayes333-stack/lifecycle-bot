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
        "pathKind9050", "originalReason9043")

    /** Pure: the slim form of one research row, or null when the line is not a row (no coin, no time, not JSON). */
    fun slimLine9597(line: String): String? {
        val o = try { org.json.JSONObject(line) } catch (_: Throwable) { return null }
        val mint = o.optString("mint", "")
        if (mint.isEmpty() || !o.has("t") || o.isNull("t")) return null
        val out = org.json.JSONObject()
        out.put("mint", mint)   // the full, case-sensitive mint: never shortened
        for (k in NUMBERS) if (o.has(k) && !o.isNull(k)) out.put(k, o.get(k))
        for (k in TEXTS) { val v = o.optString(k, ""); if (v.isNotEmpty()) out.put(k, v) }
        val reason = o.optString("reason", ""); if (reason.isNotEmpty()) out.put("reason", reason.take(80))
        if (o.has("admitted") && !o.isNull("admitted")) out.put("admitted", o.optBoolean("admitted"))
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
}
