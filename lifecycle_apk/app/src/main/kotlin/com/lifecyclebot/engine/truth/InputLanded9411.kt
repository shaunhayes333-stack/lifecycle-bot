package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9411 §A_LANDED_LANE_INPUT_RUNS_THE_COIN_AGAIN — owner, 11 Dec 04:14: "address all of this now properly". Report
 * 'Decision path repairs and past winners' (runner section, coin by coin): 48 of the 197 4x+ runners had a lane DEFER at
 * their first read because a fact had not landed — birth / age (PROJECT_SNIPER BIRTH_METADATA_HYDRATING on 21, SHITCOIN
 * NATIVE_AGE_UNOBSERVED on 20), market cap (MANIPULATED 15, other lanes 15), liquidity (4); e.g. 9KURFD +32,012 %, J4UqhJ
 * +8,426 %, BRAVEPEN +8,089 %. 04:08 report (5.0.9402, 33 min): hydrationReeval8343 deferredRemembered=472 queued=39
 * (whyNotQueued LIQUIDITY_STILL_UNREAD=35), NATIVE_AGE_UNOBSERVED_DEFER=62, BIRTH_METADATA_HYDRATING=19. A defer is "re-run
 * when the input lands", but only a curve / pool LIQUIDITY write re-queued a coin (HydrationReeval8343, for the next
 * cycle). A landed supply (the cap is curve price x verified supply, so an unread supply keeps the cap unread) and a
 * landed birth re-ran nothing: the coin waited for its next scheduled pass. Now the native desk remembers, per coin,
 * which inputs its lanes deferred on ([noteOpinions9411]); a landed supply (MCAP), curve reading (MCAP, LIQ) or birth
 * (BIRTH) for a coin that deferred on that input in the last [MEMORY_MS_9411] runs the coin's full pass at once through
 * the fast lane ([ProofLanded9409.rerun9409]), at most once per coin per [ProofLanded9409.SLOT_MS_9409]; the deferral
 * is cleared on the re-run and noted again only if the lanes still defer. Every gate runs; no value is filled in. The
 * report gets how long each coin waited from its deferral to the landing (p50 / p90 per input) — the measure the runner
 * research could not find.
 */
object InputLanded9411 {
    const val MCAP_9411 = "MCAP"
    const val LIQ_9411 = "LIQ"
    const val BIRTH_9411 = "BIRTH"
    /** As HydrationReeval8343.DEFER_MEMORY_MS_8343: a deferral older than this is not re-run on a landing. */
    internal const val MEMORY_MS_9411 = 300_000L
    private const val CAP_9411 = 4_000

    /** mint -> input -> when the lanes deferred on it. */
    private val deferred = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val lastRun = ConcurrentHashMap<String, Long>()
    /** V5.0.9422 — per coin: when its first deferral was noted in this window, and how many re-runs it has had since. */
    private val window9422 = ConcurrentHashMap<String, LongArray>()
    internal const val MAX_RERUNS_9422 = 3L
    private val capped9422 = AtomicLong(0L)
    private val noSupply9422 = AtomicLong(0L)
    private val landed = ConcurrentHashMap<String, AtomicLong>()
    private val reruns = ConcurrentHashMap<String, AtomicLong>()
    private val waits = ConcurrentHashMap<String, java.util.concurrent.ConcurrentLinkedDeque<Long>>()

    /** Pure: the inputs a lane [reason] deferred on (empty when it is not an input deferral). */
    internal fun kinds9411(reason: String): Set<String> {
        val r = reason.uppercase()
        if (!r.contains("DEFER") && !r.contains("HYDRATING")) return emptySet()
        val out = HashSet<String>(2)
        if (r.contains("MCAP_UNHYDRATED")) out += MCAP_9411
        if (r.contains("LIQ_UNHYDRATED")) out += LIQ_9411
        if (r.contains("AGE_UNOBSERVED") || r.contains("BIRTH_METADATA_HYDRATING")) out += BIRTH_9411
        return out
    }

    /** Pure: does a landing at [nowMs] re-run a deferral noted at [deferredAtMs]? */
    internal fun wanted9411(deferredAtMs: Long?, nowMs: Long): Boolean = deferredAtMs != null && nowMs - deferredAtMs in 0L..MEMORY_MS_9411

