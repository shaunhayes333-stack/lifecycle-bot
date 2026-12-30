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
 * the fast lane ([ProofLanded9409.rerun9409]), once per input per [ProofLanded9409.SLOT_MS_9409]. Only that
 * deferral is cleared and noted again only if the lanes still defer. Every gate runs; no value is filled in. The
 * report gets how long each coin waited from its deferral to the landing (p50 / p90 per input) — the measure the runner
 * research could not find.
 */
object InputLanded9411 {
    const val MCAP_9411 = "MCAP"
    const val LIQ_9411 = "LIQ"
    const val BIRTH_9411 = "BIRTH"
    /**
     * V5.0.9893 (R910) — a lane waited on the coin's own trades (too few prints to state its volume, buy share or move).
     * Its next executed print answers the wait (TradeTape8100.add8169). Remembered for the coin's launch hour, not 300 s:
     * 9ZhVhB printed twice at launch, then nothing until 9 min 50 s, and ran x19.4 at 29 min 40 s; Starknet sat flat to
     * 10 min and printed x8.25 at 20 min. A 300 s memory had forgotten both before their first move.
     */
    const val TAPE_9411 = "TAPE"
    /** As HydrationReeval8343.DEFER_MEMORY_MS_8343: a deferral older than this is not re-run on a landing. */
    internal const val MEMORY_MS_9411 = 300_000L
    internal const val TAPE_MEMORY_MS_9893 = 60L * 60_000L

    /**
     * Pure: how long a deferral on [kind] is remembered. V5.0.9893 (R910, R86 amended) — a wait on the coin's own trades or
     * on its birth is kept for its launch hour: HNzERF and 6E2mMA read SHITCOIN NATIVE_AGE_UNOBSERVED_DEFER at 13 s and 7 s
     * of age; a birth that lands after 300 s re-ran nothing, and both ran inside the hour. Supply and liquidity keep 300 s.
     */
    internal fun memoryMs9893(kind: String): Long = if (kind == TAPE_9411 || kind == BIRTH_9411) TAPE_MEMORY_MS_9893 else MEMORY_MS_9411
    private const val CAP_9411 = 4_000

