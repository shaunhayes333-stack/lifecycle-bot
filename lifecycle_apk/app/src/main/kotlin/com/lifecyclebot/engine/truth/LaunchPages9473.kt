package com.lifecyclebot.engine.truth

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** A lossless idle representation. Same mint references, order, timestamps and raw IEEE-754 bits.
 * Only the synchronized warm/refit owners touch the book. Live inference uses the fitted policy. */
internal class LaunchPages9473 private constructor(
    private val mints: Array<String>, private val pages: List<ByteArray>
) {
    val size get() = mints.size
    val bytes = pages.sumOf { it.size }
    fun restore(): ArrayList<LaunchAge9073.Row9073> {
        val rows = ArrayList<LaunchAge9073.Row9073>(size)
        for (page in pages) DataInputStream(InflaterInputStream(page.inputStream()).buffered()).use { input ->
            fun numbers() = DoubleArray(input.readUnsignedShort()) { Double.fromBits(input.readLong()) }
            repeat(minOf(size - rows.size, PAGE)) {
                val mint = mints[rows.size]
                val born = input.readLong()
                val age = input.readInt()
                val x = numbers()
                val flags = BooleanArray(input.readUnsignedShort()) { input.readBoolean() }
                rows.add(LaunchAge9073.Row9073(mint, born, age, x, flags, numbers()))
            }
            check(input.read() == -1)
        }
        check(rows.size == size)
        return rows
    }
    companion object {
        private const val PAGE = 256
        fun pack(rows: List<LaunchAge9073.Row9073>): LaunchPages9473? {
            if (rows.isEmpty()) return null
            val pages = ArrayList<ByteArray>()
            var raw = 0L
            val codec = Deflater(Deflater.BEST_SPEED)
            try {
                for (base in rows.indices step PAGE) {
                    val bytes = ByteArrayOutputStream(32768)
                    codec.reset()
                    DataOutputStream(DeflaterOutputStream(bytes, codec, 8192).buffered()).use { out ->
                        fun numbers(a: DoubleArray) {
                            require(a.size <= 65535)
                            out.writeShort(a.size)
                            for (v in a) out.writeLong(v.toRawBits())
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
                    }
                    pages.add(bytes.toByteArray())
                }
            } finally { codec.end() }
            if (pages.sumOf { it.size.toLong() } + rows.size * 8L >= raw) return null
            return LaunchPages9473(Array(rows.size) { rows[it].mint }, pages)
        }
    }
}
