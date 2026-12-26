package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.ForensicLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.7236 §MARK_IDENTITY_REPAIR_AUTHORITY — operator directive:
 *
 *   "Mark Identity everywhere: it needs to CORRECT the data so the stop
 *    can fire correctly. Don't just skip."
 *
 * PURPOSE — when TokenMetricsAuthority7069 stamps a mark as
 * identity-broken (implied vs reported price disagreement, unverifiable
 * cascade), the exit path historically had two bad options:
 *   1. Fire the stop with a corrupt currentPrice → catastrophic false
 *      -N% closures on -1.5% market moves (EYMBTN 5.0.7229).
 *   2. Skip the stop entirely → a real -20% move goes unstopped.
 *
 * Neither option lifts trade quality. The correct third option is to
 * REPAIR the mark before firing: consult the PriceResolverFallback
 * cascade (DexScreener → GeckoTerminal → Jupiter price → Raydium →
 * Pump.fun) for a corroborated fresh price, cache it, and expose it to
 * consumers. If a repair succeeds within the staleness window, exit
 * evaluators use the repaired price rather than the broken one.
 *
 * SCOPE — additive; never modifies the observed mark in place, only
 * publishes a repaired shadow-price consumers may query.
 *
 * TIMING — repair is fire-and-forget from the observation site so the
 * hot path never blocks on network I/O. The repaired value is available
 * to the NEXT tick of the exit evaluator, which is <5s. For a token
 * whose mark just went identity-broken, that is fast enough — the
 * repair races the next stop evaluation, not the market.
 */
object MarkIdentityRepairAuthority7236 {

    /** Cached repaired price is trusted for this window. */
    private const val REPAIR_FRESH_MS: Long = 30_000L

    /**
     * Repair attempts for the same mint are debounced.
     * V5.0.8169 — 3 s -> 6 s: the price cascade answers null for 5 s after it last priced a mint
     * (PriceResolverFallback hot cache), so a 3 s retry was a guaranteed counted failure.
     */
    private const val REPAIR_DEBOUNCE_MS: Long = 6_000L

    internal data class Repaired(
        val priceUsd: Double,
        val source: String,
        val tsMs: Long,
        // A cache write is not a new market observation. Zero means the
        // producer did not supply a source clock, so it cannot refute a stop.
        val sourceObservedAtMs9311: Long = 0L,
    )

    private val cache = ConcurrentHashMap<String, Repaired>()
    private val lastAttempt = ConcurrentHashMap<String, Long>()
    // V5.0.7409 — cache hits/stale reads are hot consumer reads, not market
    // events. Keep exact atomic counters, but coalesce pipeline labels per mint.
    private val cacheHitEmitAt7409 = ConcurrentHashMap<String, Long>()
    private val cacheStaleEmitAt7409 = ConcurrentHashMap<String, Long>()
    private const val CACHE_READ_EMIT_INTERVAL_MS_7409 = 10_000L

    private val repairAttempts = AtomicLong(0L)
    private val repairSucceeded = AtomicLong(0L)
    private val repairFailed = AtomicLong(0L)
    private val cacheHits = AtomicLong(0L)
    private val cacheMissesStale = AtomicLong(0L)
    // V5.0.8169 — every failed (or skipped) repair carries a named reason in the report.
    private val failBy8169 = ConcurrentHashMap<String, AtomicLong>()
    private val skippedNonSolana8169 = AtomicLong(0L)

    private fun noteFail8169(reason: String) {
        failBy8169.getOrPut(reason) { AtomicLong(0L) }.incrementAndGet()
        repairFailed.incrementAndGet()
        try {
            PipelineHealthCollector.labelInc("MARK_REPAIR_FAILED_7236")
            PipelineHealthCollector.labelInc("MARK_REPAIR_FAILED_8169_$reason")
        } catch (_: Throwable) {}
    }

