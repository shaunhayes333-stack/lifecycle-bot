package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SwapQuote
import java.math.BigInteger
import java.math.RoundingMode

/** Profit is executable SOL over the confirmed cost of the exact sold slice, never a USD mark or peak. */
object ProfitExitTruth8163 {
    private val refusals = java.util.concurrent.atomic.AtomicLong(0)
    fun statusLine(): String = "profitQuoteRefused8163=${refusals.get()} basis=exact_slice_SOL " + ProfitLock8363.statusLine8363()
    fun profitTaking(reason: String): Boolean {
        // V5.0.8337 — a protective exit (ranks 1-3) is never profit-taking, whatever words its name carries.
        if (try { ExitTruthArbiter8144.protective8144(reason) } catch (_: Throwable) { false }) return false
        // V5.0.8363 — a profit lock / give-back / trail / floor protects a shrinking gain: never refused by the requote test.
        if (try { ProfitLock8363.profitLock8363(reason) } catch (_: Throwable) { false }) return false
        val r = reason.uppercase()
        if (listOf("STOP_LOSS", "STRICT_SL", "CATASTROPH", "BACKSTOP", "RUG", "MANUAL", "EMERGENCY", "ORPHAN", "RECONCIL").any { r.contains(it) }) return false
        // 8663: the live A2rbjf partial was triggered as a +2157% QUICK_RUNNER_MOONBAG_BANK,
        // yet its chain-finalised proceeds were below the exact slice's cost.  This name was
        // absent from the profit-taking classifier, so preflight/route requote truth did not
        // protect it.  Classify the actual gain-bank reasons; protective stops stay exempt.
        if (r.startsWith("QUICK_RUNNER_") &&
            (r.contains("_BANK_") || r.contains("_FULL_EXIT"))) return true
        return RecoveredHoldGuard.isProfitTakingExit7931(reason) ||
            listOf("HARVEST", "RUNNER_BANK", "RUNNER_LIVE_BANK", "STALE_RUNNER_FORCE", "CAPITAL_RECOVERY", "SPIKE_CAPTURE", "RUNNER_MILESTONE", "TAIL_MILESTONE", "LIFECYCLE_PROFIT_TAKE").any { r.contains(it) }
    }

    fun sliceCost(remainingCostSol: Double, remainingRaw: BigInteger, sellRaw: BigInteger): Double? {
        if (!remainingCostSol.isFinite() || remainingCostSol <= 0.0 || remainingRaw.signum() <= 0 ||
            sellRaw.signum() <= 0 || sellRaw > remainingRaw) return null
        return remainingCostSol * sellRaw.toBigDecimal().divide(remainingRaw.toBigDecimal(), 18, RoundingMode.HALF_UP).toDouble()
    }

    private fun basis(ts: TokenState, raw: Long): Double? {
        val p = CanonicalPositionAuthority6441.getPosition(ts.position.positionId) ?: return null
        if (p.mint != ts.mint || !p.mode.equals("live", true) ||
            p.lifecycle !in setOf(CanonicalPositionAuthority6441.Lifecycle.OPEN, CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED)) return null
        return sliceCost(p.entryCostSol - p.soldCostBasisSol, p.remainingQtyRaw, BigInteger.valueOf(raw))
    }

    /** The margin covers transaction overhead in addition to the quote's venue fees and slippage. */
    fun clears(costSol: Double?, outLamports: Long, slippageBps: Int, fixedFeeSol: Double = 0.000_205): Boolean {
        if (costSol == null || !costSol.isFinite() || costSol <= 0.0 || outLamports <= 0L || slippageBps !in 0..9999) return false
        val net = outLamports / 1_000_000_000.0 * (1.0 - slippageBps / 10_000.0)
        return fixedFeeSol.isFinite() && fixedFeeSol >= 0.0 && net >= costSol * 1.015 + fixedFeeSol
    }

    /** V5.0.8189 — expected sell slippage when the lane has fewer than [MIN_SLIP_N_8189] measured sell legs. */
    private const val DEFAULT_SLIP_PCT_8189 = 1.0
    private const val MIN_SLIP_N_8189 = 5
    private const val MIN_SLIP_BPS_8189 = 50

    /**
     * V5.0.8189 — pure: the slippage (bps) a profit exit's EXPECTED proceeds are discounted by. The quote's out amount
     * already carries price impact; the cap ([capBps], the swap's minOut bound) is the worst case, not the expectation —
     * 5.0.8186 refused 16 profitable exits by treating it as one. The measured lane sell-side slippage when [n] >= 5
     * legs, else 1.0%, clamped to [0.5%, cap]. The transaction's own minOut stays at the cap.
     */
    fun expectedSlippageBps8189(measuredPct: Double?, n: Int, capBps: Int): Int {
        val pct = if (measuredPct != null && measuredPct.isFinite() && measuredPct >= 0.0 && n >= MIN_SLIP_N_8189) measuredPct else DEFAULT_SLIP_PCT_8189
        val cap = capBps.coerceIn(0, 9999)
        return (Math.round(pct * 100.0).toInt()).coerceIn(minOf(MIN_SLIP_BPS_8189, cap), cap)
    }

