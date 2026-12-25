package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8153 §PRE_BROADCAST_ECONOMICS — the sealed economics are re-proven on the quote that will execute.
 *
 * FDG seals a live size on admission evidence (LiveRiskPolicy7807: expected setup return, round trip at the size,
 * plan first target, modelled pool impact, the mark at the decision). The executor then quoted, built, simulated and
 * broadcast without ever setting the FINAL quote against that evidence: a pool that thinned, a price that ran between
 * seal and broadcast, or an impact far above what the size was costed at still executed on the stale admission.
 *
 * Now, immediately before the signed buy is sent (Executor.prepareJupiterBuy8090, after simulation and the sign
 * delay, on the quote already in hand — no extra network round trip), [recheck8153] refuses with a named reason when:
 *  - the quote spends more lamports than the ticket (a size inflated after the seal);
 *  - the quote's impact is beyond the sealed impact budget;
 *  - the fresh round trip and the move already made since the seal leave the setup's expected return <= 0, or (with
 *    no measured expectation) leave the plan's remaining move inside LiveRiskPolicy7807's cost-pass ratio.
 * No sealed record, a stale one, or a ticket that is not the sealed notional: no opinion (the ticket gates own those).
 */
object SizingQuoteRecheck8153 {

    /** The economics a live size was sealed on (per mint; the last FDG decision for it, bound to its sealed size). */
    data class SealedEconomics8153(
        val sizeSol: Double,
        val expectedGrossPct: Double,
        val firstTargetPct: Double,
        val costPct: Double,
        val impactOneWayPct: Double,
        val priceUsd: Double,
        val atMs: Long,
        val candidateVersion8198: Long = 0L,
        /** V5.0.8198 — the canonical lane whose FDG decision these economics are (one mint may be judged by several). */
        val lane8198: String = "",
        /** V5.0.9359 — the band gap inside [costPct]; the recheck counts it once, as the sizer did. */
        val gapPct9359: Double = 0.0,
        /** V5.0.9729 — sized under the candidate's own admission proof: only a move that no longer covers the cost refuses it. */
        val admissionProven9729: Boolean = false,
    )

    /** V5.0.8198 — pending/sealed economics are per (mint, canonical lane): another lane's decision never binds to this seal. */
    internal fun key8198(mint: String, lane: String): String =
        "$mint|${com.lifecyclebot.engine.truth.CanonicalLaneIdentity6506.canonical(lane).uppercase().ifBlank { lane.trim().uppercase() }}"

    const val SEAL_TTL_MS_8153 = 10L * 60_000L
    /** The sealed size was capped at this one-way modelled impact (LiveRiskPolicy7807 LIQ_MAX_ONE_WAY_IMPACT_PCT_7807). */
    private const val MAX_ONE_WAY_IMPACT_PCT_8153 = 3.0
    /** A fresh impact may reach twice the sealed one, or the sealed one plus this many points, whichever is larger. */
    private const val IMPACT_HEADROOM_PTS_8153 = 1.5
    /** Price ratios beyond this are not one market moving between seal and broadcast (feed / unit change): no drift read. */
    private const val MAX_COMPARABLE_PRICE_RATIO_8153 = 3.0

    // ── pure ──

    fun lamports8153(sol: Double): Long = if (sol.isFinite() && sol > 0.0) kotlin.math.round(sol * 1_000_000_000.0).toLong() else 0L

    /** Pure: the one-way impact budget a sealed size carries. */
    fun impactBudgetPct8153(sealedImpactOneWayPct: Double): Double {
        val s = if (sealedImpactOneWayPct.isFinite() && sealedImpactOneWayPct > 0.0) sealedImpactOneWayPct else 0.0
        return minOf(MAX_ONE_WAY_IMPACT_PCT_8153, maxOf(2.0 * s, s + IMPACT_HEADROOM_PTS_8153))
    }

    /** Pure: the adverse (upward) move of a buy's price since the seal, percent; 0 when not comparable. */
    fun adverseDriftPct8153(sealPriceUsd: Double, nowPriceUsd: Double): Double {
        if (!(sealPriceUsd > 0.0) || !(nowPriceUsd > 0.0) || !sealPriceUsd.isFinite() || !nowPriceUsd.isFinite()) return 0.0
        val r = nowPriceUsd / sealPriceUsd
        return if (r > 1.0 && r <= MAX_COMPARABLE_PRICE_RATIO_8153) (r - 1.0) * 100.0 else 0.0
    }

