package com.lifecyclebot.engine

import java.io.PrintWriter
import java.io.Writer
import java.util.concurrent.atomic.AtomicInteger

/** Report and logging helpers only. No position, trade or admission state. */
internal object Diagnostics9644 {
    private val punctuation = Regex("[^A-Z0-9_]")

    // Preserve the original order for Unicode expansion, trimming and the 64-unit cut.
    fun refusalKey(reason: String): String {
        if (reason.length <= 64 && reason.all { it in 'A'..'Z' || it in '0'..'9' || it == '_' }) return reason
        return reason.substringBefore(':').trim().uppercase().replace(punctuation, "_").take(64)
    }

    /** One counter is shared by the ordinary and error limits. Zero means no slot. */
    fun reserve(pending: AtomicInteger, limit: Int): Int {
        while (true) {
            val n = pending.get()
            if (n >= limit) return 0
            if (pending.compareAndSet(n, n + 1)) return n + 1
        }
    }

    // Stop traversal when the stored prefix is complete. One signal per call, no shared exception state.
    private class PrefixComplete : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    /** SQLite stores the first 2,000 UTF-16 units. Avoid buffering the discarded tail. */
    fun stackPrefix(error: Throwable): String {
        val prefix = StringBuilder(512)
        val sink = object : Writer() {
            override fun write(str: String, off: Int, len: Int) {
                val n = minOf(2000 - prefix.length, len)
                if (n > 0) prefix.append(str, off, off + n)
                if (prefix.length == 2000) throw PrefixComplete()
            }
            override fun write(buf: CharArray, off: Int, len: Int) {
                val n = minOf(2000 - prefix.length, len)
                if (n > 0) prefix.append(buf, off, n)
                if (prefix.length == 2000) throw PrefixComplete()
            }
            override fun flush() = Unit
            override fun close() = Unit
        }
        try {
            PrintWriter(sink).use { error.printStackTrace(it) }
        } catch (_: PrefixComplete) {
            check(prefix.length == 2000)
        }
        return prefix.toString()
    }
}
