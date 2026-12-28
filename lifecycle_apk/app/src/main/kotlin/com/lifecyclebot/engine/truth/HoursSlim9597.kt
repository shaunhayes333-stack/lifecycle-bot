package com.lifecyclebot.engine.truth

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9596 §AN_HOURS_FILE_SMALL_ENOUGH_TO_SEND — owner, 17 Dec: "we have data to hours yeah not 15 minutes"; "everything
 * needs that"; "I cant send it its too big". The research rows (ResearchRows8877: each decision's 1 h / 4 h / 24 h read, peak,
 * low, end, verdict) carry nested diagnostics that make the file too large to upload. This writes the same rows with only
 * the fields a per-coin replay over hours reads. Nothing is pooled, averaged or dropped: one output line per input row that
 * parses and names a coin and a time. A record only; no decision reads it.
 *
 * V5.0.9792 §THE_HOURS_FILE_IS_CUT_IN_PLACE (R255) — owner, 28 Dec 2026: "those CPU heavy processes need to be flipped to rust
 * asap"; "ok go". His 16:20 CPU sample (5.0.9784): pressing Save spent 15.2 s of thread time in [export9597], 12.3 s of it in
 * org.json building every row's whole tree of nested diagnostics only to keep 30 top-level fields. The row is now read in place
 * and the kept fields are copied byte for byte, in the same order as before: in native/aate_core (slim.rs) a megabyte of lines
 * at a time, with this file's [slimBytes9792] as the reference, the same algorithm in Kotlin. Every chunk until [PROVE_N_9792] rows
 * have been cut natively, and every [RECHECK_EVERY_9792]th chunk after, is cut both ways; one difference puts the Kotlin back for
 * good.
 * Numbers and strings now keep the row's own spelling (org.json re-spelled 12.0 as 12 and / as \/). A row whose key holds an
 * escape, or that nests deeper than 32 levels, is skipped (the rows hold neither).
 */
object HoursSlim9597 {
    private val NUMBERS = arrayOf("t", "horizonMs", "mcap", "liq", "cost", "net", "gross", "peakPct", "heldPeakPct", "minPct",
        "age", "pred", "v3", "observationMs9480")
    private val TEXTS = arrayOf("lane", "stage", "setup", "quality9043", "witness9075", "verdict9075", "mkt9107", "mode9347",
        "pathKind9050", "originalReason9043", "clockBasis9480", "labelRecipeOrigin9043")
    private val NUMBER_KEYS = NUMBERS.map { it.toByteArray() }
    private val TEXT_KEYS = TEXTS.map { it.toByteArray() }
    private const val MINT = 26
    private const val REASON = 27
    private const val ADMITTED = 28
    private const val PATH = 29
    private const val KEYS = 30
    internal const val REASON_UNITS_9792 = 80
    internal const val PROVE_N_9792 = 200L
    internal const val RECHECK_EVERY_9792 = 16L   // megabyte chunks
    private const val CHUNK_9792 = 1 shl 20

    private val nativeRows9792 = AtomicLong(); private val kotlinRows9792 = AtomicLong(); private val compared9792 = AtomicLong()
    private val nativeChunks9792 = AtomicLong()
    @Volatile private var mismatches9792 = 0L

    /** Pure: the slim form of one research row, or null when the line is not a row (no coin, no time, not JSON). */
    fun slimLine9597(line: String): String? = slimBytes9792(line.toByteArray(Charsets.UTF_8))?.toString(Charsets.UTF_8)