    /** Final buy quote price, with observed decimals only; a cheaper quote never cancels a newer adverse mark. */
    internal fun quotePrice8167(inLamports: Long, outRaw: Long, decimals: Int?, solUsd: Double, markUsd: Double): Double {
        val quote = com.lifecyclebot.engine.truth.EntryEconomics8329.quotePxUsd8329(
            inLamports / 1_000_000_000.0, outRaw, decimals, solUsd)
        if (!quote.isFinite() || quote <= 0.0) return Double.NaN
        return maxOf(markUsd.takeIf { it.isFinite() } ?: 0.0, quote)
    }

    /** V5.0.8513: executable evidence, unlike an advisory mark, requires a real quote conversion.
     * Keep a newer adverse market mark, but never substitute it for unknown quote units or SOL/USD. */
    internal fun executionQuotePrice8513(inLamports: Long, outRaw: Long, decimals: Int?, solUsd: Double, markUsd: Double): Double {
        if (inLamports <= 0L || outRaw <= 0L || decimals == null || decimals !in 0..18 || !solUsd.isFinite() || solUsd <= 0.0) return Double.NaN
        val price = (inLamports.toDouble() / 1_000_000_000.0) * solUsd * Math.pow(10.0, decimals.toDouble()) / outRaw.toDouble()
        if (!price.isFinite() || price <= 0.0) return Double.NaN
        return maxOf(price, markUsd.takeIf { it.isFinite() && it > 0.0 } ?: price)
    }

    /** Executor's final SOL-to-token quote: no price inferred from the cached mark or guessed decimal scale. */
    fun preBroadcastQuoteRefusal8167(ts: com.lifecyclebot.data.TokenState, executedSol: Double, quote: com.lifecyclebot.network.SwapQuote, solUsd: Double = WalletManager.freshSolPrice8163(), intent8198: ExecutableOpenGate.ExecutionIntent? = null): String? {
        if (quote.inputMint != com.lifecyclebot.network.JupiterApi.SOL_MINT || quote.outputMint != ts.mint) return "PRE_BROADCAST_QUOTE_IDENTITY_MISMATCH_8198"
        if (quote.inAmount <= 0L || quote.outAmount <= 0L) return "PRE_BROADCAST_QUOTE_AMOUNT_INVALID_8198"
        val price = quotePrice8167(quote.inAmount, quote.outAmount, ts.tokenMap.decimals, solUsd, ts.lastPrice)
        if (!price.isFinite()) return "PRE_BROADCAST_QUOTE_PRICE_UNAVAILABLE"
        return preBroadcastRefusal8153(ts.mint, executedSol, quote.inAmount, quote.priceImpactPct, ts.lastPrice, price, intent8198)
    }

