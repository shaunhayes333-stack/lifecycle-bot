package com.lifecyclebot.perps

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Bounded parallel observation, one owner of analysis, ranking and orders.
 * Never queue an entire universe of deferred jobs. A slow response has no
 * authority to hold up a completed response, or to write into a later book.
 */
internal object CryptoStaticScan9774 {
    private const val READERS = 4

    internal class Budget(private val limit: Int = 50) {
        var remaining = limit
            private set

        fun select(count: Int): Int {
            val take = count.coerceIn(0, remaining)
            remaining -= take
            return take
        }
    }

    suspend fun <M, D : Any> readReady(
        markets: List<M>, current: () -> Boolean, fetch: suspend (M) -> D?,
        accept: suspend (List<Pair<M, D>>) -> Unit,
    ) = coroutineScope {
        if (markets.isEmpty() || !current()) return@coroutineScope
        val index = AtomicInteger()
        val ready = Channel<Pair<Int, D>>(READERS)
        val producer = launch {
            coroutineScope {
                repeat(minOf(READERS, markets.size)) {
                    launch {
                        while (current()) {
                            val i = index.getAndIncrement()
                            if (i >= markets.size) break
                            val quote = fetch(markets[i]) ?: continue
                            if (current()) ready.send(i to quote)
                        }
                    }
                }
            }
        }
        producer.invokeOnCompletion { cause -> ready.close(cause) }
        try {
            for (first in ready) {
                if (!current()) break
                // Rank the complete set already available. Stable ties use the original market order.
                val window = arrayListOf(first)
                while (window.size <= READERS) {
                    val next = ready.tryReceive().getOrNull() ?: break
                    window.add(next)
                }
                window.sortBy { it.first }
                if (current()) accept(window.map { (i, quote) -> markets[i] to quote })
            }
        } finally {
            producer.cancel()
            ready.cancel()
        }
    }
}

/** Diagnostic clocks only. Retries of one setup retain the first signal time;
 * a different book, strategy, direction or input revision cannot claim it.
 * Missing, backward or evicted clocks never create a measured fill. */
internal class CryptoSignalClock9774 {
    data class Key(val epoch: Long, val asset: String, val strategy: String, val direction: String, val revision: Long)
    private val starts = object : LinkedHashMap<Key, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Long>): Boolean = size > 4096
    }

    @Synchronized fun record(key: Key, at: Long, now: Long, begin: Boolean, confirmed: Boolean): Long? {
        val previous = starts[key]
        val mark = if (begin && at in 1..now) minOf(previous ?: at, at) else previous
        if (confirmed) starts.remove(key) else if (begin && mark != null) starts[key] = mark
        return mark?.takeIf { it <= now }
    }

    companion object {
        fun band(ms: Long?): String = when {
            ms == null || ms < 0L -> "UNKNOWN"
            ms < 5_000L -> "UNDER_5S"
            ms < 10_000L -> "UNDER_10S"
            else -> "LATE"
        }
    }
}
