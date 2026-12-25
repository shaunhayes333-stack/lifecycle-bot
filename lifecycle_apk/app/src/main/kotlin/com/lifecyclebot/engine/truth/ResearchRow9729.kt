package com.lifecyclebot.engine.truth

import org.json.JSONObject
import org.json.JSONTokener

/**
 * V5.0.9729 §A_ROW_READ_FROM_ITS_OWN_TEXT. The research files are read whole after a restart: 220,000 rows, every one unpacked
 * into about a hundred objects (4.9 GB of garbage from one pass) although each reader asks a row for a few of its forty
 * fields. This row is its line of text and one small table of where each field stands; a field is read when it is asked for
 * and the answer is the one the full parse gives.
 *
 * Anything other than reading (a put, a remove, a listing, the text) unpacks it in full first and is a plain JSONObject from
 * then on. One thread at a time, as any JSONObject.
 */
internal class ResearchRow9729 private constructor(private val line: String, private val spans: IntArray, private val fields: Int) : JSONObject() {
    // spans: per field key start, key end, value start, value end
    private var nested: Array<Any?>? = null
    private var full = false

    private fun at(name: String): Int {
        var i = fields - 1   // a repeated name: the last one stands
        while (i >= 0) {
            val from = spans[i * 4]
            if (spans[i * 4 + 1] - from == name.length && line.startsWith(name, from)) return i
            i--
        }
        return -1
    }

    private fun plain(from: Int, to: Int): Boolean { for (p in from until to) if (line[p] == '\\') return false; return true }
    private fun digits(from: Int, to: Int): Boolean { for (p in from until to) if (line[p] !in '0'..'9') return false; return true }

    /**
     * The number written at [from] until [to], or NaN when it is not one written plainly. Up to fifteen digits and a power of
     * ten no greater than 10^22 divide to the same double the full parse gives, and nothing is created on the way.
     */
    private fun number(from: Int, to: Int): Double {
        val neg = line[from] == '-'
        val first = if (neg) from + 1 else from
        if (first >= to || line[first] !in '0'..'9') return Double.NaN
        if (line[first] == '0' && first + 1 < to && line[first + 1] != '.') return Double.NaN
        var m = 0L; var digits = 0; var after = -1
        for (p in first until to) {
            val c = line[p]
            when {
                c in '0'..'9' -> { m = m * 10 + (c - '0'); if (m != 0L) digits++; if (after >= 0) after++; if (digits > 15) return written(from, to) }
                c == '.' && after < 0 -> after = 0
                else -> return written(from, to)
            }
        }
        if (after == 0 || after > 22 || m == 0L && neg) return Double.NaN
        val v = if (after > 0) m / TEN[after] else m.toDouble()
        return if (neg) -v else v
    }

    private fun written(from: Int, to: Int): Double {
        for (p in from until to) line[p].let { if (!(it in '0'..'9' || it == '.' || it == '-' || it == '+' || it == 'e' || it == 'E')) return Double.NaN }
        val v = line.substring(from, to).toDoubleOrNull() ?: return Double.NaN
        return if (v.isInfinite() || v == 0.0) Double.NaN else v
    }

    private fun value(i: Int): Any {
        nested?.get(i)?.let { return it }
        val from = spans[i * 4 + 2]; val to = spans[i * 4 + 3]
        val first = line[from]
        if (first == '"' && plain(from + 1, to - 1)) return line.substring(from + 1, to - 1)
        if (first in '1'..'9' && to - from <= 18 && digits(from, to)) {
            var v = 0L
            for (p in from until to) v = v * 10 + (line[p] - '0')
            return if (v <= Int.MAX_VALUE) v.toInt() else v
        }
        if (first == 'n' && to - from == 4 && line.startsWith("null", from)) return NULL
        if (first == 't' && to - from == 4 && line.startsWith("true", from)) return true
        if (first == 'f' && to - from == 5 && line.startsWith("false", from)) return false
        if (first == '0' && to - from == 1) return 0
        val read = JSONTokener(line.substring(from, to)).nextValue()
        if (first == '{' || first == '[') (nested ?: arrayOfNulls<Any?>(fields).also { nested = it })[i] = read
        return read
    }

    private fun unpack() {
        if (full) return
        full = true
        for (i in 0 until fields) super.put(line.substring(spans[i * 4], spans[i * 4 + 1]), value(i))
    }