    /**
     * Pure: the refusal for executing [executedSol] on a quote spending [quotedInLamports] at [freshImpactPct] (the
     * app's percent reading; 0 / non-finite = not surfaced) with the token now at [priceNowUsd], or null.
     */
    fun recheck8153(
        seal: SealedEconomics8153?, executedSol: Double, quotedInLamports: Long,
        freshImpactPct: Double, priceNowUsd: Double, nowMs: Long, executionPriceUsd: Double = Double.NaN,
    ): String? {
        val ticket = lamports8153(executedSol)
        if (ticket > 0L && quotedInLamports > ticket + 1L) return "PRE_BROADCAST_SIZE_INFLATED_AFTER_SEAL_8153"
        if (seal == null || nowMs - seal.atMs !in 0L..SEAL_TTL_MS_8153) return null
        val sealed = lamports8153(seal.sizeSol)
        if (sealed <= 0L || kotlin.math.abs(ticket - sealed) > 1L) return null
        // An upward discontinuity is not zero drift. Require a new admission instead of buying on incomparable evidence.
        if (seal.priceUsd.isFinite() && seal.priceUsd > 0.0 && priceNowUsd.isFinite() &&
            (priceNowUsd / seal.priceUsd > MAX_COMPARABLE_PRICE_RATIO_8153 ||
                executionPriceUsd / seal.priceUsd > MAX_COMPARABLE_PRICE_RATIO_8153)) return "PRE_BROADCAST_PRICE_DISCONTINUITY_8167"
        val impact = if (freshImpactPct.isFinite() && freshImpactPct > 0.0) freshImpactPct else Double.NaN
        // Unknown depth at the seal (NaN): the size was never depth-capped and its cost carried no impact, so the budget
        // is the generic depth envelope and the whole fresh impact is extra round trip.
        val sealedKnown = seal.impactOneWayPct.isFinite() && seal.impactOneWayPct >= 0.0
        val sealedImpact = if (sealedKnown) seal.impactOneWayPct else 0.0
        val budget = if (sealedKnown) impactBudgetPct8153(sealedImpact) else MAX_ONE_WAY_IMPACT_PCT_8153
        // V5.0.8986 — the provider's impact field refuses only when the quote's own amounts do not contradict it
        var fieldContradicted9625 = false
        if (impact.isFinite() && impact > budget + 1e-9) {
            if (!impactContradicted8986(seal.priceUsd, executionPriceUsd, budget)) return "PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153"
            contradicted8986.incrementAndGet()
            fieldContradicted9625 = true
        }
        // Only a worsening counts: a cheaper fill is not credited against the sealed evidence.
        // V5.0.9625 — a provider impact field the quote's own amounts contradicted (8986) is not charged again as round-trip
        //    cost: 9624 CqpUBhhS impact field 1.82 % vs quote +1.21 % from the seal passed the impact guard, then the same field
        //    added 3.62 % cost and refused it NET_EV. The quote's own drag (below) still carries its real cost.
        val extraRoundTrip = if (impact.isFinite() && !fieldContradicted9625) 2.0 * (impact - sealedImpact).coerceAtLeast(0.0) else 0.0
        val costFresh = (if (seal.costPct.isFinite()) seal.costPct.coerceAtLeast(0.0) else 0.0) + extraRoundTrip
        val drift = adverseDriftPct8153(seal.priceUsd, priceNowUsd)
        // Jupiter outAmount already includes AMM/platform fees and pool impact. Do not charge that buy drag
        // again as both drift and modelled round-trip cost. Quote drag is a lower bound on total drag; the
        // full-cost-plus-market-move check still applies. Without a sell quote, do not invent a cost split.
        val quoteDrag = adverseDriftPct8153(seal.priceUsd, executionPriceUsd)
        val effectiveCost = maxOf(costFresh, (quoteDrag - drift).coerceAtLeast(0.0))
        if (seal.expectedGrossPct.isFinite()) {
            if (seal.expectedGrossPct - drift - effectiveCost <= 0.0) return "PRE_BROADCAST_NET_EV_NONPOSITIVE_8153"
        } else if (seal.firstTargetPct.isFinite() && seal.firstTargetPct > 0.0 && effectiveCost > 0.0) {
            if (com.lifecyclebot.engine.truth.LiveRiskPolicy7807.costVerdictOnce9359(seal.firstTargetPct - drift, effectiveCost, seal.gapPct9359) ==   // V5.0.9359
                com.lifecyclebot.engine.truth.LiveRiskPolicy7807.CostVerdict.PASS &&
                com.lifecyclebot.engine.truth.LiveRiskPolicy7807.costVetoes9729(seal.admissionProven9729, seal.firstTargetPct - drift, effectiveCost)) return "PRE_BROADCAST_COST_CONSUMES_MOVE_8153"
        }
        return null
    }

    /**
     * V5.0.8986 §THE_QUOTE_S_OWN_AMOUNTS_ANSWER_ITS_IMPACT_FIELD — the 21:27 capture (5.0.8984): of 10 pre-broadcast checks
     * 3 were refused PRE_BROADCAST_IMPACT_BEYOND_SEALED_BUDGET_8153 (RTM, pool $47,208; Trenchers $8,862;
     * MANLET $8,931), on tickets of 0.04-0.07 SOL; 3 buys landed in 103 min. The impact read is the provider's declared field
     * (JupiterImpact8730: `priceImpact` points, else `priceImpactPct` x 100 — two fields, two units). The quote's own
     * amounts state what the buy pays: in lamports / out tokens, against the price the size was sealed on. When that
     * executable price is no more than the impact budget above the sealed price, everything between seal and fill —
     * market move, pool impact and fees together — is inside the budget, so the impact alone cannot be beyond it: the
     * field is contradicted by the quote it came with and does not refuse. A quote with no comparable sealed price, or one
     * priced beyond the budget, refuses exactly as before; the fresh impact still raises the round-trip cost in the
     * net-EV check below. Pure.
     */
    fun impactContradicted8986(sealPriceUsd: Double, executionPriceUsd: Double, budgetPct: Double): Boolean {
        if (!(sealPriceUsd.isFinite() && sealPriceUsd > 0.0) || !(executionPriceUsd.isFinite() && executionPriceUsd > 0.0) || !budgetPct.isFinite()) return false
        return (executionPriceUsd / sealPriceUsd - 1.0) * 100.0 <= budgetPct
    }
    private val contradicted8986 = AtomicLong(0)
    @Volatile private var lastRefusal8986 = "-"

    // ── runtime ──

