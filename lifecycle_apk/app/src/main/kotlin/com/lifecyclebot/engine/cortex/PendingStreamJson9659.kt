package com.lifecyclebot.engine.cortex

/**
 * V5.0.9659 — Zero-DOM top-level JSON scanner for [Cortex7885.restorePending].
 *
 * Replaces `org.json.JSONObject(raw)` on up to 32 MB pending snapshots (which materialised
 * the entire DOM tree of HashMaps/JSONArrays/boxed numbers and triggered OOM crashes on the
 * 512 MB Android heap). Scans brace/bracket/string boundaries in one O(n) pass and yields
 * element-by-element `(start, end)` slices so callers decode one tiny record at a time.
 */
internal object PendingStreamJson9659 {
    internal class Sections(
        var epoch: Int = 0,
        var dictStart: Int = -1, var dictEnd: Int = -1,
        var pStart: Int = -1, var pEnd: Int = -1,
        var outcomesStart: Int = -1, var outcomesEnd: Int = -1,
        var coldStart: Int = -1, var coldEnd: Int = -1,
        var g8013Start: Int = -1, var g8013End: Int = -1,
        var sealStart: Int = -1, var sealEnd: Int = -1,
        var boundStart: Int = -1, var boundEnd: Int = -1,
        var unpairedStart: Int = -1, var unpairedEnd: Int = -1,
    )

    internal fun skipWs(s: String, from: Int, limit: Int): Int {
        var i = from
        while (i < limit) {
            val c = s[i]
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') return i
            i++
        }
        return limit
    }

    /** Advances past a JSON string starting at [openQuote]; returns index immediately after closing quote, or -1. */
    private fun skipString(s: String, openQuote: Int, limit: Int): Int {
        var i = openQuote + 1
        while (i < limit) {
            val c = s[i]
            if (c == '\\') { i += 2; continue }
            if (c == '"') return i + 1
            i++
        }
        return -1
    }