    /** The native desk's verdicts for [mint]: remember which inputs its lanes deferred on. */
    fun noteOpinions9411(mint: String, reasons: Iterable<String>, nowMs: Long) {
        if (mint.isBlank()) return
        var row: ConcurrentHashMap<String, Long>? = null
        for (reason in reasons) for (k in kinds9411(reason)) {
            if (row == null) {
                if (deferred.size >= CAP_9411 && !deferred.containsKey(mint)) trim9411(nowMs)
                row = deferred.computeIfAbsent(mint) { ConcurrentHashMap(4) }
            }
            row.putIfAbsent(k, nowMs)   // the FIRST deferral's time: the wait is measured from it
        }
    }

    /** [kind] landed for [mint] (a supply, a curve reading, a birth): re-run the coin if its lanes deferred on it. */
    fun landed9411(mint: String, kind: String, nowMs: Long = System.currentTimeMillis(), capReadable9422: Boolean = true) {
        val row = deferred[mint] ?: return
        val at = row[kind]
        if (!wanted9411(at, nowMs)) { if (at != null) row.remove(kind); return }
        // V5.0.9422 — a curve frame re-runs a cap deferral only when the cap can now be read (the curve prices the coin, but the
        // cap is that price x the VERIFIED supply: with no supply the re-run would defer again, every frame, every 10 s)
        if (!capReadable9422) { noSupply9422.incrementAndGet(); return }
        // V5.0.9422 — at most [MAX_RERUNS_9422] re-runs per coin inside [MEMORY_MS_9411] of its first deferral (the lanes note a
        // still-missing input again after each re-run; without this a trading coin whose input never lands re-ran every 10 s)
        val w = window9422.compute(mint) { _, old -> if (old == null || nowMs - old[0] !in 0L..MEMORY_MS_9411) longArrayOf(nowMs, 0L) else old }!!
        if (w[1] >= MAX_RERUNS_9422) { capped9422.incrementAndGet(); return }
        landed.getOrPut(kind) { AtomicLong() }.incrementAndGet()
        val last = lastRun[mint]
        if (last != null && nowMs - last in 0L until ProofLanded9409.SLOT_MS_9409) return
        val f = ProofLanded9409.rerun9409 ?: return
        lastRun[mint] = nowMs
        if (lastRun.size > CAP_9411) lastRun.entries.removeIf { nowMs - it.value !in 0L until ProofLanded9409.SLOT_MS_9409 }
        deferred.remove(mint)   // noted again by the re-run if the lanes still defer
        w[1]++
        if (window9422.size > CAP_9411) window9422.entries.removeIf { nowMs - it.value[0] !in 0L..MEMORY_MS_9411 }
        reruns.getOrPut(kind) { AtomicLong() }.incrementAndGet()
        val q = waits.getOrPut(kind) { java.util.concurrent.ConcurrentLinkedDeque() }
        q.addLast(nowMs - (at ?: nowMs))
        while (q.size > 300) q.pollFirst()
        try { f(mint, nowMs / ProofLanded9409.SLOT_MS_9409) } catch (_: Throwable) {}
    }

    private fun trim9411(nowMs: Long) {
        deferred.entries.removeIf { e -> e.value.values.all { nowMs - it !in 0L..MEMORY_MS_9411 } }
        if (deferred.size >= CAP_9411) deferred.clear()
    }

    fun line9411(): String = "inputLanded9411{" + listOf(MCAP_9411, LIQ_9411, BIRTH_9411).joinToString(" ") { k ->
        val w = waits[k]?.toList().orEmpty()
        "$k{landedOnDeferred=${landed[k]?.get() ?: 0} rerun=${reruns[k]?.get() ?: 0} waitMs p50=${OnChainHolderConcentration7379.quantile9401(w, 0.5)} " +
            "p90=${OnChainHolderConcentration7379.quantile9401(w, 0.9)}}"
    } + " remembered=${deferred.size} capped9422=${capped9422.get()} curveNoSupply9422=${noSupply9422.get()}}"
}
