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
    )

    private fun skipWs(s: String, from: Int, limit: Int): Int {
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

    private fun parseIntSlice(s: String, start: Int, end: Int, fallback: Int): Int {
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

    private fun keyEquals(s: String, kStart: Int, kEnd: Int, expected: String): Boolean {
        val len = expected.length
        return kEnd - kStart == len && s.regionMatches(kStart, expected, 0, len)
    }

    /** Returns null if [raw] is not a well-formed top-level JSON object (caller falls back safely). */
    fun scanTopLevel(raw: String, epochField: String): Sections? {
        val limit = raw.length
        var i = skipWs(raw, 0, limit)
        if (i >= limit || raw[i] != '{') return null
        i = skipWs(raw, i + 1, limit)
        val out = Sections()
        if (i < limit && raw[i] == '}') return out
        while (i < limit) {
            if (raw[i] != '"') return null
            val kStart = i + 1
            val afterKey = skipString(raw, i, limit)
            if (afterKey < 0) return null
            val kEnd = afterKey - 1
            i = skipWs(raw, afterKey, limit)
            if (i >= limit || raw[i] != ':') return null
            val vStart = skipWs(raw, i + 1, limit)
            val vEnd = skipValue(raw, vStart, limit)
            if (vEnd < 0) return null
            when {
                keyEquals(raw, kStart, kEnd, epochField) -> out.epoch = parseIntSlice(raw, vStart, vEnd, 0)
                keyEquals(raw, kStart, kEnd, "dict") -> { out.dictStart = vStart; out.dictEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "p") -> { out.pStart = vStart; out.pEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "outcomes8372") -> { out.outcomesStart = vStart; out.outcomesEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "cold8372") -> { out.coldStart = vStart; out.coldEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "g8013") -> { out.g8013Start = vStart; out.g8013End = vEnd }
                keyEquals(raw, kStart, kEnd, "seal8395") -> { out.sealStart = vStart; out.sealEnd = vEnd }
                keyEquals(raw, kStart, kEnd, "bound8076") -> { out.boundStart = vStart; out.boundEnd = vEnd }
            }
            i = skipWs(raw, vEnd, limit)
            if (i >= limit) return null
            val sep = raw[i]
            if (sep == '}') return out
            if (sep != ',') return null
            i = skipWs(raw, i + 1, limit)
        }
        return null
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
