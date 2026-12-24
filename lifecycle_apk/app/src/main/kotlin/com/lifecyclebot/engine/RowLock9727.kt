package com.lifecyclebot.engine

/**
 * V5.0.9727 §ONE_COIN_WAITS_FOR_ITSELF — P0-01 / P0-03 of the 24 Dec repair order. Every pass held the app-wide
 * `status.tokens` monitor while it wrote one coin's price, canonical mark, forensic lines and seven lane updates, and
 * intake held it across the metadata-cache and archive reads. The map is a ConcurrentHashMap: the monitor protected
 * nothing but that one row. 5.0.9724, 23 Dec: 25 parallel passes queued on it — a coin refused by one comparison took
 * p90 3.7 s and 22 s at worst (EXIT_ENTRY_ZONE_9628), PAIR_TO_V3 p90 4.0 s — and the held-position mark reader, which
 * took the same monitor three times per position, queued behind discovery.
 *
 * One coin's writers still run one at a time; two coins share a stripe only by hash.
 */
internal object RowLock9727 {
    private val stripes = Array(1024) { Any() }
    fun of(mint: String): Any { val h = mint.hashCode(); return stripes[(h xor (h ushr 16)) and 1023] }
}
