package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer

/**
 * V5.0.9961 (R621) — a set of 64-bit keys (a string's FNV-1a hash) in a NativeMemory9729 block, outside the heap: one long a
 * slot, open addressing, rebuilt twice as large past half full. Used to answer "is there anything stored for this key?" before
 * a SQLite read is made for it (HiveSqlRows8681, CoinGrades9286): most such reads found nothing.
 *
 * A hash says "maybe" for a key it holds and "no" for one it does not: two different strings can share a hash (about one in
 * 2^64), so a "maybe" still goes to the table; a "no" is exact. Thread-safe (one lock).
 */
internal class NativeKeySet9961(private val name: String, initial: Int = 1_024) {
    private var cap = Integer.highestOneBit(initial.coerceAtLeast(64) * 2 - 1).coerceAtLeast(64)
    private var buf: ByteBuffer = NativeMemory9729.block(cap * 8)
    var size = 0; private set

    init { NativeMemory9729.holder(name) { synchronized(this) { cap.toLong() * 8L } } }

    @Synchronized fun add(key: String) = addHash(hash9961(key))

    @Synchronized private fun addHash(h0: Long) {
        val h = if (h0 == 0L) 1L else h0
        if ((size + 1) * 2 > cap) grow()
        var i = slot(h)
        while (true) {
            val x = buf.getLong(i * 8)
            if (x == h) return
            if (x == 0L) { buf.putLong(i * 8, h); size++; return }
            i = (i + 1) and (cap - 1)
        }
    }

    @Synchronized fun mayHold(key: String): Boolean = mayHoldHash(hash9961(key))

    @Synchronized private fun mayHoldHash(h0: Long): Boolean {
        val h = if (h0 == 0L) 1L else h0
        var i = slot(h)
        while (true) {
            val x = buf.getLong(i * 8)
            if (x == h) return true
            if (x == 0L) return false
            i = (i + 1) and (cap - 1)
        }
    }

    @Synchronized fun clear() { for (i in 0 until cap) buf.putLong(i * 8, 0L); size = 0 }

    private fun slot(h: Long): Int = ((h xor (h ushr 29)) * -0x61c8864680b583ebL ushr 40).toInt() and (cap - 1)

    private fun grow() {
        val old = buf; val oldCap = cap
        cap = oldCap * 2
        buf = NativeMemory9729.block(cap * 8)
        size = 0
        for (i in 0 until oldCap) { val x = old.getLong(i * 8); if (x != 0L) addHash(x) }
    }

    companion object {
        /** Pure: FNV-1a over the key's characters. */
        fun hash9961(s: String): Long {
            var h = -0x340D631B7BDDDCDBL
            for (c in s) { h = (h xor c.code.toLong()) * 0x100000001B3L }
            return h
        }
    }
}
