package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Shared field contract; both writers omit nullable object fields as JSONObject.put does. */
internal interface ObservationCheckpointWriter9325 {
    fun put(name: String, value: Any?): ObservationCheckpointWriter9325
    fun path(name: String, rows: Collection<DoubleArray>): ObservationCheckpointWriter9325
}

/** Compatibility representation for the real restore owner and exceptional platform JSON values. */
internal class ObservationCheckpointTree9325 : ObservationCheckpointWriter9325 {
    val value = JSONObject()
    override fun put(name: String, value: Any?) = apply { this.value.put(name, value) }
    override fun path(name: String, rows: Collection<DoubleArray>) = apply {
        value.put(name, JSONArray().also { path -> rows.forEach { path.put(JSONArray(it)) } })
    }
}

/**
 * Ordinary evidence goes directly to JSON text.
 *
 * V5.0.9728 — into one builder. The platform stringer rebuilt every nested object as its own text and every number as its own
 * string: one checkpoint of 1,600 open labels allocated 270 MB to write 1.5 MB. The text reads back to the same values.
 */
internal class ObservationCheckpointText9325(private val sb: StringBuilder = StringBuilder(2048)) : ObservationCheckpointWriter9325 {
    private var first = true
    init { sb.append('{') }

    override fun put(name: String, value: Any?) = apply {
        if (value != null) { name(name); any(value) }
    }
    override fun path(name: String, rows: Collection<DoubleArray>) = apply {
        name(name); sb.append('[')
        var row = 0
        for (r in rows) {
            if (row++ > 0) sb.append(',')
            sb.append('[')
            for (i in r.indices) { if (i > 0) sb.append(','); num(r[i]) }
            sb.append(']')
        }
        sb.append(']')
    }
    /** Members already written by another writer of this class: its [finish] text without the braces. */
    fun members9728(text: String) = apply {
        if (text.isNotEmpty()) { if (first) first = false else sb.append(','); sb.append(text) }
    }
    /** Closes the object; the builder now ends with it. */
    fun close9728() { sb.append('}') }
    fun finish(): String { close9728(); return sb.toString() }
    /** Starts the next object in the same buffer (JsonRows9728). */
    internal fun reopen9728() = apply { sb.setLength(0); sb.append('{'); first = true }

    private fun name(k: String) { if (first) first = false else sb.append(','); quote(k); sb.append(':') }

    private fun any(v: Any?) {
        when (v) {
            null, JSONObject.NULL -> sb.append("null")
            is String -> quote(v)
            is Boolean -> sb.append(v)
            is Int -> sb.append(v)
            is Long -> sb.append(v)
            is Double -> num(v)
            is Float -> num(v.toDouble())
            is JSONObject -> {
                sb.append('{')
                var n = 0
                val keys = v.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (n++ > 0) sb.append(',')
                    quote(k); sb.append(':'); any(v.opt(k))
                }
                sb.append('}')
            }
            is JSONArray -> {
                sb.append('[')
                for (i in 0 until v.length()) { if (i > 0) sb.append(','); any(v.opt(i)) }
                sb.append(']')
            }
            is Number -> sb.append(v.toString())
            else -> quote(v.toString())
        }
    }

    private fun num(v: Double) {
        if (!v.isFinite()) throw JSONException("Forbidden numeric value: $v")
        val whole = v.toLong()
        if (v == 0.0) sb.append(if (1.0 / v < 0.0) "-0" else "0")
        else if (whole.toDouble() == v && whole in -MAX_WHOLE_9728..MAX_WHOLE_9728) sb.append(whole)
        else sb.append(v)
    }

    private fun quote(s: String) {
        sb.append('"')
        // Copy ordinary spans in bulk. Retain the exact checkpoint escape alphabet,
        // including JS line separators, and preserve UTF-16 code units verbatim.
        var start = 0
        for (i in s.indices) {
            val c = s[i]
            if (c >= ' ' && c != '"' && c != '\\' && c != '\u2028' && c != '\u2029') continue
            if (i > start) sb.append(s, start, i)
            when (c) {
                '"', '\\' -> sb.append('\\').append(c)
                '\n' -> sb.append("\\n")
                else -> {
                    sb.append("\\u")
                    sb.append(HEX_9728[(c.code shr 12) and 0xF]).append(HEX_9728[(c.code shr 8) and 0xF])
                        .append(HEX_9728[(c.code shr 4) and 0xF]).append(HEX_9728[c.code and 0xF])
                }
            }
            start = i + 1
        }
        if (start == 0) sb.append(s) else if (start < s.length) sb.append(s, start, s.length)
        sb.append('"')
    }

    private companion object {
        const val MAX_WHOLE_9728 = 1L shl 53
        const val HEX_9728 = "0123456789abcdef"
    }
}

/**
 * V5.0.9728 — a file of rows, `[{...},{...}]`, through one reused buffer. The lifecycle ledger, the meme mint list and the alt
 * token list each built an object tree and a string per row on every save (728, 123 and 258 MB in 16 minutes of 5.0.9727).
 */
internal class JsonRows9728(private val out: java.io.Writer) {
    private val sb = StringBuilder(2048)
    private val row = ObservationCheckpointText9325(sb)
    var count = 0; private set
    init { out.write("[") }
    fun row(fill: ObservationCheckpointText9325.() -> Unit) {
        row.reopen9728().fill()
        row.close9728()
        if (count++ > 0) out.write(",")
        out.append(sb)
    }
    fun end() { out.write("]") }
}
