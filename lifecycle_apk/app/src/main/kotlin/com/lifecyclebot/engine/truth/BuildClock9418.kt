package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9418 §WHERE_A_BUYS_BUILD_SPENDS_ITS_SECONDS — owner, 11 Dec 05:09 ("work thru every item"; Base44 P1-9 "VERIFY FIRST which
 * stage holds the time"). 05:08 report (5.0.9405): exec5s9115 BUY call -> send p50 3.5 s; BIGP (MOONSHOT, PUMP_LOCAL) spent 24.5 s
 * between BUY_QUOTE_TRY (+1.1 s) and BUY_TX_BUILT (+25.6 s); DEXDATA 1.4 s; CxAktBtTwG 0.3 s. The runner hunter's edge is a clock
 * (+21.8 % filled 10 s after its pick, -2.3 % at 70 s), so seconds inside the build are money. That segment holds the local
 * pump.fun build (its curve / account reads) and, when it does not build, PumpPortal's remote build: each is now timed on its own
 * (p50 / p90 / max and the count over 5 s), so the next report names the step. Measurement only.
 */
object BuildClock9418 {
    private val rings = ConcurrentHashMap<String, java.util.concurrent.ConcurrentLinkedDeque<Long>>()

    fun note9418(step: String, ms: Long) {
        if (ms < 0L) return
        val q = rings.getOrPut(step) { java.util.concurrent.ConcurrentLinkedDeque() }
        q.addLast(ms)
        while (q.size > 300) q.pollFirst()
    }

    /** Pure: p50 / p90 / max / over-5-s of [xs] (ms). */
    internal fun summary9418(xs: List<Long>): String {
        if (xs.isEmpty()) return "n=0"
        val s = xs.sorted()
        return "n=${s.size} p50=${s[(s.size - 1) / 2]}ms p90=${s[((s.size - 1) * 0.9).toInt()]}ms max=${s.last()}ms over5s=${s.count { it > 5_000L }}"
    }

    fun line9418(): String = "buildClock9418{" + rings.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}{${summary9418(it.value.toList())}}" } + "}"
}