    private class Scan(val b: ByteArray) {
        var i = 0; var depth = 0
        fun ws() { while (i < b.size && (b[i] == ' '.code.toByte() || b[i] == '\n'.code.toByte() || b[i] == '\r'.code.toByte() || b[i] == '\t'.code.toByte())) i++ }
        fun peek(): Int { ws(); return if (i < b.size) b[i].toInt() and 0xff else -1 }
        fun eat(c: Char): Boolean { if (peek() == c.code) { i++; return true }; return false }
        /** A string: true when it held an escape; null when it does not close or holds a control character. */
        fun string(): Boolean? {
            if (!eat('"')) return null
            var esc = false
            while (true) {
                if (i >= b.size) return null
                val c = b[i].toInt() and 0xff
                when {
                    c == '"'.code -> { i++; return esc }
                    c == '\\'.code -> { esc = true; i += 2 }
                    c < 0x20 -> return null
                    else -> i++
                }
            }
        }
        fun bare(): Boolean {
            ws(); val s = i
            while (i < b.size) { val c = b[i].toInt(); if (c == ','.code || c == '}'.code || c == ']'.code || c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code) break; i++ }
            return i > s
        }
        fun skip(): Boolean {
            if (++depth > 32) return false
            val ok = when (peek()) {
                '"'.code -> string() != null
                '{'.code -> obj { skip() }
                '['.code -> arr()
                -1 -> false
                else -> bare()
            }
            depth--
            return ok
        }
        fun arr(): Boolean {
            if (!eat('[')) return false
            if (eat(']')) return true
            while (true) { if (!skip()) return false; if (eat(']')) return true; if (!eat(',')) return false }
        }
        /** An object whose keys hold no escape; [value] reads each value, with [key] set to the key's bytes. */
        var keyStart = 0; var keyEnd = 0
        fun obj(value: () -> Boolean): Boolean {
            if (!eat('{')) return false
            if (eat('}')) return true
            while (true) {
                ws(); val ks = i + 1
                val esc = string() ?: return false
                if (esc) return false
                val kStart = ks; val kEnd = i - 1
                if (!eat(':')) return false
                keyStart = kStart; keyEnd = kEnd
                if (!value()) return false
                if (eat('}')) return true
                if (!eat(',')) return false
            }
        }
        fun keyIs(k: ByteArray): Boolean {
            if (keyEnd - keyStart != k.size) return false
            for (x in k.indices) if (b[keyStart + x] != k[x]) return false
            return true
        }
    }

    private fun slotOf(s: Scan): Int {
        for (x in NUMBER_KEYS.indices) if (s.keyIs(NUMBER_KEYS[x])) return x
        for (x in TEXT_KEYS.indices) if (s.keyIs(TEXT_KEYS[x])) return 14 + x
        return when {
            s.keyIs(MINT_KEY) -> MINT; s.keyIs(REASON_KEY) -> REASON; s.keyIs(ADMITTED_KEY) -> ADMITTED; s.keyIs(PATH_KEY) -> PATH
            else -> -1
        }
    }
    private val MINT_KEY = "mint".toByteArray(); private val REASON_KEY = "reason".toByteArray()
    private val ADMITTED_KEY = "admitted".toByteArray(); private val PATH_KEY = "path9013".toByteArray()
    private val NULL = "null".toByteArray(); private val TRUE = "true".toByteArray(); private val FALSE = "false".toByteArray()

    private fun hex4(s: ByteArray, at: Int, end: Int): Int {
        if (at + 4 > end) return -1
        var v = 0
        for (k in 0 until 4) { val d = Character.digit((s[at + k].toInt() and 0xff), 16); if (d < 0) return -1; v = v * 16 + d }
        return v
    }

    /**
     * Pure: the bytes of string content [s] (from [from], [len] bytes) that make up its first [units] UTF-16 units, as take()
     * counts them (an escape is one unit, an escaped surrogate pair or a four-byte character two), and whether a character cut in
     * half stands there (the writer put a ? in its place): bytes << 1 | half.
     */
    internal fun takeUnits9792(s: ByteArray, from: Int, len: Int, units: Int): Int {
        var i = 0; var u = 0
        val end = from + len
        while (i < len) {
            val c = s[from + i].toInt() and 0xff
            val n: Int; val w: Int
            if (c == '\\'.code && i + 1 < len && s[from + i + 1] == 'u'.code.toByte()) {
                val h = hex4(s, from + i + 2, end)
                val l = if (i + 8 <= len && s[from + i + 6] == '\\'.code.toByte() && s[from + i + 7] == 'u'.code.toByte()) hex4(s, from + i + 8, end) else -1
                if (h in 0xD800 until 0xDC00 && l in 0xDC00 until 0xE000) { n = 12; w = 2 } else { n = 6; w = 1 }
            } else when {
                c == '\\'.code -> { n = 2; w = 1 }
                c < 0x80 -> { n = 1; w = 1 }
                c < 0xE0 -> { n = 2; w = 1 }
                c < 0xF0 -> { n = 3; w = 1 }
                else -> { n = 4; w = 2 }
            }
            if (i + n > len) break
            if (u + w > units) return (i shl 1) or (if (w == 2 && u + 1 == units) 1 else 0)
            i += n; u += w
        }
        return i shl 1
    }

