package com.lifecyclebot.engine.truth

import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** A lossless idle representation. Same mint references, order, timestamps and raw IEEE-754 bits.
 * Only the synchronized warm/refit owners touch the book. Live inference uses the fitted policy. */
internal class LaunchPages9473 private constructor(
    private val mints: Array<String>, private val packed: NativeBytes9729, private val ends: LongArray   // V5.0.9729 — the pages are outside the heap
) {
    val size get() = mints.size
    val bytes = packed.length.toInt()
    init { NativeMemory9729.holder("launchPages") { packed.bytes() } }
    fun restore(): ArrayList<LaunchAge9073.Row9073> {
        val rows = ArrayList<LaunchAge9073.Row9073>(size)
        for (page in ends.indices) DataInputStream(InflaterInputStream(packed.input(if (page == 0) 0L else ends[page - 1], ends[page])).buffered()).use { input ->
            val later = ArrayList<DoubleArray>()   // V5.0.9729 — sizes in the rows, the numbers byte plane by byte plane after them
            fun numbers() = DoubleArray(input.readUnsignedShort()).also { later.add(it) }
            repeat(minOf(size - rows.size, PAGE)) {
                val mint = mints[rows.size]
                val born = input.readLong()
                val age = input.readInt()
                val x = numbers()
                val flags = BooleanArray(input.readUnsignedShort()) { input.readBoolean() }
                rows.add(LaunchAge9073.Row9073(mint, born, age, x, flags, numbers()))
            }
            val bits = LongArray(later.sumOf { it.size })
            repeat(8) { for (at in bits.indices) bits[at] = (bits[at] shl 8) or input.readUnsignedByte().toLong() }
            var n = 0
            for (a in later) for (i in a.indices) a[i] = Double.fromBits(bits[n++])
            check(input.read() == -1)
        }
        check(rows.size == size)
        return rows
    }
    companion object {
        private const val PAGE = 256
        private const val WORTH_9729 = 512L           // a handful of rows is not worth a page
        private const val ROW_OVERHEAD_9729 = 88L   // Row9073 40 B + three array headers 48 B
        fun pack(rows: List<LaunchAge9073.Row9073>): LaunchPages9473? {
            if (rows.isEmpty()) return null
            val packed = NativeBytes9729(); val ends = ArrayList<Long>()
            var raw = 0L
            val one = HashMap<String, String>()   // V5.0.9729 — a launch's five ages share its one mint text
            val codec = Deflater(Deflater.BEST_SPEED)
            try {
                for (base in rows.indices step PAGE) {
                    codec.reset()
                    DataOutputStream(DeflaterOutputStream(packed.output(), codec, 8192).buffered()).use { out ->
                        // V5.0.9729 — the page's numbers go last, byte plane by byte plane: neighbouring features share their
                        // sign, exponent and high mantissa bytes, which the row-by-row order hid from the deflater.
                        val plane = LongArray((minOf(rows.size, base + PAGE) - base) * (rows[base].x.size + rows[base].net.size) + 16)
                        var held = plane; var n = 0
                        fun numbers(a: DoubleArray) {
                            require(a.size <= 65535)
                            out.writeShort(a.size)
                            if (n + a.size > held.size) held = held.copyOf(maxOf(held.size * 2, n + a.size))
                            for (v in a) held[n++] = v.toRawBits()
                        }
                        for (i in base until minOf(rows.size, base + PAGE)) {
                            val r = rows[i]
                            raw += 8L * (r.x.size + r.net.size)
                            out.writeLong(r.bornMs)
                            out.writeInt(r.ageS)
                            numbers(r.x)
                            require(r.doubled.size <= 65535)
                            out.writeShort(r.doubled.size)
                            for (flag in r.doubled) out.writeBoolean(flag)
                            numbers(r.net)
                        }
                        for (shift in 56 downTo 0 step 8) for (at in 0 until n) out.writeByte((held[at] ushr shift).toInt())
                    }
                    ends.add(packed.length)
                }
            } finally { codec.end() }
            // superseded by V5.0.9729 — the pages were compared with the numbers alone, so 40,000 rows whose pages came out near
            // that size stayed expanded at twice it (5.0.9728: packedRows9473=0, not deferred). A held row also costs its own
            // object, three array headers and its list slot.
            if (packed.length + rows.size * 4L + WORTH_9729 >= raw + rows.size * ROW_OVERHEAD_9729) return null
            return LaunchPages9473(Array(rows.size) { i -> one.getOrPut(rows[i].mint) { rows[i].mint } }, packed, ends.toLongArray())
        }
    }
}