    /** mint -> input -> when the lanes deferred on it. */
    private val deferred = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    /** V5.0.9422 — per coin: when its first deferral was noted in this window, and how many re-runs it has had since. */
    private class Budget(val start: Long) {
        val last = LongArray(4) { Long.MIN_VALUE }
        var used = 0
    }
    private val window9422 = ConcurrentHashMap<String, Budget>()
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
        if (OwnTape9893.tapeWait9893(r)) out += TAPE_9411
        return out
    }

    /** Pure: does a landing at [nowMs] re-run a deferral on [kind] noted at [deferredAtMs]? */
    internal fun wanted9411(deferredAtMs: Long?, nowMs: Long, kind: String = MCAP_9411): Boolean =
        deferredAtMs != null && nowMs - deferredAtMs in 0L..memoryMs9893(kind)

    /** Preserve the chain clock. A delayed but still current first answer may predate
     * the request. A stale frame or a zero reserve cannot answer a liquidity wait. */
    internal fun curveAnswers9411(mint: String, kind: String, observedAtMs: Long, realSol: Double, nowMs: Long): Boolean =
        wanted9411(deferred[mint]?.get(kind), nowMs) && observedAtMs > 0L &&
            nowMs - observedAtMs in 0L..MEMORY_MS_9411 &&
            (kind == MCAP_9411 || kind == LIQ_9411 && realSol.isFinite() && realSol > 0.0)

    /** The native desk's verdicts for [mint]: remember which inputs its lanes deferred on. */
    fun noteOpinions9411(mint: String, reasons: Iterable<String>, nowMs: Long) {
        if (mint.isBlank()) return
        for (reason in reasons) for (k in kinds9411(reason)) {
            if (deferred.size >= CAP_9411 && !deferred.containsKey(mint)) trim9411(nowMs)
            deferred.compute(mint) { _, old ->
                val row = old ?: ConcurrentHashMap(4)
                // An expired first observation cannot swallow the next real deferral.
                val first = row[k]
                if (first == null || nowMs - first > memoryMs9893(k)) row[k] = nowMs
                row
            }
        }
    }

    private fun index(kind: String): Int = when (kind) {
        MCAP_9411 -> 0
        LIQ_9411 -> 1
        BIRTH_9411 -> 2
        TAPE_9411 -> 3
        else -> -1
    }

    /** Atomically consume just the input that landed. A supply and a birth landing a millisecond apart
     * must not erase each other or share a fast-lane claim. All three still share one bounded budget. */
    fun landed9411(mint: String, kind: String, nowMs: Long = System.currentTimeMillis(), capReadable9422: Boolean = true) {
        val i = index(kind)
        if (i < 0 || !deferred.containsKey(mint)) return
        val f = ProofLanded9409.rerun9409 ?: return
        var acceptedAt: Long? = null
        deferred.computeIfPresent(mint) { _, row ->
            val at = row[kind] ?: return@computeIfPresent row
            if (nowMs < at) return@computeIfPresent row
            if (!wanted9411(at, nowMs, kind)) {
                row.remove(kind)
                return@computeIfPresent row.takeUnless { it.isEmpty() }
            }
            if (!capReadable9422) { noSupply9422.incrementAndGet(); return@computeIfPresent row }
            val w = window9422.compute(mint) { _, old ->
                if (old == null || nowMs - old.start > MEMORY_MS_9411) Budget(nowMs) else old
            }!!
            val prev = w.last[i]
            if (w.used >= MAX_RERUNS_9422) { capped9422.incrementAndGet(); return@computeIfPresent row }
            landed.getOrPut(kind) { AtomicLong() }.incrementAndGet()
            if (nowMs < w.start || prev != Long.MIN_VALUE && nowMs - prev < ProofLanded9409.SLOT_MS_9409)
                return@computeIfPresent row
            // A second mutable curve update cannot consume the only remaining turn for pending birth.
            if (prev != Long.MIN_VALUE && w.used + row.keys.count {
                    it != kind && wanted9411(row[it], nowMs, it) && w.last[index(it)] == Long.MIN_VALUE
                } >= MAX_RERUNS_9422) return@computeIfPresent row
            row.remove(kind)
            w.last[i] = nowMs
            w.used++
            acceptedAt = at
            row.takeUnless { it.isEmpty() }
        }
        val at = acceptedAt ?: return
        if (window9422.size > CAP_9411) window9422.entries.removeIf { nowMs - it.value.start > MEMORY_MS_9411 }
        // Negative keys are reserved for hydrated inputs. Safety proof keys are positive.
        try { f(mint, -(nowMs / ProofLanded9409.SLOT_MS_9409 * 4L + i + 1L)) }
        catch (_: Throwable) {
            deferred.compute(mint) { _, old ->
                val row = old ?: ConcurrentHashMap(4)
                window9422[mint]?.let { w ->
                    if (w.last[i] == nowMs) {
                        w.last[i] = Long.MIN_VALUE
                        w.used--
                        row.putIfAbsent(kind, at)
                    }
                }
                row
            }
            return
        }
        reruns.getOrPut(kind) { AtomicLong() }.incrementAndGet()
        val q = waits.getOrPut(kind) { java.util.concurrent.ConcurrentLinkedDeque() }
        q.addLast(nowMs - at)
        while (q.size > 300) q.pollFirst()
    }

    private fun trim9411(nowMs: Long) {
        deferred.entries.removeIf { e -> e.value.all { (k, at) -> nowMs - at > memoryMs9893(k) } }
        // Never wipe thousands of unrelated pending mints to admit one new wait.
        if (deferred.size >= CAP_9411) deferred.keys.firstOrNull()?.let { deferred.remove(it) }
    }

    fun line9411(): String = "inputLanded9411{" + listOf(MCAP_9411, LIQ_9411, BIRTH_9411, TAPE_9411).joinToString(" ") { k ->
        val w = waits[k]?.toList().orEmpty()
        "$k{landedOnDeferred=${landed[k]?.get() ?: 0} rerun=${reruns[k]?.get() ?: 0} waitMs p50=${OnChainHolderConcentration7379.quantile9401(w, 0.5)} " +
            "p90=${OnChainHolderConcentration7379.quantile9401(w, 0.9)}}"
    } + " remembered=${deferred.size} capped9422=${capped9422.get()} curveNoSupply9422=${noSupply9422.get()}}"
}