    override fun opt(name: String?): Any? = if (full) super.opt(name) else if (name == null) null else at(name).let { if (it < 0) null else value(it) }
    override fun get(name: String): Any = if (full) super.get(name) else at(name).let { if (it < 0) super.get(name) else value(it) }
    override fun has(name: String?): Boolean = if (full) super.has(name) else name != null && at(name) >= 0
    override fun isNull(name: String?): Boolean {
        if (full || name == null) return opt(name).let { it == null || it === NULL }
        val i = at(name)
        return i < 0 || line[spans[i * 4 + 2]] == 'n' && value(i) === NULL
    }
    override fun optDouble(name: String?): Double = optDouble(name, Double.NaN)
    override fun optDouble(name: String?, fallback: Double): Double {
        val i = if (full || name == null) -1 else at(name)
        return if (i < 0) super.optDouble(name, fallback) else number(spans[i * 4 + 2], spans[i * 4 + 3]).let { if (it.isNaN()) super.optDouble(name, fallback) else it }
    }
    override fun length(): Int { unpack(); return super.length() }
    override fun keys(): MutableIterator<String> { unpack(); return super.keys() }
    override fun names(): org.json.JSONArray? { unpack(); return super.names() }
    override fun put(name: String, value: Any?): JSONObject { unpack(); return super.put(name, value) }
    override fun put(name: String, value: Boolean): JSONObject { unpack(); return super.put(name, value) }
    override fun put(name: String, value: Double): JSONObject { unpack(); return super.put(name, value) }
    override fun put(name: String, value: Int): JSONObject { unpack(); return super.put(name, value) }
    override fun put(name: String, value: Long): JSONObject { unpack(); return super.put(name, value) }
    override fun remove(name: String?): Any? { unpack(); return super.remove(name) }
    override fun toString(): String { unpack(); return super.toString() }
    override fun toString(indentFactor: Int): String { unpack(); return super.toString(indentFactor) }

    companion object {
        private val TEN = DoubleArray(23).also { it[0] = 1.0; for (i in 1..22) it[i] = it[i - 1] * 10.0 }
        private val work = ThreadLocal.withInitial { IntArray(4 * 96) }

        /** [line] as a row, or as the full parse reads it when it is not one plain object of plainly named fields. */
        fun of(line: String): JSONObject = scan(line) ?: JSONObject(line)

        private fun scan(s: String): ResearchRow9729? {
            var w = work.get()!!
            var n = 0
            var p = blank(s, 0)
            if (p >= s.length || s[p] != '{') return null
            p = blank(s, p + 1)
            while (true) {
                if (p >= s.length || s[p] != '"') return null
                val keyEnd = quoted(s, p)
                if (keyEnd < 0) return null
                for (i in p + 1 until keyEnd - 1) if (s[i] == '\\') return null
                if (n * 4 + 4 > w.size) { w = w.copyOf(w.size * 2); work.set(w) }
                w[n * 4] = p + 1; w[n * 4 + 1] = keyEnd - 1
                p = blank(s, keyEnd)
                if (p >= s.length || s[p] != ':') return null
                p = blank(s, p + 1)
                val end = valueEnd(s, p)
                if (end < 0) return null
                w[n * 4 + 2] = p; w[n * 4 + 3] = end
                n++
                p = blank(s, end)
                if (p >= s.length) return null
                if (s[p] == '}') break
                if (s[p] != ',') return null
                p = blank(s, p + 1)
            }
            if (blank(s, p + 1) != s.length) return null
            return ResearchRow9729(s, w.copyOf(n * 4), n)
        }

        private fun blank(s: String, from: Int): Int {
            var p = from
            while (p < s.length && (s[p] == ' ' || s[p] == '\t' || s[p] == '\r' || s[p] == '\n')) p++
            return p
        }

        /** The place after the closing quote of the string opening at [from], or -1. */
        private fun quoted(s: String, from: Int): Int {
            var p = from + 1
            while (p < s.length) {
                val c = s[p]
                if (c == '\\') p++ else if (c == '"') return p + 1
                p++
            }
            return -1
        }

        private fun valueEnd(s: String, from: Int): Int {
            if (from >= s.length) return -1
            val first = s[from]
            if (first == '"') return quoted(s, from)
            if (first == '{' || first == '[') {
                var depth = 0
                var p = from
                while (p < s.length) {
                    when (s[p]) {
                        '"' -> { p = quoted(s, p); if (p < 0) return -1; continue }
                        '{', '[' -> depth++
                        '}', ']' -> if (--depth == 0) return p + 1
                    }
                    p++
                }
                return -1
            }
            var p = from
            while (p < s.length) {
                val c = s[p]
                if (c == ',' || c == '}' || c == ' ' || c == '\t' || c == '\r' || c == '\n') break
                if (!(c in '0'..'9' || c in 'a'..'z' || c == '-' || c == '+' || c == '.' || c == 'E')) return -1
                p++
            }
            return if (p == from) -1 else p
        }
    }
}