    private val pending = ConcurrentHashMap<String, SealedEconomics8153>()
    private val sealed = ConcurrentHashMap<String, SealedEconomics8153>()
    private val checks = AtomicLong(0)
    private val refusals = ConcurrentHashMap<String, AtomicLong>()

    /** LiveRiskPolicy7807.record (FDG, open): the economics this decision was made on. */
    fun noteDecision8153(mint: String, econ: SealedEconomics8153) {
        if (mint.isBlank()) return
        pending[key8198(mint, econ.lane8198)] = econ
        if (pending.size > 2_000) pending.entries.removeIf { econ.atMs - it.value.atMs > SEAL_TTL_MS_8153 }
    }

    /** WalletCapacitySeal7868.record: bind the decision's economics to the exact sealed size. */
    fun bindSeal8153(mint: String, sizeSol: Double, nowMs: Long = System.currentTimeMillis(), candidateVersion8198: Long = 0L, lane8198: String = "") {
        val k = key8198(mint, lane8198)
        val p = pending.remove(k) ?: return
        if (nowMs - p.atMs !in 0L..SEAL_TTL_MS_8153 || !sizeSol.isFinite() || sizeSol <= 0.0) return
        sealed[k] = p.copy(sizeSol = sizeSol, atMs = nowMs, candidateVersion8198 = candidateVersion8198)
        if (sealed.size > 2_000) sealed.entries.removeIf { nowMs - it.value.atMs > SEAL_TTL_MS_8153 }
    }

    /** Executor, immediately before broadcast: the named refusal, or null to send. Fail-open on an internal fault. */
    fun preBroadcastRefusal8153(mint: String, executedSol: Double, quotedInLamports: Long, freshImpactPct: Double, priceNowUsd: Double, executionPriceUsd: Double = Double.NaN, intent8198: ExecutableOpenGate.ExecutionIntent? = null): String? {
        val observed8198 = sealed[key8198(mint, intent8198?.canonicalLane.orEmpty())]
        if (intent8198 != null && observed8198 != null && observed8198.candidateVersion8198 != intent8198.candidateVersion) return "PRE_BROADCAST_SEAL_GENERATION_CHANGED_8198"
        val r = try {
            checks.incrementAndGet()
            recheck8153(observed8198, executedSol, quotedInLamports, freshImpactPct, priceNowUsd, System.currentTimeMillis(), executionPriceUsd)
        } catch (_: Throwable) { null } ?: return null
        refusals.computeIfAbsent(r) { AtomicLong(0) }.incrementAndGet()
        try {
            val s = observed8198
            PipelineHealthCollector.labelInc(r)
            ForensicLogger.lifecycle("PRE_BROADCAST_ECONOMICS_REFUSED_8153",
                "mint=${mint.take(10)} reason=$r sol=${"%.6f".format(executedSol)} quotedLamports=$quotedInLamports impact=${"%.3f".format(freshImpactPct)} " +
                    "sealImpact=${s?.impactOneWayPct?.let { "%.3f".format(it) } ?: "-"} sealCost=${s?.costPct?.let { "%.2f".format(it) } ?: "-"} " +
                    "sealGross=${s?.expectedGrossPct?.let { "%.2f".format(it) } ?: "-"} sealTarget=${s?.firstTargetPct?.let { "%.1f".format(it) } ?: "-"} " +
                    "drift=${"%.2f".format(adverseDriftPct8153(s?.priceUsd ?: 0.0, priceNowUsd))}")
        } catch (_: Throwable) {}
        // V5.0.8986 — the report carries the last refusal's own numbers (the forensic line is not in the pipeline report)
        lastRefusal8986 = "${mint.take(8)}:$r impact=${"%.2f".format(freshImpactPct)}% sealImpact=${observed8198?.impactOneWayPct?.let { "%.2f".format(it) } ?: "-"}% " +
            "quoteVsSeal=${observed8198?.priceUsd?.takeIf { it > 0.0 && executionPriceUsd.isFinite() }?.let { "%+.2f".format((executionPriceUsd / it - 1.0) * 100.0) } ?: "-"}%"
        if (observed8198 != null) sealed.remove(key8198(mint, intent8198?.canonicalLane.orEmpty()), observed8198)
        if (intent8198 != null) WalletCapacitySeal7868.release(mint, attemptId = intent8198.attemptId)
        return r
    }

    fun statusLine8153(): String =
        "preBroadcastChecks=${checks.get()} refused=[${refusals.entries.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "none" }}] sealed=${sealed.size} impactFieldContradictedByQuote8986=${contradicted8986.get()} lastRefusal8986[$lastRefusal8986] " + BuyImpact9228.line9228()
}
