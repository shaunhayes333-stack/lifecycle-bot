package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9765 §THE_SHARED_BOOK_IS_READ_IN_PLACE — phone, 5.0.9756, 8 minutes: the CollectiveLearning scope allocated 1,859 MB of the
 * 3,950 MB the owner meter saw, and paging the hive's rows in was the app's most frequent running job. An answer of 5,000 rows
 * became a String, a tree of JSONObjects (one and two strings a cell), a map a row, and then six numbers. native/aate_core reads
 * the bytes in place and gives positions and numbers; a text is made only when asked for. The JSONObject parser stays as the
 * reference: the first [PROVE_N] answers and every [RECHECK_EVERY]th are parsed both ways; one difference puts it back for good.
 */
internal object NativeRows9765 {
    const val PROVE_N = 3L
    private const val RECHECK_EVERY = 50L
    private const val HEAD = 5
    private const val NULL = 0L
    private const val INT = 1L
    private const val FLOAT = 2L
    private const val ESCAPED = 4L

    private val read = AtomicLong(); private val compared = AtomicLong(); private val otherShape = AtomicLong(); private val cells = AtomicLong()
    @Volatile private var mismatches = 0L

    class Rows internal constructor(private val json: ByteArray, private val w: LongArray) {
        val size = w[0].toInt()
        private val width = w[1].toInt()
        val affected: Int get() = w[2].toInt()
        val lastId: Long? get() = if (w[3] != 0L) w[4] else null
        val columns: List<String> = List(width) { span(w[HEAD + it]) }
        private fun at(r: Int, c: Int) = HEAD + width + (r * width + c) * 2
        private fun span(p: Long) = String(json, (p ushr 32).toInt(), (p and 0xffffffffL).toInt(), Charsets.UTF_8)

        /** The cell as TursoClient.parseCellValue gives it: null, Long, Double or String. */
        fun value(r: Int, c: Int): Any? { val i = at(r, c); return when (w[i]) {
            NULL -> null
            INT -> w[i + 1]
            FLOAT -> java.lang.Double.longBitsToDouble(w[i + 1])
            ESCAPED -> org.json.JSONTokener("\"" + span(w[i + 1]) + "\"").nextValue() as String
            else -> span(w[i + 1])
        } }

        /** The cell as a number; NaN when it is none. */
        fun number(r: Int, c: Int): Double { val i = at(r, c); return when (w[i]) {
            INT -> w[i + 1].toDouble()
            FLOAT -> java.lang.Double.longBitsToDouble(w[i + 1])
            else -> value(r, c)?.toString()?.toDoubleOrNull() ?: Double.NaN
        } }

        fun maps(): List<Map<String, Any?>> = List(size) { r -> LinkedHashMap<String, Any?>(width * 2).also { m -> for (c in 0 until width) m[columns[c]] = value(r, c) } }
    }

    /** [json] as rows, or null when the caller must parse it: no library, another shape, or an earlier difference. */
    fun read(json: ByteArray, reference: () -> List<Map<String, Any?>>?): Rows? {
        if (mismatches > 0L || json.isEmpty() || !NativeCore9765.loaded()) return null
        val rows = native(json) ?: run { otherShape.incrementAndGet(); return null }
        cells.addAndGet(rows.size.toLong() * rows.columns.size)
        val n = read.incrementAndGet()
        if (n > PROVE_N && n % RECHECK_EVERY != 0L) return rows
        if (reference() == rows.maps()) { compared.incrementAndGet(); return rows }
        synchronized(this) { mismatches++ }
        return null
    }

    internal fun native(json: ByteArray): Rows? {
        val out = LongArray(json.size / 8 + HEAD + 8)   // the shortest cell is 15 bytes and takes two words; a column name 10 and one
        return if (NativeCore9765.readRows(json, out) >= HEAD) Rows(json, out) else null
    }

    fun line(): String = "nativeRows9765{${if (mismatches > 0L) "KOTLIN_AFTER_MISMATCH" else if (!NativeCore9765.loaded()) "KOTLIN_NO_LIBRARY" else "RUST"} " +
        "answers=${read.get()} cells=${cells.get()} compared=${compared.get()} otherShape=${otherShape.get()} mismatches=$mismatches}"

    internal fun resetForTest() { read.set(0); compared.set(0); otherShape.set(0); cells.set(0); mismatches = 0 }
}