    /** Advances past any JSON value starting at [start]; returns index immediately after value, or -1 if malformed. */
    private fun skipValue(s: String, start: Int, limit: Int): Int {
        if (start >= limit) return -1
        val c = s[start]
        return when (c) {
            '"' -> skipString(s, start, limit)
            '{', '[' -> {
                var depth = 0
                var i = start
                while (i < limit) {
                    val ch = s[i]
                    when (ch) {
                        '"' -> {
                            i = skipString(s, i, limit)
                            if (i < 0) return -1
                            continue
                        }
                        '{', '[' -> depth++
                        '}', ']' -> {
                            depth--
                            if (depth == 0) return i + 1
                        }
                    }
                    i++
                }
                -1
            }
            else -> {
                var i = start
                while (i < limit) {
                    val ch = s[i]
                    if (ch == ',' || ch == '}' || ch == ']' || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') return i
                    i++
                }
                limit
            }
        }
    }

    internal fun parseIntSlice(s: String, start: Int, end: Int, fallback: Int): Int {
        var i = start
        if (i >= end) return fallback
        var neg = false
        if (s[i] == '-') { neg = true; i++ }
        if (i >= end) return fallback
        var acc = 0
        while (i < end) {
            val d = s[i] - '0'
            if (d < 0 || d > 9) return fallback
            acc = acc * 10 + d
            i++
        }
        return if (neg) -acc else acc
    }

    internal fun keyEquals(s: String, kStart: Int, kEnd: Int, expected: String): Boolean {
        val len = expected.length
        return kEnd - kStart == len && s.regionMatches(kStart, expected, 0, len)
    }

    /** V5.0.9663 — unescapes the interior `[start, end)` of a JSON string; zero extra copy when no backslash is present. */
    fun unescapeJsonString(s: String, start: Int, end: Int): String {
        var hasEsc = false
        for (i in start until end) {
            if (s[i] == '\\') { hasEsc = true; break }
        }
        if (!hasEsc) return s.substring(start, end)
        val sb = StringBuilder(end - start)
        var i = start
        while (i < end) {
            val c = s[i]
            if (c == '\\' && i + 1 < end) {
                val n = s[i + 1]
                when (n) {
                    '"', '\\', '/' -> sb.append(n)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000c')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> if (i + 5 < end) {
                        val hex = s.substring(i + 2, i + 6).toIntOrNull(16)
                        if (hex != null) { sb.append(hex.toChar()); i += 4 } else { sb.append("\\u") }
                    } else { sb.append("\\u") }
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** V5.0.9663 — decodes a JSON string value slice `[vStart, vEnd)` (returns "" for null or non-string). */
    fun decodeStringSlice(s: String, vStart: Int, vEnd: Int): String {
        if (vEnd - vStart < 2 || s[vStart] != '"' || s[vEnd - 1] != '"') return ""
        return unescapeJsonString(s, vStart + 1, vEnd - 1)
    }

    /**
     * V5.0.9663 — Zero-DOM JSON object iterator for `[objStart, objEnd)`.
     * Invokes [onEntry] with `(kStart, kEnd, vStart, vEnd)` where `kStart..kEnd` is the key interior
     * (excluding quotes) and `vStart..vEnd` is the raw value slice. Returns false if malformed.
     */
    fun forEachObjectEntry(
        raw: String,
        objStart: Int,
        objEnd: Int,
        onEntry: (kStart: Int, kEnd: Int, vStart: Int, vEnd: Int) -> Unit,
    ): Boolean {
        if (objStart < 0 || objEnd <= objStart || raw[objStart] != '{') return false
        var i = skipWs(raw, objStart + 1, objEnd)
        if (i < objEnd && raw[i] == '}') return true
        while (i < objEnd) {
            if (raw[i] != '"') return false
            val kStart = i + 1
            val afterKey = skipString(raw, i, objEnd)
            if (afterKey < 0) return false
            val kEnd = afterKey - 1
            i = skipWs(raw, afterKey, objEnd)
            if (i >= objEnd || raw[i] != ':') return false
            val vStart = skipWs(raw, i + 1, objEnd)
            val vEnd = skipValue(raw, vStart, objEnd)
            if (vEnd < 0) return false
            onEntry(kStart, kEnd, vStart, vEnd)
            i = skipWs(raw, vEnd, objEnd)
            if (i >= objEnd) return false
            val sep = raw[i]
            if (sep == '}') return true
            if (sep != ',') return false
            i = skipWs(raw, i + 1, objEnd)
        }
        return false
    }

    /** Returns null if [raw] is not a well-formed top-level JSON object (caller falls back safely). */
    fun scanTopLevel(raw: String, epochField: String): Sections? {
        val out = Sections()
        val ok = forEachObjectEntry(raw, skipWs(raw, 0, raw.length), raw.length) { kStart, kEnd, vStart, vEnd ->
            when {
                keyEquals(raw, kStart, kEnd, epochField) -> out.epoch = parseIntSlice(raw, vStart, vEnd, 0)
                keyEquals(raw, kStart, kEnd, "dict") -> if (vStart < vEnd && raw[vStart] == '[') { out.dictStart = vStart; out.dictEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "p") -> if (vStart < vEnd && raw[vStart] == '[') { out.pStart = vStart; out.pEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "outcomes8372") -> if (vStart < vEnd && raw[vStart] == '{') { out.outcomesStart = vStart; out.outcomesEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "cold8372") -> if (vStart < vEnd && raw[vStart] == '{') { out.coldStart = vStart; out.coldEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "g8013") -> if (vStart < vEnd && raw[vStart] == '[') { out.g8013Start = vStart; out.g8013End = vEnd }
                keyEquals(raw, kStart, kEnd, "seal8395") -> if (vStart < vEnd && raw[vStart] == '[') { out.sealStart = vStart; out.sealEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "bound8076") -> if (vStart < vEnd && raw[vStart] == '[') { out.boundStart = vStart; out.boundEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "unpaired8401") -> if (vStart < vEnd && raw[vStart] == '[') { out.unpairedStart = vStart; out.unpairedEnd = vEnd }
            }
        }
        return if (ok) out else null
    }

    /** Iterates elements inside the JSON array `[arrStart, arrEnd)`, invoking [onElement] with each `(start, end)` slice. */
    fun forEachArrayElement(raw: String, arrStart: Int, arrEnd: Int, onElement: (Int, Int) -> Unit): Boolean {
        if (arrStart < 0 || arrEnd <= arrStart || raw[arrStart] != '[') return false
        var i = skipWs(raw, arrStart + 1, arrEnd)
        if (i < arrEnd && raw[i] == ']') return true
        while (i < arrEnd) {
            val eEnd = skipValue(raw, i, arrEnd)
            if (eEnd < 0) return false
            onElement(i, eEnd)
            i = skipWs(raw, eEnd, arrEnd)
            if (i >= arrEnd) return false
            val sep = raw[i]
            if (sep == ']') return true
            if (sep != ',') return false
            i = skipWs(raw, i + 1, arrEnd)
        }
        return false
    }
}
