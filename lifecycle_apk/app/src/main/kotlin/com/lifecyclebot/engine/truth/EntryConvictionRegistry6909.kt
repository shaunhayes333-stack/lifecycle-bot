package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9866 — local evidence is consumed in the resolver that computes it.
 * The old mint/lane/mode map has no production reader and cannot identify
 * overlapping candidate versions. Keep legacy lookup only for backward
 * compatibility; never write that map on the active order sizing path.
 */
object EntryConvictionRegistry6909 {

    /** Beyond this an entry decision is stale and conviction is unknown. */
    private const val TTL_MS = 60_000L
    private const val MAX_KEYS = 4_000
    private const val SWEEP_INTERVAL_MS = 30_000L

    private class Stamp(val conviction: Double, val atMs: Long)

    private val byMint = ConcurrentHashMap<String, Stamp>()
    private val lastSweepMs = AtomicLong(0L)
    private val stamps = AtomicLong(0L)
    private val reads = AtomicLong(0L)
    private val hits = AtomicLong(0L)
    private val localLive9866 = AtomicLong()
    private val localPaper9866 = AtomicLong()
    private val explicit9866 = AtomicLong()
    private val unknown9866 = AtomicLong()

    /**
     * Exactly the prior resolver's choice, without a per-mint String/Stamp,
     * CHM insertion, timer read or map sweep. Counters describe the value's
     * source, not evidence strength; no new gate and no cross-candidate read.
     */
    fun resolveLocal9866(explicit: Double, local: Double, hasMint: Boolean, paperMode: Boolean): Double {
        if (explicit.isFinite() && explicit < 1.0) {
            explicit9866.incrementAndGet()
            return explicit
        }
        if (hasMint) {
            (if (paperMode) localPaper9866 else localLive9866).incrementAndGet()
            return local
        }
        unknown9866.incrementAndGet()
        return 1.0
    }

    private fun sweep(nowMs: Long) {
        if (byMint.size < MAX_KEYS && nowMs - lastSweepMs.get() < SWEEP_INTERVAL_MS) return
        lastSweepMs.set(nowMs)
        try {
            val it = byMint.entries.iterator()
            while (it.hasNext()) {
                if (nowMs - it.next().value.atMs > TTL_MS) it.remove()
            }
        } catch (_: Throwable) {}
    }

    /** Record the evidence-only conviction product for an in-flight entry. */
    fun stamp6909(mint: String, conviction: Double, lane: String, mode: String) {
        val key = "${mode.uppercase()}|${CanonicalLaneIdentity6506.canonical(lane)}|${mint.trim()}"
        if (mint.isBlank()) return
        if (!conviction.isFinite() || conviction < 0.0) return
        val now = System.currentTimeMillis()
        try { sweep(now) } catch (_: Throwable) {}
        if (byMint.size >= MAX_KEYS && !byMint.containsKey(key)) byMint.entries.minByOrNull { it.value.atMs }?.let { byMint.remove(it.key, it.value) }
        byMint[key] = Stamp(conviction.coerceIn(0.0, 1.0), now)
        stamps.incrementAndGet()
    }

    /**
     * Conviction for a mint, or 1.0 when unknown or stale.
     *
     * 1.0 is deliberately the "unknown" value rather than 0.0: an absent
     * stamp must never be read as "no conviction", because that would turn a
     * missing signal into a refusal and choke every caller that does not
     * participate in this registry.
     */
    fun convictionFor6909(mint: String, lane: String, mode: String): Double {
        val key = "${mode.uppercase()}|${CanonicalLaneIdentity6506.canonical(lane)}|${mint.trim()}"
        if (mint.isBlank()) return 1.0
        reads.incrementAndGet()
        val s = byMint[key] ?: return 1.0
        if (System.currentTimeMillis() - s.atMs > TTL_MS) return 1.0
        hits.incrementAndGet()
        return s.conviction
    }

    fun statusLine(): String =
        "tracked=${byMint.size} stamps=${stamps.get()} reads=${reads.get()} hits=${hits.get()} ttlMs=$TTL_MS localLive9866=${localLive9866.get()} localPaper9866=${localPaper9866.get()} explicit9866=${explicit9866.get()} unknown9866=${unknown9866.get()}"

    internal fun clearForTest() {
        byMint.clear(); stamps.set(0L); reads.set(0L); hits.set(0L); lastSweepMs.set(0L)
        localLive9866.set(0L); localPaper9866.set(0L); explicit9866.set(0L); unknown9866.set(0L)
    }
}