    /** Pure (the reference of native slim.rs): the slim row of [line] (no newline) as bytes, or null when it is not a row. */
    internal fun slimBytes9792(line: ByteArray): ByteArray? {
        val start = IntArray(KEYS); val end = IntArray(KEYS)
        val s = Scan(line)
        val ok = s.obj {
            val x = slotOf(s)   // before the value: a nested object's keys overwrite keyStart and keyEnd
            s.ws(); val v0 = s.i
            if (!s.skip()) false else { if (x >= 0) { start[x] = v0; end[x] = s.i }; true }
        }
        if (!ok || s.peek() != -1) return null
        fun set(x: Int) = end[x] > start[x]
        fun eq(x: Int, k: ByteArray): Boolean { if (end[x] - start[x] != k.size) return false; for (y in k.indices) if (line[start[x] + y] != k[y]) return false; return true }
        fun text(x: Int) = set(x) && line[start[x]] == '"'.code.toByte() && end[x] - start[x] > 2
        if (!text(MINT) || !set(0) || eq(0, NULL)) return null
        val out = java.io.ByteArrayOutputStream(line.size + 2)
        fun put(x: Int) = out.write(line, start[x], end[x] - start[x])
        fun key(k: String) { out.write(','.code); out.write('"'.code); out.write(k.toByteArray()); out.write('"'.code); out.write(':'.code) }
        out.write("{\"mint\":".toByteArray()); put(MINT)
        for (x in NUMBERS.indices) if (set(x) && !eq(x, NULL)) { key(NUMBERS[x]); put(x) }
        for (x in TEXTS.indices) if (text(14 + x)) { key(TEXTS[x]); put(14 + x) }
        if (text(REASON)) {
            val from = start[REASON] + 1; val len = end[REASON] - start[REASON] - 2
            val cut = takeUnits9792(line, from, len, REASON_UNITS_9792)
            key("reason"); out.write('"'.code); out.write(line, from, cut shr 1); if (cut and 1 == 1) out.write('?'.code); out.write('"'.code)
        }
        if (set(ADMITTED)) {
            val quoted = line[start[ADMITTED]] == '"'.code.toByte() && end[ADMITTED] - start[ADMITTED] > 2
            val inner = if (quoted) String(line, start[ADMITTED] + 1, end[ADMITTED] - start[ADMITTED] - 2, Charsets.UTF_8) else ""
            val lit = when {
                eq(ADMITTED, TRUE) || eq(ADMITTED, FALSE) -> String(line, start[ADMITTED], end[ADMITTED] - start[ADMITTED], Charsets.US_ASCII)
                quoted && inner.length == 4 && inner.all { it.code < 0x80 } && inner.equals("true", true) -> "true"
                quoted && inner.length == 5 && inner.all { it.code < 0x80 } && inner.equals("false", true) -> "false"
                else -> null
            }
            if (lit != null) { key("admitted"); out.write(lit.toByteArray()) }
        }
        if (set(PATH) && line[start[PATH]] == '{'.code.toByte()) { key("path9013"); put(PATH) }
        out.write('}'.code)
        return out.toByteArray()
    }

    /** Pure: the whole lines of [b] up to [len] slimmed, each followed by a newline, by the reference: read << 32 | written. */
    internal fun slimLinesKotlin9792(b: ByteArray, len: Int, out: java.io.ByteArrayOutputStream): Long {
        var read = 0
        while (true) {
            var nl = read; while (nl < len && b[nl] != '\n'.code.toByte()) nl++
            if (nl >= len) break
            slimBytes9792(b.copyOfRange(read, nl))?.let { out.write(it); out.write('\n'.code) }
            read = nl + 1
        }
        return read.toLong() shl 32
    }

