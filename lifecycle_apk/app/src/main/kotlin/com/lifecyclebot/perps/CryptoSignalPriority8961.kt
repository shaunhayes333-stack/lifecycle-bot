package com.lifecyclebot.perps

/** Both crypto scans spend their bounded evaluation slots on their own strategy records first. */
internal object CryptoSignalPriority8961 {
    internal class Ranked<T>(val signal: T, val record: Int, val score: Int, val confidence: Int)

    internal fun compare(a: Ranked<*>, b: Ranked<*>): Int = when {
        a.record != b.record -> b.record.compareTo(a.record)
        a.score != b.score -> b.score.compareTo(a.score)
        else -> b.confidence.compareTo(a.confidence)
    }

    fun <T> order(signals: List<T>, limit: Int, recordRank: (T) -> Int,
                  score: (T) -> Int, confidence: (T) -> Int,
                  plausible: (T) -> Boolean = { true }): List<T> {
        val rows = signals.map { Ranked(it, recordRank(it), score(it), confidence(it)) }
        val ranked = NativeCrypto9774.order(rows) { rows.sortedWith(::compare) }
        return CryptoEntryFlow9764.routeFirst(ranked) { plausible(it.signal) }
            .take(limit.coerceAtLeast(0)).map { it.signal }
    }
}
