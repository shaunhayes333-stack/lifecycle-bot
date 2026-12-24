package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9238 §EVERY_PASS_SAYS_WHERE_ITS_SECONDS_WENT — 01:35 report (5.0.9230): `fireTrace9209 slotAt p50 5.1 s passEndAt
 * p50 82.0 s p90 132.1 s`: an armed fire got its fast-lane slot five seconds after its trigger print and its first full
 * pipeline pass returned about 77 s later; `avgCycle=9571ms`, worst cycle 87.8 s, `SUPERVISOR_WORKER_TIMEOUT` 656 in an hour.
 * No record says which part of `processTokenCycle` takes the time, so nothing can be cut without guessing. This splits every
 * pass into its stages (entry checks; the DexScreener pair read; pair to V3; V3; native core; lanes and the gates to the
 * pass's end) and keeps, per stage, the last 600 durations. Measurement only.
 */
object CycleClock9238 {
    /**
     * V5.0.9678 (P0-03) — per-stage microsecond/nanosecond instrumentation for PAIR_TO_V3.
     */
    object PairToV3Timers9678 {
        private val n = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
        private val sumNs = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()
        private val maxNs = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

        inline fun <T> measure(stage: String, block: () -> T): T {
            val t0 = System.nanoTime()
            return try {
                block()
            } finally {
                record(stage, (System.nanoTime() - t0).coerceAtLeast(0L))
            }
        }

        fun record(stage: String, elapsedNs: Long) {
            n.getOrPut(stage) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()
            sumNs.getOrPut(stage) { java.util.concurrent.atomic.AtomicLong(0L) }.addAndGet(elapsedNs)
            maxNs.getOrPut(stage) { java.util.concurrent.atomic.AtomicLong(0L) }.accumulateAndGet(elapsedNs) { a, b -> maxOf(a, b) }
        }

        fun snapshotLine(): String {
            if (n.isEmpty()) return "pairToV3Stages9678{none}"
            return "pairToV3Stages9678{" + n.keys.sorted().joinToString(" ") { k ->
                val count = n[k]?.get() ?: 0L
                val avgMs = if (count > 0L) (sumNs[k]?.get() ?: 0L) / count / 1_000_000.0 else 0.0
                val maxMs = (maxNs[k]?.get() ?: 0L) / 1_000_000.0
                "$k[n=$count avg=${"%.2f".format(java.util.Locale.US, avgMs)}ms max=${"%.2f".format(java.util.Locale.US, maxMs)}ms]"
            } + "}"
        }
    }
    private const val KEEP = 600
    private const val WAITED_MS_9727 = 20L
    private class Ring { val ms = LongArray(KEEP); var n = 0L }
    private val rings = ConcurrentHashMap<String, Ring>()
    data class Identity9508(val mint: String, val origin: String, val generation: Long,
                            val paper: Boolean, val startedAtMs: Long)
    private data class Worst9508(val ms: Long, val stages: String, val identity: Identity9508?, val passId: Long,
                                 val children: String, val childOverflow: Int)
    private val worst = AtomicReference(Worst9508(0L, "-", null, 0L, "-", 0))
    private val passSequence9508 = AtomicLong()
    private val passBinding9508 = ThreadLocal<Pass9238?>()
    internal fun currentPass9508(): Pass9238? = passBinding9508.get()
    internal fun recordChild9508(pass: Pass9238?, stage: String, ms: Long) {
        if (pass != null && passBinding9508.get() === pass) pass.child9508(stage, ms)
    }

    /** One pass's stages, in order; [stages] holds (stage, ms) pairs. */
    class Pass9238(val t0: Long = System.nanoTime(), val identity9508: Identity9508? = null) {
        val passId9508 = passSequence9508.incrementAndGet()
        var last = t0
        val stages = ArrayList<Pair<String, Long>>(8)
        // Fixed capacity, no per-call Pair/map/JSON allocation. Nested child intervals
        // overlap their parent and are never added to the whole-pass duration.
        private val childNames9508 = arrayOfNulls<String>(32)
        private val childMs9508 = LongArray(32)
        private val childCalls9508 = IntArray(32)
        private var childSize9508 = 0
        internal var timedStage9508: String? = null
        internal var childOverflow9508 = 0
            private set
        internal fun child9508(stage: String, ms: Long) {
            var index = 0
            while (index < childSize9508 && childNames9508[index] != stage) index++
            if (index == childSize9508) {
                if (index == childNames9508.size) { childOverflow9508++; return }
                childNames9508[index] = stage
                childSize9508++
            }
            childMs9508[index] += ms
            childCalls9508[index]++
        }
        internal fun childLine9508(): String = if (childSize9508 == 0) "-" else buildString {
            for (index in 0 until childSize9508) {
                if (index > 0) append('>')
                append(childNames9508[index]).append('=').append(childMs9508[index])
                    .append("ms/").append(childCalls9508[index])
            }
        }
        // V5.0.9261 — while the allocation meter's window is open, the bytes this thread allocated in each stage
        private val metered9261 = AllocMeter9261.open9261()
        private var lastBytes9261 = if (metered9261) AllocMeter9261.threadBytes9261() else 0L
        val bytes9261 = ArrayList<Pair<String, Long>>(if (metered9261) 8 else 0)
        fun mark(stage: String) {
            DecisionAnswers9727.renew()   // V5.0.9727 — the stage applied its data: the next one asks afresh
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
        var observed = worst.get()
        if (total <= observed.ms) return
        val candidate = Worst9508(total, p.stages.joinToString(">") { "${it.first}=${it.second}" },
            p.identity9508, p.passId9508, p.childLine9508(), p.childOverflow9508)
        while (total > observed.ms) {
            if (worst.compareAndSet(observed, candidate)) return
            observed = worst.get()
        }
    }

    /** Only around the non-suspending production pass; always restore a nested caller's binding. */
    fun <T> withPass9508(pass: Pass9238, block: () -> T): T {
        val previous = passBinding9508.get()
        passBinding9508.set(pass)
        try { return DecisionAnswers9727.decide(pass.identity9508?.mint.orEmpty(), block) } finally {
            if (previous == null) passBinding9508.remove() else passBinding9508.set(previous)
        }
    }

    /** The DexScreener pair read alone, timed around its call. */
    fun <T> timed9238(stage: String, block: () -> T): T {
        val pass = currentPass9508()
        val previousStage = pass?.timedStage9508
        if (pass != null) pass.timedStage9508 = stage
        val t0 = System.nanoTime()
        try { return block() } finally {
            val elapsed = (System.nanoTime() - t0) / 1_000_000L
            if (elapsed >= WAITED_MS_9727) DecisionAnswers9727.renew()   // V5.0.9727 — a read that waited may have brought new facts
            if (pass != null) pass.timedStage9508 = previousStage
            add(stage, elapsed)
            recordChild9508(pass, stage, elapsed)
        }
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
        val retained = worst.get()
        val identity = retained.identity
        val joined = if (identity == null) "identity=UNKNOWN" else
            "mint=${identity.mint} origin=${identity.origin} generation=${identity.generation} " +
                "mode=${if (identity.paper) "PAPER" else "LIVE"} startedAtMs=${identity.startedAtMs}"
        return "cycleClock9238[$parts worst{${retained.ms}ms ${retained.stages}} " +
            "worstPass9508{passId=${retained.passId} $joined childMs{${retained.children}} childOverflow=${retained.childOverflow}} " +
            "rule=every processTokenCycle pass split into its stages; child intervals may overlap; measurement only]"
    }

    internal fun resetForTest9508() {
        rings.clear()
        worst.set(Worst9508(0L, "-", null, 0L, "-", 0))
        passBinding9508.remove()
    }
}