    /** [src]'s rows in slim form in a new file under [dir]; null when nothing could be written. Reads a megabyte at a time. */
    fun export9597(src: File, dir: File): File? {
        if (!src.exists()) return null
        val out = File.createTempFile("hours_9597_", ".jsonl", dir)
        var rows = 0L
        try {
            out.outputStream().buffered(1 shl 16).use { w ->
                src.inputStream().use { r -> rows = cut9792(r, w) }
            }
        } catch (_: Throwable) { out.delete(); return null }
        if (rows == 0L) { out.delete(); return null }
        return out
    }

    /** The rows of [r] written to [w], native where it is loaded and agrees; the rows written. */
    internal fun cut9792(r: java.io.InputStream, w: java.io.OutputStream): Long {
        var buf = ByteArray(CHUNK_9792)
        var out = ByteArray(CHUNK_9792 + 4096)
        var len = 0
        var rows = 0L
        var eof = false
        val ref = java.io.ByteArrayOutputStream()
        fun newlines(a: ByteArray, n: Int): Long { var c = 0L; for (x in 0 until n) if (a[x] == '\n'.code.toByte()) c++; return c }
        while (true) {
            while (!eof && len < buf.size) { val n = r.read(buf, len, buf.size - len); if (n < 0) eof = true else len += n }
            if (eof && len > 0 && buf[len - 1] != '\n'.code.toByte()) {
                if (len == buf.size) { buf = buf.copyOf(buf.size + 1); out = ByteArray(buf.size + 4096) }
                buf[len++] = '\n'.code.toByte()
            }
            if (len == 0) break
            ref.reset()
            val packed = if (mismatches9792 == 0L && NativeCore9765.loaded())
                try { NativeCore9765.slimRows(buf, len, out) } catch (_: Throwable) { -1L } else -1L
            val read: Int
            if (packed >= 0L) {
                read = (packed ushr 32).toInt()
                val wrote = (packed and 0xffffffffL).toInt()
                val lines = newlines(out, wrote)
                val before = nativeRows9792.getAndAdd(lines)
                val check = before < PROVE_N_9792 || nativeChunks9792.incrementAndGet() % RECHECK_EVERY_9792 == 0L
                if (check && read > 0) {
                    slimLinesKotlin9792(buf, read, ref)
                    val mine = ref.toByteArray()
                    if (mine.size == wrote && (0 until wrote).all { mine[it] == out[it] }) {
                        compared9792.incrementAndGet(); w.write(out, 0, wrote); rows += lines
                    } else {
                        synchronized(this) { mismatches9792++ }
                        w.write(mine); rows += newlines(mine, mine.size)
                    }
                } else { w.write(out, 0, wrote); rows += lines }
            } else {
                read = (slimLinesKotlin9792(buf, len, ref) ushr 32).toInt()
                val mine = ref.toByteArray()
                w.write(mine)
                val lines = newlines(mine, mine.size)
                kotlinRows9792.addAndGet(lines); rows += lines
            }
            if (read == 0) {
                if (eof) break
                buf = buf.copyOf(buf.size * 2); out = ByteArray(buf.size + 4096)   // one line longer than the buffer
                continue
            }
            System.arraycopy(buf, read, buf, 0, len - read); len -= read
            if (eof && len == 0) break
        }
        return rows
    }

    fun line9792(): String = "hoursSlim9792{${if (mismatches9792 > 0L) "KOTLIN_AFTER_MISMATCH" else if (!NativeCore9765.loaded()) "KOTLIN_NO_LIBRARY" else "RUST"} " +
        "rustRows=${nativeRows9792.get()} kotlinRows=${kotlinRows9792.get()} compared=${compared9792.get()} mismatches=$mismatches9792}"

    internal fun resetForTest9792() { nativeRows9792.set(0); kotlinRows9792.set(0); compared9792.set(0); nativeChunks9792.set(0); mismatches9792 = 0 }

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
