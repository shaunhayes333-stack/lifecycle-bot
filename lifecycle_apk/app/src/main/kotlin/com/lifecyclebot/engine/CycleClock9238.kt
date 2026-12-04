package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9238 §EVERY_PASS_SAYS_WHERE_ITS_SECONDS_WENT — 01:35 report (5.0.9230): `fireTrace9209 slotAt p50 5.1 s passEndAt
 * p50 82.0 s p90 132.1 s`: an armed fire got its fast-lane slot five seconds after its trigger print and its first full
 * pipeline pass returned about 77 s later; `avgCycle=9571ms`, worst cycle 87.8 s, `SUPERVISOR_WORKER_TIMEOUT` 656 in an hour.
 * No record says which part of `processTokenCycle` takes the time, so nothing can be cut without guessing. This splits every
 * pass into its stages (entry checks; the DexScreener pair read; pair to V3; V3; native core; lanes and the gates to the
 * pass's end) and keeps, per stage, the last 600 durations. Measurement only.
 */
object CycleClock9238 {
    private const val KEEP = 600
    private class Ring { val ms = LongArray(KEEP); var n = 0L }
    private val rings = ConcurrentHashMap<String, Ring>()
    @Volatile private var worst: Pair<Long, String> = 0L to "-"

    /** One pass's stages, in order; [stages] holds (stage, ms) pairs. */
    class Pass9238(val t0: Long = System.nanoTime()) {
        var last = t0
        val stages = ArrayList<Pair<String, Long>>(8)
        // V5.0.9261 — while the allocation meter's window is open, the bytes this thread allocated in each stage
        private val metered9261 = AllocMeter9261.open9261()
        private var lastBytes9261 = if (metered9261) AllocMeter9261.threadBytes9261() else 0L
        val bytes9261 = ArrayList<Pair<String, Long>>(if (metered9261) 8 else 0)
        fun mark(stage: String) {
            val now = System.nanoTime()
            stages += stage to (now - last) / 1_000_000L
            last = now
            if (metered9261) {
                val b = AllocMeter9261.threadBytes9261()
                if (b >= lastBytes9261) bytes9261 += stage to (b - lastBytes9261)
                lastBytes9261 = b
            }
        }
    }

    private fun add(stage: String, ms: Long) {
        val r = rings.computeIfAbsent(stage) { Ring() }
        synchronized(r) { r.ms[(r.n % KEEP).toInt()] = ms; r.n++ }
    }

    /** BotService.processTokenCycleTraced8869: the pass ended ([origin]: fast lane or supervisor). */
    fun record9238(p: Pass9238, origin: String) {
        p.mark("TAIL_LANES_AND_GATES")
        val total = (p.last - p.t0) / 1_000_000L
        for ((s, ms) in p.stages) add(s, ms)
        if (p.bytes9261.isNotEmpty()) AllocMeter9261.notePass9261(p.bytes9261)   // V5.0.9261
        add("TOTAL", total)
        add("TOTAL_$origin", total)
        if (total > worst.first) worst = total to p.stages.joinToString(">") { "${it.first}=${it.second}" }
    }

    /** The DexScreener pair read alone, timed around its call. */
    fun <T> timed9238(stage: String, block: () -> T): T {
        val t0 = System.nanoTime()
        try { return block() } finally { add(stage, (System.nanoTime() - t0) / 1_000_000L) }
    }

    /** Pure: p50 / p90 / max of [v]. */
    internal fun quantiles9238(v: LongArray): Triple<Long, Long, Long> {
        if (v.isEmpty()) return Triple(-1L, -1L, -1L)
        val s = v.sorted()
        return Triple(s[(s.size - 1) / 2], s[((s.size - 1) * 0.9).toInt()], s.last())
    }

    fun statusLine9238(): String {
        val parts = rings.entries.sortedBy { it.key }.joinToString(" ") { (k, r) ->
            val v = synchronized(r) { r.ms.copyOf(minOf(r.n, KEEP.toLong()).toInt()) }
            val (p50, p90, mx) = quantiles9238(v)
            "$k{n=${r.n} p50=${p50}ms p90=${p90}ms max=${mx}ms}"
        }.ifBlank { "-" }
        return "cycleClock9238[$parts worst{${worst.first}ms ${worst.second}} rule=every processTokenCycle pass split into its stages; measurement only]"
    }
}