    // superseded by V5.0.8463 — the lane's mark-based sell-side median (CostLedger7962.sellSidePct8189) is the market's move
    // during the exit, not slippage: one lane's rug-drain sells discounted every later profit exit in it. Expected slippage
    // is the wallet's realised sell fills against their quotes (RealisedSlip8418), 1.0% until 5 sells measured it.
    @Suppress("UNUSED_PARAMETER")
    private fun expectedSlip8189(ts: TokenState, capBps: Int): Int {
        val m = try { com.lifecyclebot.engine.RealisedSlip8418.sellReceipt8463() } catch (_: Throwable) { null }
        return expectedSlippageBps8189(m?.first, m?.second ?: 0, capBps)
    }

    // A refusal before acquisition cannot surrender a concurrent close or its balance proof.
    fun preflight(ts: TokenState, reason: String, raw: Long, jupiter: JupiterApi, releaseLocks: Boolean = false): Boolean {
        if (!ts.position.isPaperPosition && ProfitLock8363.profitLock8363(reason) && !ExitTruthArbiter8144.protective8144(reason)) ProfitLock8363.notePassed8363()  // V5.0.8363
        if (ts.position.isPaperPosition || !profitTaking(reason)) return true
        PipelineHealthCollector.labelInc("PROFIT_EXIT_TRUTH_CHECK_DIRECT_8168")
        val cost = basis(ts, raw)
        if (cost == null) return refused(ts, "MISSING_CONFIRMED_SLICE_BASIS", releaseLocks)
        val slip = com.lifecyclebot.engine.sell.SellSafetyPolicy.maxSlippageBps(reason)
        // V5.0.8486 — the coin's own pool / curve reserves (chain-read, fresh) answer first; a sale they say clears the slice
        // cost needs no Jupiter call (8483: 148 of 1,386 Jupiter asks answered). A reserve read that does not clear, or none,
        // still asks Jupiter, whose routing can beat the single venue.
        val reserveOut8486 = preflightProceeds(null, ts.mint, raw) {
            CanonicalPositionAuthority6441.getPosition(ts.position.positionId)?.let { com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419
                .venueReserveSellEstimate(ts.mint, BigInteger.valueOf(raw), it.quantityScale, WalletManager.lastKnownSolPrice, countMiss = false) }
        }
        if (reserveOut8486 != null && clears(cost, reserveOut8486, expectedSlip8189(ts, slip), CostMeter8151.sellLegFixedSol8151())) {
            PipelineHealthCollector.labelInc("PROFIT_EXIT_RESERVE_FIRST_8486")
            reconcileMark8237(ts, raw, reserveOut8486)
            return true
        }
        val quote = try { jupiter.getQuote(inputMint = ts.mint, outputMint = JupiterApi.SOL_MINT, amountRaw = raw, slippageBps = slip) }
            catch (_: Exception) { null }
        if (quote != null && !com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.quoteMatchesHolding(quote, ts.mint, BigInteger.valueOf(raw)))
            return refused(ts, "QUOTE_IDENTITY_MISMATCH", releaseLocks)
        val outLamports = preflightProceeds(quote, ts.mint, raw) {
            // This is an estimate only; the selected venue still validates the signed route.
            val position = CanonicalPositionAuthority6441.getPosition(ts.position.positionId)
            position?.let { com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.venueReserveSellEstimate(
                ts.mint, BigInteger.valueOf(raw), it.quantityScale, WalletManager.lastKnownSolPrice) }
        } ?: return refused(ts, "EXECUTABLE_QUOTE_UNAVAILABLE", releaseLocks)
        if (quote == null) PipelineHealthCollector.labelInc("PROFIT_EXIT_VENUE_RESERVE_ESTIMATE_8253")
        reconcileMark8237(ts, raw, outLamports)
        return if (clears(cost, outLamports, expectedSlip8189(ts, slip), CostMeter8151.sellLegFixedSol8151())) true else refused(ts, "EXECUTABLE_SOL_BELOW_SLICE_COST", releaseLocks)
    }