    /** V5.0.8169 — failure reasons, e.g. "NO_FEED_ANSWERED=12,NO_NEW_OBSERVATION_HOT_CACHE=40". */
    fun failReasons8169(): String =
        failBy8169.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "none" } +
            " skippedNonSolana=${skippedNonSolana8169.get()}"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.lifecyclebot.engine.AllocOwner9462.of("MarkIdentityRepairAuthority7236"))

    /**
     * Called by TokenMetricsAuthority7069 (or any other observation site)
     * when a mark's identity is broken. Fires an async cascade fetch so
     * the next evaluation tick can see a corroborated price. Never
     * blocks.
     */
    /**
     * V5.0.9019 — while LIVE runs with paper closing out (8872), a coin held only by a frozen PAPER lot is not repaired from
     * here: the close-out pass asks its own marks at its own pace, and these repairs ran every feed for coins nobody can
     * price (21:53 capture, 13 min: MARK_REPAIR_FAILED 224, all-live-sources-failed 233) beside the live candidates' marks.
     */
    internal fun frozenPaperOnly9019(mint: String): Boolean = try {
        val bare = mint.removePrefix("solana|").trim()
        com.lifecyclebot.engine.LiveNoPaper8184.closeOutInLive8872() &&
            CanonicalPositionAuthority6441.hasOpenMint(bare, "paper") && !CanonicalPositionAuthority6441.hasOpenMint(bare, "live")
    } catch (_: Throwable) { false }

    fun requestRepair(mint: String, context: String) {
        if (mint.isBlank()) return
        if (frozenPaperOnly9019(mint)) {
            try { PipelineHealthCollector.labelInc("MARK_REPAIR_SKIPPED_FROZEN_PAPER_9019") } catch (_: Throwable) {}
            return
        }
        val now = System.currentTimeMillis()
        val prev = lastAttempt[mint] ?: 0L
        if (now - prev < REPAIR_DEBOUNCE_MS) return
        lastAttempt[mint] = now
        // V5.0.8169 — only a Solana mint can be priced by these feeds; any other identity is a named skip,
        // never a counted repair (and the broken mark stays suppressed by its gate).
        val cascadeMint8169 = AccountingIntegrity8169.repairIdentity8169(mint)
        if (cascadeMint8169 == null) {
            skippedNonSolana8169.incrementAndGet()
            try { PipelineHealthCollector.labelInc("MARK_REPAIR_SKIPPED_NON_SOLANA_IDENTITY_8169") } catch (_: Throwable) {}
            return
        }
        repairAttempts.incrementAndGet()
        try { PipelineHealthCollector.labelInc("MARK_REPAIR_REQUESTED_7236") } catch (_: Throwable) {}
        scope.launch {
            try {
                val solUsd = try {
                    com.lifecyclebot.engine.WalletManager.lastKnownSolPrice
                } catch (_: Throwable) { 0.0 }
                // V5.0.7298 — ask every feed at once first. The cascade returns
                // the first provider that answers, which for an identity-broken
                // mark is often the very feed that produced the bad tick; the
                // parallel fan-out only answers with a price the feeds do not
                // contest (a corroborated cluster, or a single feed alone).
                val bare7298 = mint.removePrefix("solana|").trim()
                var fanContested8169 = false
                val fan7298 = if (bare7298.isBlank() || bare7298.contains('|')) null else try {
                    com.lifecyclebot.network.ParallelMarkFanout7088.resolve7088(listOf(bare7298))[bare7298]
                        ?.also { if (it.sourceCount >= 2 && !it.corroborated) fanContested8169 = true }
                        ?.takeIf { !(it.sourceCount >= 2 && !it.corroborated) && it.priceUsd.isFinite() && it.priceUsd > 0.0 }
                } catch (_: Throwable) { null }
                if (fan7298 != null) {
                    val label7298 = if (fan7298.corroborated) "FANOUT_CORROBORATED_7088_x${fan7298.agreeingCount}" else "FANOUT_UNCORROBORATED_7088"
                    cache[mint] = Repaired(fan7298.priceUsd, label7298, fan7298.observedAtMs8521, fan7298.observedAtMs8521)
                    try { MarkIdentityExecutionGate7230.markRepairedUsable7243(mint) } catch (_: Throwable) {}
                    repairSucceeded.incrementAndGet()
                    try { PipelineHealthCollector.labelInc("MARK_REPAIR_SUCCEEDED_7236_FANOUT_7298") } catch (_: Throwable) {}
                    return@launch
                }
                // V5.0.8169 — the cascade gets the bare mint ("solana|<mint>" was never priceable).
                val resolved = com.lifecyclebot.engine.sell.PriceResolverFallback.resolve(cascadeMint8169, solUsd)
                if (resolved != null && resolved.priceUsd.isFinite() && resolved.priceUsd > 0.0) {
                    // A cross-source cascade returned a positive price.
                    // The cascade internally rotates on health, so a
                    // returned value already carries at least one live
                    // corroboration.
                    cache[mint] = Repaired(resolved.priceUsd, resolved.source.name, System.currentTimeMillis())
                    try { MarkIdentityExecutionGate7230.markRepairedUsable7243(mint) } catch (_: Throwable) {}
                    repairSucceeded.incrementAndGet()
                    try {
                        PipelineHealthCollector.labelInc("MARK_REPAIR_SUCCEEDED_7236")
                        PipelineHealthCollector.labelInc("MARK_REPAIR_SUCCEEDED_7236_${resolved.source.name}")
                        if (repairSucceeded.get() % 25L == 1L) {
                            ForensicLogger.lifecycle(
                                "MARK_REPAIR_SUCCEEDED_7236",
                                "mint=${mint.take(10)} src=${resolved.source.name} " +
                                    "priceUsd=${"%.10g".format(resolved.priceUsd)} " +
                                    "context=${context.take(96)} " +
                                    "action=cached_for_next_exit_evaluation_tick",
                            )
                        }
                    } catch (_: Throwable) {}
                } else if (curveRepair8332(mint, solUsd)) {
                    // V5.0.8332 — no off-chain feed lists an un-graduated pump coin: its own curve reserves are the mark.
                } else if (heldQuoteRepair8189(mint)) {
                    // V5.0.8189 — no feed answered: a held position is repaired from a Jupiter sell quote for its held quantity.
                } else {
                    val hot8169 = try { com.lifecyclebot.engine.sell.PriceResolverFallback.hotCacheHit8169(cascadeMint8169) } catch (_: Throwable) { false }
                    noteFail8169(AccountingIntegrity8169.repairFailureReason8169(true, false, fanContested8169, hot8169))
                }
            } catch (_: Throwable) {
                noteFail8169(AccountingIntegrity8169.repairFailureReason8169(true, true, false, false))
            }
        }
    }

    /**
     * V5.0.8332 — the repair for an UN-GRADUATED pump coin whose price no off-chain feed lists (5.0.8326: NO_FEED_ANSWERED
     * 342/1,312; AUDIT_RUNTIME_8327 §5 "the coin's own curve account is never asked"): its own curve reserves
     * (CurveReserves7951, observed from the venue's frames / account reads within [CurveMark8332.CURVE_MARK_MAX_AGE_MS_8332])
     * priced in SOL and converted at the known SOL price. Cached at the reading's OWN observed time, so a stale reading ages
     * out of [getRepairedPriceIfFresh] exactly like any other repair. Nothing is invented: no reading, no repair.
     */
    private fun curveRepair8332(mint: String, solUsd: Double): Boolean {
        val m = try { CurveMark8332.read8332(mint, solUsd, System.currentTimeMillis()) } catch (_: Throwable) { null } ?: return false
        cache[mint] = Repaired(m.priceUsd, CurveMark8332.SOURCE_8332, m.observedAtMs, m.observedAtMs)
        try { MarkIdentityExecutionGate7230.markRepairedUsable7243(mint) } catch (_: Throwable) {}
        repairSucceeded.incrementAndGet()
        try { PipelineHealthCollector.labelInc("MARK_REPAIR_SUCCEEDED_7236_PUMP_CURVE_8332") } catch (_: Throwable) {}
        return true
    }

    /**
     * V5.0.8189 — the repair's last resort for a HELD mint: the price a sale of the bot's actual holding gets
     * (HeldExitQuote8189, a Jupiter sell quote for min(canonical remaining, wallet)). 24 of 36 repairs failed on
     * 5.0.8186 with no feed answering; an executable quote is an exit mark, never a peak. Blocking: coroutine only.
     */
    private fun heldQuoteRepair8189(mint: String): Boolean {
        val q = try { HeldExitQuote8189.quoteNow8189(mint) } catch (_: Throwable) { null } ?: return false
        cache[mint] = Repaired(q.priceUsd, HeldExitQuote8189.SOURCE_8189, q.observedAtMs, q.observedAtMs)
        try { MarkIdentityExecutionGate7230.markRepairedUsable7243(mint) } catch (_: Throwable) {}
        repairSucceeded.incrementAndGet()
        try { PipelineHealthCollector.labelInc("MARK_REPAIR_SUCCEEDED_7236_HELD_SELL_QUOTE_8189") } catch (_: Throwable) {}
        return true
    }

    /**
     * Consult before rejecting an exit on `CURRENT_PRICE_INVALID` or
     * before deferring on `IDENTITY_BROKEN`. Returns the repaired
     * priceUsd when a fresh (<REPAIR_FRESH_MS) corroborated cache entry
     * exists; null otherwise.
     */
    /**
     * V5.0.7301 §AGREEING_FEEDS_ARE_NOT_A_FILL.
     *
     * 7298 accepted an absurd multiple whenever the repaired price agreed with
     * the mark. On 5.0.7300 that fired 7,171 times: two price feeds (a pool
     * aggregator and a DEX pool list) agreed that WOTF/NTDA/WWR sat 1,600x to
     * 31,000x above an entry made at a ~$48k cap. Feeds that read the same
     * broken or thin pool agree with each other; neither is what a sale would
     * receive. The only confirmation now is an executable Jupiter quote —
     * 0.01 SOL routed into the mint, converted with the token's own decimals —
     * i.e. the price a swap actually gets. Debounced per mint, async, cached
     * for [EXEC_FRESH_MS_7301].
     */
    private const val EXEC_FRESH_MS_7301 = 60_000L
    private const val EXEC_DEBOUNCE_MS_7301 = 30_000L
    private const val EXEC_QUOTE_LAMPORTS_7301 = 10_000_000L
    private val executable7301 = ConcurrentHashMap<String, Repaired>()
    // Keep the request clock and its invalidation generation together. An overlapping
    // slow response may still help until a newer answer lands, never after a failed sell.
    internal class ExecutableAttempt(val requestedAtMs: Long, val generation: Any)
    private val execAttempt7301 = ConcurrentHashMap<String, ExecutableAttempt>()
    private val executableLock = Any()

    internal fun beginExecutable(mint: String, nowMs: Long, minGapMs: Long): ExecutableAttempt? = synchronized(executableLock) {
        val previous = execAttempt7301[mint]
        if (previous != null && nowMs - previous.requestedAtMs < minGapMs.coerceIn(1_000L, EXEC_DEBOUNCE_MS_7301)) return@synchronized null
        ExecutableAttempt(nowMs, previous?.generation ?: Any()).also { execAttempt7301[mint] = it }
    }

    internal fun publishExecutable(mint: String, attempt: ExecutableAttempt, priceUsd: Double): Boolean = synchronized(executableLock) {
        if (!priceUsd.isFinite() || priceUsd <= 0.0 || execAttempt7301[mint]?.generation !== attempt.generation ||
            (executable7301[mint]?.tsMs ?: 0L) >= attempt.requestedAtMs) return@synchronized false
        executable7301[mint] = Repaired(priceUsd, "JUPITER_EXECUTABLE_QUOTE_7301", attempt.requestedAtMs, attempt.requestedAtMs)
        true
    }

    /**
     * V5.0.8432 §A_QUOTE_IS_KEYED_BY_THE_ATTEMPT_IT_SERVED — a sell attempt failed (SellRouteSpine8144.fail8144): the executable
     * price read for it (cached by MINT for EXEC_FRESH_MS_7301, debounced EXEC_DEBOUNCE_MS_7301) answered that attempt and is
     * void for the next one; the stop confirmation and the held-position proof must re-ask, not reuse it.
     */
    fun invalidateExecutable8432(mint: String) {
        if (mint.isBlank()) return
        synchronized(executableLock) {
            executable7301.remove(mint)
            execAttempt7301.remove(mint)
        }
        try { PipelineHealthCollector.labelInc("EXECUTABLE_QUOTE_INVALIDATED_ON_FAILED_SELL_8432") } catch (_: Throwable) {}
    }

    // V5.0.8418 — one executable quote and one debounce stamp per mint ever asked, removed by nothing; a quote is read
    // only inside EXEC_FRESH_MS_7301 and the stamp only inside EXEC_DEBOUNCE_MS_7301. Kept 30 min, capped.
    private const val MAX_MINTS_8418 = 4_000
    private const val KEEP_MS_8418 = 30L * 60_000L
    fun count8418(): Int = executable7301.size + execAttempt7301.size
    internal fun stampAttemptForTest8418(mint: String, atMs: Long) { execAttempt7301[mint] = ExecutableAttempt(atMs, Any()) }
    fun bound8418(nowMs: Long = System.currentTimeMillis()): Int =
        MemoryBounds8289.capByAge8289(executable7301, MAX_MINTS_8418, KEEP_MS_8418, nowMs) { it.tsMs } +
            MemoryBounds8289.capByAge8289(execAttempt7301, MAX_MINTS_8418, KEEP_MS_8418, nowMs) { it.requestedAtMs }
    private val quoteApi7301 by lazy { com.lifecyclebot.network.JupiterApi("", observationOnly7397 = true) }

    /** V5.0.8419 — a test injects an observed executable quote (StopMarkConfirm8418's verdicts are judged on its timestamp). */
    internal fun recordExecutableForTest8419(mint: String, priceUsd: Double, atMs: Long) {
        executable7301[mint] = Repaired(priceUsd, "JUPITER_EXECUTABLE_QUOTE_7301", atMs)
    }

    // V5.0.8419 — [minGapMs]: a pending loss stop (StopMarkConfirm8418) re-asks every few seconds after a refuting quote;
    // every other caller keeps the 30 s debounce.
    fun requestExecutableQuote7301(mint: String, tokenDecimals: Int, minGapMs: Long = EXEC_DEBOUNCE_MS_7301) {
        val bare = mint.removePrefix("solana|").trim()
        if (bare.isBlank() || bare.contains('|') || tokenDecimals !in 0..18) return
        val now = System.currentTimeMillis()
        val attempt = beginExecutable(mint, now, minGapMs) ?: return
        if (execAttempt7301.size > MAX_MINTS_8418) bound8418(now)
        scope.launch {
            try {
                val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
                if (!solUsd.isFinite() || solUsd <= 0.0) return@launch
                val q = quoteApi7301.getQuote(
                    inputMint = com.lifecyclebot.network.JupiterApi.SOL_MINT,
                    outputMint = bare,
                    amountRaw = EXEC_QUOTE_LAMPORTS_7301,
                    slippageBps = 300,
                )
                val tokens = q.outAmount.toDouble() / Math.pow(10.0, tokenDecimals.toDouble())
                val px = if (tokens > 0.0) (EXEC_QUOTE_LAMPORTS_7301 / 1e9 * solUsd) / tokens else 0.0
                if (px.isFinite() && px > 0.0) {
                    if (!publishExecutable(mint, attempt, px)) return@launch
                    try { PipelineHealthCollector.labelInc("MARK_EXECUTABLE_QUOTE_OK_7301") } catch (_: Throwable) {}
                } else {
                    try { PipelineHealthCollector.labelInc("MARK_EXECUTABLE_QUOTE_EMPTY_7301") } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
                try { PipelineHealthCollector.labelInc("MARK_EXECUTABLE_QUOTE_NO_ROUTE_7301") } catch (_: Throwable) {}
            }
        }
    }

    /** V5.0.7884 — when the executable quote behind getExecutablePriceIfFresh7301 was observed. */
    fun executableObservedAtMs7884(mint: String): Long = executable7301[mint]?.tsMs ?: 0L

    /** Read price and request time from the same cache entry, even during a refresh. */
    internal fun executableSnapshot7301(mint: String, nowMs: Long): Repaired? =
        executable7301[mint]?.takeIf { nowMs - it.tsMs in 0L..EXEC_FRESH_MS_7301 }

    fun getExecutablePriceIfFresh7301(mint: String): Double? =
        executableSnapshot7301(mint, System.currentTimeMillis())?.priceUsd

    /**
     * V5.0.7392 — a price read from the position's locked venue (its bonding
     * curve, or the exact pool sealed at purchase) is identity-true by
     * construction: cache it as the repaired mark and lift any untrusted-mark
     * suppression, so locks, partials and culls act on it.
     */
    fun recordLockedVenue7392(mint: String, priceUsd: Double, source: String, observedAtMs9311: Long = 0L) {
        if (mint.isBlank() || !priceUsd.isFinite() || priceUsd <= 0.0) return
        cache[mint] = Repaired(priceUsd, source, System.currentTimeMillis(), observedAtMs9311)
        val lifted = try { MarkIdentityExecutionGate7230.markRepairedUsable7243(mint) } catch (_: Throwable) { false }
        if (lifted) try { PipelineHealthCollector.labelInc("MARK_SUPPRESSION_LIFTED_BY_LOCKED_VENUE_7392") } catch (_: Throwable) {}
    }

    /** One immutable price/source/clock read; never refreshes cached evidence. */
    internal fun repairedObservation9311(mint: String): Repaired? = cache[mint]

    fun getRepairedPriceIfFresh(mint: String): Double? {
        if (mint.isBlank()) return null
        val entry = cache[mint] ?: return null
        val age = (System.currentTimeMillis() - entry.tsMs).coerceAtLeast(0L)
        if (age > REPAIR_FRESH_MS) {
            cacheMissesStale.incrementAndGet()
            val now7409 = System.currentTimeMillis()
            val prior7409 = cacheStaleEmitAt7409[mint] ?: 0L
            if (now7409 - prior7409 >= CACHE_READ_EMIT_INTERVAL_MS_7409) {
                cacheStaleEmitAt7409[mint] = now7409
                try { PipelineHealthCollector.labelInc("MARK_REPAIR_CACHE_STALE_7236") } catch (_: Throwable) {}
            }
            return null
        }
        cacheHits.incrementAndGet()
        val now7409 = System.currentTimeMillis()
        val prior7409 = cacheHitEmitAt7409[mint] ?: 0L
        if (now7409 - prior7409 >= CACHE_READ_EMIT_INTERVAL_MS_7409) {
            cacheHitEmitAt7409[mint] = now7409
            try { PipelineHealthCollector.labelInc("MARK_REPAIR_CACHE_HIT_7236") } catch (_: Throwable) {}
        }
        return entry.priceUsd
    }

    /**
     * Returns the source label of the most recent repair for this mint
     * (never null; "" when no repair known). Used for forensic logging
     * from callers.
     */
    fun getRepairedSource(mint: String): String {
        val entry = cache[mint] ?: return ""
        val age = (System.currentTimeMillis() - entry.tsMs).coerceAtLeast(0L)
        if (age > REPAIR_FRESH_MS) return ""
        return entry.source
    }

    data class Summary(
        val requested: Long,
        val succeeded: Long,
        val failed: Long,
        val cacheHits: Long,
        val cacheMissesStale: Long,
        val cacheSize: Int,
    )

    fun summary(): Summary = Summary(
        requested = repairAttempts.get(),
        succeeded = repairSucceeded.get(),
        failed = repairFailed.get(),
        cacheHits = cacheHits.get(),
        cacheMissesStale = cacheMissesStale.get(),
        cacheSize = cache.size,
    )

    fun statusLine(): String {
        val s = summary()
        return "MarkIdentityRepairAuthority7236 requested=${s.requested} " +
            "ok=${s.succeeded} fail=${s.failed} " +
            "cacheHits=${s.cacheHits} cacheStale=${s.cacheMissesStale} cacheSize=${s.cacheSize} failBy8169[${failReasons8169()}]"
    }

    internal fun clearForTest() {
        cache.clear(); lastAttempt.clear()
        cacheHitEmitAt7409.clear(); cacheStaleEmitAt7409.clear()
        repairAttempts.set(0L); repairSucceeded.set(0L); repairFailed.set(0L)
        failBy8169.clear(); skippedNonSolana8169.set(0L)
        cacheHits.set(0L); cacheMissesStale.set(0L)
    }
}