    internal fun preflightProceeds(quote: SwapQuote?, mint: String, raw: Long,
        venue: () -> com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.SellEstimate?): Long? {
        if (raw <= 0L) return null
        if (quote != null) return quote.outAmount.takeIf {
            com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419.quoteMatchesHolding(quote, mint, BigInteger.valueOf(raw))
        }
        val estimate = venue() ?: return null
        if (!estimate.proceedsSol.isFinite() || estimate.proceedsSol <= 0.0) return null
        return try { java.math.BigDecimal.valueOf(estimate.proceedsSol).movePointRight(9)
            .setScale(0, RoundingMode.DOWN).longValueExact().takeIf { it > 0L } } catch (_: ArithmeticException) { null }
    }

    /** Recheck the actual route at every retry, so an earlier quote cannot authorize a later losing fill. */
    fun acceptQuote(ts: TokenState, reason: String, quote: SwapQuote, slip: Int, releaseLocks: Boolean = true): Boolean {
        if (ts.position.isPaperPosition || !profitTaking(reason)) return true
        PipelineHealthCollector.labelInc("PROFIT_EXIT_TRUTH_CHECK_QUOTE_8168")
        if (quote.inputMint != ts.mint || quote.outputMint != JupiterApi.SOL_MINT) return refused(ts, "QUOTE_IDENTITY_MISMATCH", releaseLocks)
        reconcileMark8237(ts, quote.inAmount, quote.outAmount)
        return if (clears(basis(ts, quote.inAmount), quote.outAmount, expectedSlip8189(ts, slip), CostMeter8151.sellLegFixedSol8151())) true else refused(ts, "REQUOTE_BELOW_SLICE_COST", releaseLocks)
    }

    fun acceptProceeds8168(ts: TokenState, reason: String, raw: Long, outLamports: Long, slip: Int): Boolean {
        if (ts.position.isPaperPosition || !profitTaking(reason)) return true
        PipelineHealthCollector.labelInc("PROFIT_EXIT_TRUTH_CHECK_ROUTE_8168")
        reconcileMark8237(ts, raw, outLamports)
        return if (clears(basis(ts, raw), outLamports, expectedSlip8189(ts, slip), CostMeter8151.sellLegFixedSol8151())) true
        else refused(ts, "ROUTE_PROCEEDS_BELOW_SLICE_COST", releaseLocks = false)
    }

    /**
     * V5.0.8237 §A_DISPROVEN_MARK_STOPS_HERE — the executable quote is the only price a profit exit can bank; when the
     * current mark far above it is corrected. A later quote cannot disprove an earlier, same-basis verified peak.
     * The high is bounded by the current quote and that position's recorded VERIFIED excursion; an unsupported unit
     * spike is still removed rather than preserved as profit. 8236 forensic (YEARN): +1909%/+2000% displayed, +3.5% executable, 20 of 21 profit quotes
     * refused against slice cost — the quote proved the mark wrong 20 times and nothing acted on it.
     */
    private const val MARK_DISPROOF_RATIO_8237 = 1.5

    /** Pure: the USD price a quote actually states for the slice, or NaN. */
    fun quoteImpliedUsd8237(outLamports: Long, rawIn: Long, decimals: Int, solUsd: Double): Double {
        if (outLamports <= 0L || rawIn <= 0L || decimals !in 0..18 || !(solUsd > 0.0) || !solUsd.isFinite()) return Double.NaN
        val tokens = rawIn / Math.pow(10.0, decimals.toDouble())
        return (outLamports / 1e9 * solUsd) / tokens
    }

    /** Pure: is the mark more than [MARK_DISPROOF_RATIO_8237] above the executable price? */
    fun markDisproven8237(markUsd: Double, quoteUsd: Double): Boolean =
        markUsd.isFinite() && quoteUsd.isFinite() && markUsd > 0.0 && quoteUsd > 0.0 && markUsd / quoteUsd > MARK_DISPROOF_RATIO_8237

    internal fun reconcileMark8237(ts: TokenState, rawIn: Long, outLamports: Long,
                                   solUsd: Double = WalletManager.lastKnownSolPrice,
                                   nowMs: Long = System.currentTimeMillis()) {
        try {
            val canonical = CanonicalPositionAuthority6441.getPosition(ts.position.positionId) ?: return
            if (canonical.mint != ts.mint || !canonical.mode.equals(if (ts.position.isPaperPosition) "paper" else "live", true) ||
                canonical.lifecycle !in setOf(CanonicalPositionAuthority6441.Lifecycle.OPEN, CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) ||
                rawIn <= 0L || BigInteger.valueOf(rawIn) > canonical.remainingQtyRaw) return
            val dec = canonical.tokenDecimals.takeIf { it in 0..18 } ?: return
            val q = quoteImpliedUsd8237(outLamports, rawIn, dec, solUsd)
            if (!markDisproven8237(ts.lastPrice, q)) return
            val ratio = ts.lastPrice / q
            com.lifecyclebot.engine.truth.TokenFacts.writePrice(ts, q, "EXEC_QUOTE_8237", com.lifecyclebot.engine.truth.TokenFacts.Rank.CHAIN, nowMs)  // V5.0.8552 — an executable route quote is the pools' own answer
            // This is a later executable observation, not a replay of the past high.
            // Preserve only the peak authority's exact-position, same-basis VERIFIED history.
            val excursion = com.lifecyclebot.engine.truth.PositionExcursion8082.forClose(canonical.positionId)
            val sameBasis = !ts.position.priceBasisRescaled && canonical.entryPriceUsd.isFinite() && canonical.entryPriceUsd > 0.0 &&
                ts.position.entryPrice.isFinite() && ts.position.entryPrice > 0.0 &&
                kotlin.math.abs(ts.position.entryPrice / canonical.entryPriceUsd - 1.0) <= 0.02
            // V5.0.9465 supersedes multiplying a NET_SOL excursion by raw USD entry. Preserve the actual accepted
            // raw quote witness, or explicitly price-basis excursion history with its matching entry denominator.
            val witnessedRaw = com.lifecyclebot.engine.truth.PositionDisplayTruth8078.verifiedRawHigh9465(ts, canonical.entryPriceUsd, nowMs)
            val priceExcursion = excursion?.takeIf {
                sameBasis && it.source.startsWith("VERIFIED_") && it.samples > 0 &&
                    it.returnBasis9465 == com.lifecyclebot.engine.truth.ExitReturnBasis9465.PRICE_RETURN &&
                    com.lifecyclebot.engine.truth.ExitReturnBasis9465.sameDenominator(it.denominator9465, canonical.entryPriceUsd) &&
                    it.mfePct.isFinite() && it.mfePct >= 0.0 && it.mfeAtMs in canonical.openedAtMs..nowMs &&
                    it.returnBasis9465 != com.lifecyclebot.engine.truth.ExitReturnBasis9465.MIXED
            }?.let { canonical.entryPriceUsd * (1.0 + it.mfePct / 100.0) }
                ?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val verifiedPeak = maxOf(witnessedRaw ?: 0.0, priceExcursion)
            val provenHigh = maxOf(q, canonical.entryPriceUsd.takeIf { it.isFinite() && it > 0.0 } ?: q, verifiedPeak)
            val priorHigh = ts.position.highestPrice.takeIf { it.isFinite() && it > 0.0 } ?: q
            // Also restore an earlier verified high if a previous quote correction already erased it.
            ts.position.highestPrice = maxOf(verifiedPeak, minOf(priorHigh, provenHigh))
            PipelineHealthCollector.labelInc("MARK_DISPROVEN_BY_QUOTE_8237")
            if (ForensicEmitRateLimiter6356.shouldEmit("MARK_DISPROVEN_8237", ts.mint))
                ForensicLogger.lifecycle("MARK_DISPROVEN_BY_QUOTE_8237", "mint=${ts.mint} markOverQuote=${"%.2f".format(ratio)}x quoteUsd=$q verifiedHistoryUsd=$verifiedPeak peakBoundedTo=${ts.position.highestPrice}")
        } catch (_: Throwable) {}
    }

    private fun refused(ts: TokenState, why: String, releaseLocks: Boolean): Boolean {
        // Full-route refusal retains the existing pre-broadcast lease handoff.
        // Only the acquiring worker can release the execution lock, in its finally.
        if (releaseLocks && TradeVerifier.activeSellSig(ts.mint) == null) {
            com.lifecyclebot.engine.sell.CloseLease.release(ts.mint, "PROFIT_QUOTE_REFUSED_8163")
            HostWalletTokenTracker.clearSellInFlight(ts.mint, "PROFIT_QUOTE_REFUSED_8163")
            // No verifier is owned by this preflight. A concurrent signature must survive.
            SellBalanceProof8237.invalidate8237(ts.mint)
        }
        refusals.incrementAndGet()
        PipelineHealthCollector.labelInc("PROFIT_EXIT_TRUTH_REFUSED_8163_$why")
        PipelineHealthCollector.labelInc("PROFIT_EXIT_REFUSED_8163_$why")  // V5.0.8363
        // V5.0.8363 — a refusal is not a sign / send failure: the spine books it as PROFIT_EXIT_REFUSED_8163_<why>.
        try { com.lifecyclebot.engine.sell.SellRouteSpine8144.noteRefused8363(ts.mint, "PROFIT_EXIT_REFUSED_8163_$why") } catch (_: Throwable) {}
        if (ForensicEmitRateLimiter6356.shouldEmit("PROFIT_EXIT_TRUTH_8163", ts.mint))
            ForensicLogger.lifecycle("PROFIT_EXIT_TRUTH_REFUSED_8163", "mint=${ts.mint} reason=$why action=refresh_profit_evidence_structural_exits_remain_available")
        return false
    }
}
