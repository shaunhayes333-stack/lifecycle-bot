package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.8078 — ONE PRICE, ONE BASIS, EVERY SCREEN.
 *
 * Operator, 8077 screenshots: the Open Positions card showed SI "Entry $0.001973 · 2.00K tokens · mark $0.001710
 * · +19.9%" while the detail sheet showed "Entry $0.001850 · 1.62K · -7.58%" and the engine stopped it at -7%.
 * Every surface read its own mix of TokenState.position, the buy-fill registry, locked entry metrics, the host
 * wallet tracker and ts.ref. This is the single read-only projection every position display consumes:
 *
 *   basis  the canonical position (wallet-proven entry USD/token, REMAINING raw quantity, remaining cost =
 *          entry cost - cost basis already sold) when one exists for this positionId and mode; else the runtime
 *          position, labelled as such.
 *   mark   the canonical EXIT_ECONOMIC mark (the chain/route-verified price the exit engine acts on) when fresh;
 *          otherwise the runtime mark, labelled unverified. Never mixed within one view.
 *   pnl    mark / entry - 1, validated by OpenPnlSanity on exactly the pair displayed.
 *
 * Read-only: no ledger, position or registry mutation. Safe on the UI thread (map reads only).
 */
object PositionDisplayTruth8078 {
    private const val VERIFIED_MARK_MAX_AGE_MS = 30_000L
    private val divergenceLoggedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** V5.0.9465 — the existing peak owner also owns proof of the denominator used by a live profit comparison.
     * No historical peak is converted or overwritten. A typed checkpoint may restore this window only after fresh
     * exact-lot canonical proof; a legacy/rebased lot rebuilds from accepted marks. Missing proof releases an ordinary
     * hold; it cannot suppress a stop or safety exit. */
    internal data class ProfitScope9465(val mint: String, val positionId: String, val entryTime: Long, val generation: Long)
    data class ProfitReturn9465(val pnlPct: Double, val peakPct: Double, val markAtMs: Long, val comparisonKey: String,
                               val returnBasis: String, val unitCost9565: Double = Double.NaN,
                               val runnerEntryFeePct: Double = 0.0,
                               val heldQuote: HeldExitQuote8189.Quote8189? = null)
    private data class ProfitWitness9465(val basis: String, val denominator: Double, val peak: Double,
                                        val observedAtMs: Long, val epoch: Long,
                                        val rawEntryUsd: Double, val rawHighUsd: Double)
    private const val MAX_PROFIT_WITNESSES_9465 = 2_000 // same bounded position scale as the existing trail owners
    private val profitEpoch9465 = java.util.concurrent.atomic.AtomicLong()
    private val profitWitness9465 = object : LinkedHashMap<ProfitScope9465, ProfitWitness9465>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ProfitScope9465, ProfitWitness9465>?): Boolean =
            size > MAX_PROFIT_WITNESSES_9465
    }

    private fun profitScope9465(ts: TokenState): ProfitScope9465? {
        val p = ts.position
        if (!p.isOpen || p.isPaperPosition || p.positionId.isBlank() || p.entryTime <= 0L || ts.mint.isBlank()) return null
        val generation = try { com.lifecyclebot.engine.BotRuntimeController.currentGeneration() } catch (_: Throwable) { return null }
        return ProfitScope9465(ts.mint, p.positionId, p.entryTime, generation)
    }

    private fun profitBasis9465(v: View): Pair<String, Double> =
        if (v.solanaPosition) ExitReturnBasis9465.NET_SOL_ON_COST to ExitReturnBasis9465.unitCost(v.costSol, v.qty)
        else ExitReturnBasis9465.PRICE_RETURN to v.entryUsd

    internal fun witnessProfit9465(scope: ProfitScope9465, v: View, nowMs: Long,
                                  restored: com.lifecyclebot.data.PositionProfitWitness9465? = null) {
        val (basis, denominator) = profitBasis9465(v)
        if (!v.markVerified || !v.basisOk || !v.pnlPct.isFinite() || !denominator.isFinite() || denominator <= 0.0 ||
            v.markAgeMs !in 0L..VERIFIED_MARK_MAX_AGE_MS) return
        val at = nowMs - v.markAgeMs
        if (at < scope.entryTime) return // an equal-quantity quote from before this entry is not this lot's mark
        val cached = synchronized(profitWitness9465) { profitWitness9465[scope] }
        // A saved percentage alone is never restored as live profit authority. A new runtime generation can adopt
        // only the same mint/position/entry and unit cost, on a current canonical basis and a newer verified quote.
        val checkpoint = restored?.takeIf { cached == null && v.canonicalBasis && it.valid9465() &&
            it.mint == scope.mint && it.positionId == scope.positionId && it.entryTimeMs == scope.entryTime &&
            it.returnBasis == basis && ExitReturnBasis9465.sameDenominator(it.denominator, denominator) &&
            it.markAtMs <= at }
        val rawCheckpoint = restored?.takeIf { cached == null && v.canonicalBasis && it.valid9465() && it.hasRawPrice9465() &&
            it.mint == scope.mint && it.positionId == scope.positionId && it.entryTimeMs == scope.entryTime &&
            ExitReturnBasis9465.sameDenominator(it.rawEntryUsd, v.entryUsd) && it.markAtMs <= at }
        val prior = cached ?: checkpoint?.let { ProfitWitness9465(it.returnBasis, it.denominator, it.peakPct,
            it.markAtMs, profitEpoch9465.incrementAndGet(), it.rawEntryUsd, it.rawHighUsd) }
        val samePrior = prior != null && prior.basis == basis && ExitReturnBasis9465.sameDenominator(prior.denominator, denominator)
        // A retained HWM on an older denominator cannot waive the existing jump rule for this new window.
        // The external corroboration-cache read stays outside the witness monitor.
        if (!peakStepCorroborated8128(scope.mint, if (samePrior) prior!!.peak else 0.0, v.pnlPct, v.markUsd)) return
        synchronized(profitWitness9465) {
            if (profitWitness9465[scope] !== cached) return // concurrent accepted mark owns the update
            val old = prior
            val same = old != null && old.basis == basis && ExitReturnBasis9465.sameDenominator(old.denominator, denominator)
            // An out-of-order/repeated quote cannot create another distinct mark or import a future peak.
            if (cached != null && at < cached.observedAtMs) return
            if (same && at < old!!.observedAtMs) return
            if (same && at == old!!.observedAtMs && cached != null) return
            val rawEntry = v.entryUsd.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
            val rawPrevious = cached?.takeIf { ExitReturnBasis9465.sameDenominator(it.rawEntryUsd, rawEntry) }
                ?.rawHighUsd?.takeIf { it.isFinite() && it > 0.0 } ?: rawCheckpoint?.rawHighUsd
            val rawMark = v.markUsd.takeIf { it.isFinite() && it > 0.0 && rawEntry.isFinite() }
            // A cost-per-token correction resets the economic window, but cannot erase an actual same-entry USD quote.
            // An entry-price denomination correction does reset this raw window. No runtime ts.price is imported here.
            val rawHigh = if (rawMark != null) maxOf(rawPrevious ?: rawMark, rawMark) else rawPrevious ?: Double.NaN
            val accepted = ProfitWitness9465(basis, denominator,
                if (same) maxOf(old!!.peak, v.pnlPct) else v.pnlPct, at,
                if (same) old!!.epoch else profitEpoch9465.incrementAndGet(), rawEntry, rawHigh)
            profitWitness9465[scope] = accepted
            accepted
        }.also { accepted ->
            // Format once per accepted quote, outside the peak monitor. No re-read of a
            // mutable quote, basis or fee. This is a mark, never proof of a sale.
            val q = v.heldQuote
            if (q != null && q.observedAtMs == at && v.canonicalBasis) try {
                com.lifecyclebot.engine.HeldProtectionEvidence.marks.add(
                    "key=${scope.mint}|${scope.positionId}|${scope.entryTime}|${scope.generation}|${accepted.epoch} " +
                        "mark=$at read=$nowMs raw=${q.rawQty} source=${q.source} pool=${q.reservePool9499} " +
                        "outSol=${q.proceedsSol} basisSol=${v.costSol} netSol=${v.pnlSol} netPct=${v.pnlPct} " +
                        "peakPct=${accepted.peak} withinFloorAge=${com.lifecyclebot.engine.ProfitFloorBook9499.markFresh9843(at, nowMs)}")
            } catch (_: Exception) { /* No effect on the verified witness. */ }
        }
    }

    private fun checkpointProfit9465(scope: ProfitScope9465,
                                    previous: com.lifecyclebot.data.PositionProfitWitness9465?): com.lifecyclebot.data.PositionProfitWitness9465? {
        val w = synchronized(profitWitness9465) { profitWitness9465[scope] } ?: return null
        // A repeated cached quote is not a new checkpoint event. Reuse the immutable record on those hot reads.
        if (previous != null && previous.mint == scope.mint && previous.positionId == scope.positionId &&
            previous.entryTimeMs == scope.entryTime && previous.returnBasis == w.basis &&
            previous.denominator == w.denominator && previous.peakPct == w.peak && previous.markAtMs == w.observedAtMs &&
            previous.rawEntryUsd.toBits() == w.rawEntryUsd.toBits() && previous.rawHighUsd.toBits() == w.rawHighUsd.toBits())
            return previous
        return com.lifecyclebot.data.PositionProfitWitness9465(scope.mint, scope.positionId, scope.entryTime,
            w.basis, w.denominator, w.peak, w.observedAtMs, w.rawEntryUsd, w.rawHighUsd)
    }

    /** ProfitExitTruth has already proved a new exact-position route quote and canonical entry before calling this.
     * That quote may disprove today's mark, not an older actual raw USD high. Legacy percentage-only records provide
     * no raw price proof. The checkpoint clock is the coverage end; it is not asserted to be the peak's exact clock. */
    internal fun verifiedRawHigh9465(ts: TokenState, canonicalEntryUsd: Double, nowMs: Long): Double? {
        val pos = ts.position
        val scope = profitScope9465(ts) ?: return null
        if (pos.priceBasisRescaled) return null
        val w = synchronized(profitWitness9465) { profitWitness9465[scope] }
        if (w != null) return w.rawHighUsd.takeIf { ts.position === pos && scope == profitScope9465(ts) &&
            w.observedAtMs <= nowMs && it.isFinite() && it > 0.0 &&
            ExitReturnBasis9465.sameDenominator(w.rawEntryUsd, canonicalEntryUsd) }
        val saved = pos.profitWitness9465 ?: return null
        return saved.rawHighUsd.takeIf { ts.position === pos && scope == profitScope9465(ts) && saved.valid9465() && saved.hasRawPrice9465() &&
            saved.mint == scope.mint && saved.positionId == scope.positionId && saved.entryTimeMs == scope.entryTime &&
            saved.markAtMs <= nowMs && ExitReturnBasis9465.sameDenominator(saved.rawEntryUsd, canonicalEntryUsd) }
    }

    /** Read-only live profit inputs. The verified quote's own clock, not a refreshed raw-price clock, pairs marks.
     * The witness is written only by ratchetPeak8080 after its existing verification/corroboration checks. */
    fun profitReturn9465(ts: TokenState, nowMs: Long = System.currentTimeMillis()): ProfitReturn9465? {
        val scope = profitScope9465(ts) ?: return null
        val v = try { view(ts, nowMs) } catch (_: Throwable) { return null }
        if (scope != profitScope9465(ts)) return null
        return profitReturnFromView9465(scope, v, nowMs)
    }

    // An executor read can only confirm a trigger. It cannot write a new peak
    // or promote a chart-only observation to verified remaining-quantity evidence.
    internal fun recheckLock9499(ts: TokenState, nowMs: Long): ProfitReturn9465? {
        val pos = ts.position
        val scope = profitScope9465(ts) ?: return null
        val v = view(ts, nowMs)
        if (!v.solanaPosition || !v.canonicalBasis || !v.markUsd.isFinite() || v.markUsd <= 0.0 ||
            v.markAgeMs !in 0L..HeldExitQuote8189.QUOTE_FRESH_MS_8189 || pos !== ts.position || scope != profitScope9465(ts)) return null   // V5.0.9847 (R309)
        return profitReturnFromView9465(scope, v, nowMs)
    }

    /** Reuse the card's exact view and observation clock. No extra quote, peak update or new witness. */
    internal fun cardProfit9495(ts: TokenState, v: View?): ProfitReturn9465? {
        if (v == null || v.asOf9495 <= 0L) return null
        val scope = profitScope9465(ts) ?: return null
        if (v.lot9495 != scope.positionId || v.entryTime9495 != scope.entryTime || v.mint9495 != scope.mint) return null
        return profitReturnFromView9465(scope, v, v.asOf9495)
    }

    internal fun profitReturnFromView9465(scope: ProfitScope9465, v: View, nowMs: Long): ProfitReturn9465? {
        if (!v.markVerified || !v.basisOk || !v.pnlPct.isFinite() || v.markAgeMs !in 0L..VERIFIED_MARK_MAX_AGE_MS) return null
        val (basis, denominator) = profitBasis9465(v)
        val w = synchronized(profitWitness9465) { profitWitness9465[scope] } ?: return null
        if (w.basis != basis || !ExitReturnBasis9465.sameDenominator(w.denominator, denominator)) return null
        val at = nowMs - v.markAgeMs
        if (at < scope.entryTime || at < w.observedAtMs) return null
        return ProfitReturn9465(v.pnlPct, w.peak, at,
            "${scope.mint}|${scope.positionId}|${scope.entryTime}|${scope.generation}|${w.epoch}", basis, denominator, v.runnerEntryFeePct, v.heldQuote)
    }

    internal fun resetProfitWitnessForTest9465() = synchronized(profitWitness9465) { profitWitness9465.clear() }
    internal fun profitWitnessCountForTest9465(): Int = synchronized(profitWitness9465) { profitWitness9465.size }

    data class View(
        val entryUsd: Double,
        val qty: Double,
        val costSol: Double,
        val markUsd: Double,
        val markSource: String,
        val markAgeMs: Long,
        val markVerified: Boolean,
        val canonicalBasis: Boolean,
        val basisOk: Boolean,
        val basisReason: String,
        val pnlPct: Double,
        val pnlSol: Double,
        val valueSol: Double,
        val executablePnlPct: Double? = null,
        val executablePnlSol: Double? = null,
        val solanaPosition: Boolean = true,
        val asOf9495: Long = 0L, val entryTime9495: Long = 0L,
        val lot9495: String = "", val mint9495: String = "",
        val heldQuote: HeldExitQuote8189.Quote8189? = null,
        val runnerEntryFeePct: Double = 0.0,
    ) {
        fun canDisplayPnl(paper: Boolean): Boolean = basisOk &&
            (paper || !solanaPosition || (executablePnlPct?.isFinite() == true && executablePnlSol?.isFinite() == true))

        /** Short tag for the mark line: the operator can see which price they are reading. */
        val markTag: String get() = if (markVerified) "exit estimate" else "indicative"
    }

    /**
     * V5.0.8080 §PEAK_IS_CHAIN_VERIFIED. Operator: "the peak should be real. all pricing is meant to be block chain
     * verified data." A LIVE position's peak (position.peakGainPct, which arms every profit lock, give-back and
     * lifecycle promotion) may ratchet only from the fresh chain/route-verified EXIT_ECONOMIC mark, validated by
     * OpenPnlSanity on that exact pair; a provider/runtime tick that runs ahead of it never writes the peak.
     * PAPER has no chain mark and ratchets from its market price as before.
     * Returns the pnl that was eligible to ratchet (verified for LIVE), or null when LIVE has no verified mark.
     */
    fun ratchetPeak8080(ts: TokenState, candidatePnlPct: Double, writer: String): Double? {
        val pos = ts.position
        if (!pos.isOpen || !candidatePnlPct.isFinite()) return null
        if (pos.isPaperPosition) {
            // V5.0.9538 — PAPER has no chain quote, but it still must not turn a
            // mark that the shared identity authorities rejected into a peak,
            // trail arm, learner excursion or later profit-floor trigger.
            val identitySuppressed = try { MarkIdentityExecutionGate7230.isExecutionSuppressed7243(ts.mint) } catch (_: Throwable) { true }
            val markInvalid = try { MarkAuthorityInvalidLatch6499.isInvalid(ts.mint) } catch (_: Throwable) { true }
            if (identitySuppressed || markInvalid) {
                try {
                    com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                        if (identitySuppressed) "PAPER_PEAK_IDENTITY_SUPPRESSED_9538" else "PAPER_PEAK_MARK_INVALID_9538",
                    )
                } catch (_: Throwable) {}
                return null
            }
            try { PositionExcursion8082.observe(pos.positionId, candidatePnlPct, "PAPER_MARK_$writer", denominator9465 = pos.entryPrice) } catch (_: Throwable) {}
            if (candidatePnlPct > pos.peakGainPct) pos.peakGainPct = candidatePnlPct
            return candidatePnlPct
        }
        val scope9465 = profitScope9465(ts)
        val now9465 = System.currentTimeMillis()
        val v = try { view(ts, now9465) } catch (_: Throwable) { null }
        return acceptLive9499(ts, pos, scope9465, v, now9465, candidatePnlPct, writer)
    }

    private val venueRefresh9743 = HeldRefresh9743()

    // A quiet stream and an occupied sell-quote worker must not put a held curve or pool
    // behind a route call. Only enqueue a read. The regular quote path validates the answer.
    private fun refreshVenue9743(mint: String, id: String, now: Long, quote: HeldExitQuote8189.Quote8189?) {
        val interval = HeldHotMarkAuthority7419.HELD_RESERVE_TOPUP_MS_9512
        if (quote != null && now - quote.observedAtMs in 0L until interval) return
        val lot = CanonicalPositionAuthority6441.getPosition(id) ?: return
        if (!lot.mode.equals("live", true) || lot.mint != mint || lot.positionId != id ||
            (lot.lifecycle != CanonicalPositionAuthority6441.Lifecycle.OPEN &&
                lot.lifecycle != CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) ||
            !com.lifecyclebot.engine.RuntimeModeAuthority.isLive()) return
        if (venueRefresh9743.claim(mint, id, lot.openedAtMs, lot.remainingQtyRaw, quote?.observedAtMs ?: 0L, now, interval))
            OnChainDepth8038.requestHeld9512(mint.removePrefix("solana|"), interval)
    }

    // The rapid loop can receive a new sell quote even when the raw price feed
    // is quiet. Feed it through the same basis, jump and checkpoint writer,
    // exactly once per observed quote. No synthetic price or time is supplied.
    // V5.0.9834 — the live profit floor waited on this return on every poll (28 Dec 23:04: 43 of 43, 29 Dec 01:16: 1 of 1, 26 Dec:
    // 533 of 533) while held sell quotes were answered (01:16: 110 asked, 110 ok); the one combined test hid which link failed.
    // Each refusal now names its link for the floor's own waiting line (LiveProfitLock9499.waitingWhy9738).
    private val miss9834 = ConcurrentHashMap<String, String>()
    internal fun miss9834(mint: String): String = miss9834[mint] ?: "UNKNOWN"
    private fun missed9834(mint: String, why: String): ProfitReturn9465? {
        if (miss9834.size > 512) miss9834.clear()
        miss9834[mint] = why
        return null
    }

    internal fun rapidProfit9499(ts: TokenState, nowMs: Long): ProfitReturn9465? {
        val pos = ts.position
        val scope = profitScope9465(ts) ?: return missed9834(ts.mint, "NO_SCOPE")
        val v = view(ts, nowMs)
        if (v.solanaPosition && pos === ts.position) try {
            refreshVenue9743(ts.mint, pos.positionId, nowMs, v.heldQuote)
        } catch (_: Exception) { /* A rejected refresh must not prevent an existing stop or lock. */ }
        when {
            !v.solanaPosition -> return missed9834(ts.mint, "NOT_SOLANA_PRICED")
            !v.canonicalBasis -> return missed9834(ts.mint, "NO_CANONICAL_LOT")
            !v.markVerified -> return missed9834(ts.mint, if (v.heldQuote == null) "NO_HELD_SELL_QUOTE" else "HELD_QUOTE_NO_PROCEEDS")
            !v.basisOk -> return missed9834(ts.mint, "BASIS_" + v.basisReason.ifBlank { "REJECTED" }.take(40))
            !v.pnlPct.isFinite() -> return missed9834(ts.mint, "PNL_NAN")
            v.markAgeMs !in 0L..HeldExitQuote8189.QUOTE_FRESH_MS_8189 -> return missed9834(   // V5.0.9847 (R309) — the quote's own freshness
                ts.mint, "MARK_AGE_" + (if (v.markAgeMs < 0L) "NEG" else "${v.markAgeMs / 1000L}S"))
            pos !== ts.position || scope != profitScope9465(ts) -> return missed9834(ts.mint, "LOT_CHANGED")
        }
        val at = nowMs - v.markAgeMs
        if (at < scope.entryTime) return missed9834(ts.mint, "MARK_BEFORE_ENTRY")
        val prior = synchronized(profitWitness9465) { profitWitness9465[scope] }
        if (prior != null && at < prior.observedAtMs) return missed9834(ts.mint, "MARK_OLDER_THAN_WITNESS")
        if (prior == null || prior.observedAtMs < at) {
            acceptLive9499(ts, pos, scope, v, nowMs, v.pnlPct, "RAPID_QUOTE_9499") ?: return missed9834(ts.mint, "PEAK_STEP_REFUSED")
        }
        val seen = synchronized(profitWitness9465) { profitWitness9465[scope] } ?: return missed9834(ts.mint, "NO_WITNESS")
        if (seen.observedAtMs != at || ts.position !== pos || scope != profitScope9465(ts)) return missed9834(ts.mint, "WITNESS_NOT_THIS_MARK")
        return profitReturnFromView9465(scope, v, nowMs) ?: missed9834(ts.mint, "RETURN_REFUSED")
    }

    private fun acceptLive9499(ts: TokenState, pos: com.lifecyclebot.data.Position, scope9465: ProfitScope9465?,
                               v: View?, now9465: Long, candidatePnlPct: Double, writer: String): Double? {
        if (v == null || !v.markVerified || !v.basisOk || !v.pnlPct.isFinite()) {
            if (candidatePnlPct > pos.peakGainPct) try {
                com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PEAK_UNVERIFIED_MARK_REFUSED_8080_$writer")
            } catch (_: Throwable) {}
            return null
        }
        if (candidatePnlPct > v.pnlPct + 5.0 && candidatePnlPct > pos.peakGainPct) try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PEAK_TICK_AHEAD_OF_VERIFIED_MARK_8080_$writer")
        } catch (_: Throwable) {}
        if (v.pnlPct > pos.peakGainPct && !peakStepCorroborated8128(ts.mint, pos.peakGainPct, v.pnlPct, v.markUsd)) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PEAK_UNCORROBORATED_JUMP_REFUSED_8128_$writer") } catch (_: Throwable) {}
            requestCorroboration8128(ts.mint)
            return null
        }
        // V5.0.9465 — supersedes comparing raw token-price return with this economic peak in the profit consumers.
        // Preserve the historical HWM; the existing ratchet's accepted mark establishes a comparable live window.
        if (scope9465 != null && ts.position === pos && scope9465 == profitScope9465(ts)) {
            witnessProfit9465(scope9465, v, now9465, pos.profitWitness9465)
            if (ts.position === pos && scope9465 == profitScope9465(ts))
                pos.profitWitness9465 = checkpointProfit9465(scope9465, pos.profitWitness9465)
        }
        // The excursion remains measurement only; it does not authorize the live comparison.
        val observed9499 = now9465 - v.markAgeMs
        if (v.canonicalBasis && v.solanaPosition && observed9499 in pos.entryTime..now9465 &&
            ts.position === pos && v.pnlPct > pos.peakGainPct) {
            try { com.lifecyclebot.engine.ExitProfile7955.notePeak7955(ts.mint, pos.positionId, v.pnlPct, observed9499) }
            catch (_: Exception) { /* Diagnostic learning cannot stop the exit owner. */ }
        }
        try { PositionExcursion8082.observe(pos.positionId, v.pnlPct, "VERIFIED_${v.markSource}",
            returnBasis9465 = if (v.solanaPosition) ExitReturnBasis9465.NET_SOL_ON_COST else ExitReturnBasis9465.PRICE_RETURN,
            denominator9465 = if (v.solanaPosition) ExitReturnBasis9465.unitCost(v.costSol, v.qty) else v.entryUsd) } catch (_: Throwable) {}
        if (v.pnlPct > pos.peakGainPct) pos.peakGainPct = v.pnlPct
        return v.pnlPct
    }

    /**
     * V5.0.8128 — a peak may not more than double in one ratchet past +100% on one mark alone (SAC: one tick from
     * ~0% to +1988%, ~23x the coin's real price). Such a step needs the mark within 25% of the coin's own executed trades
     * ([tapeAgrees9729]) or of a price two independent feeds agreed on in the last few minutes. A real run climbs through many ratchets, each under the bar.
     */
    fun peakStepCorroborated8128(mint: String, oldPeakPct: Double, newPeakPct: Double, markUsd: Double): Boolean {
        if (!jumpNeedsCorroboration8128(oldPeakPct, newPeakPct)) return true
        val now = System.currentTimeMillis()
        val own9729 = try { tapeAgrees9729(TradeTape8100.prints8128(mint, now, OWN_TRADES_WINDOW_MS_9729), markUsd,
            com.lifecyclebot.engine.WalletManager.lastKnownSolPrice) } catch (_: Throwable) { false }
        if (own9729) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PEAK_JUMP_PROVEN_BY_OWN_TRADES_9729") } catch (_: Throwable) {}
            return true
        }
        val agreed = try { com.lifecyclebot.network.ParallelMarkFanout7088.corroboratedPrice8128(mint) } catch (_: Throwable) { null }
        return markAgrees8128(markUsd, agreed)
    }

    /** How far back the coin's own executed trades still speak for a new high. */
    internal const val OWN_TRADES_WINDOW_MS_9729 = 15_000L

    /**
     * V5.0.9729 §A_RUN_ITS_OWN_TRADES_PROVE_IS_A_RUN — 8128 believed a high that more than doubled between two reads only when two
     * OUTSIDE feeds agreed on it. A pump coin minutes old is priced by none of them, so a coin that ran while the phone was paused
     * kept its old peak and its profit lock never armed. The trades that moved it are the better witness: two or more executed
     * trades at different times in the last [OWN_TRADES_WINDOW_MS_9729], at least one decoded from the chain itself, each within
     * 25 % of the mark. One tick, one feed's own trades or a unit error still proves nothing.
     */
    internal fun tapeAgrees9729(prints: List<TradeTape8100.Print8128>, markUsd: Double, solUsd: Double): Boolean {
        if (!(markUsd > 0.0) || !markUsd.isFinite() || !(solUsd > 0.0) || !solUsd.isFinite()) return false
        val near = prints.filter { !it.priceOnly && it.sol >= OWN_TRADE_MIN_SOL_9729 && markAgrees8128(markUsd, it.priceSol * solUsd) }
        return near.distinctBy { it.atMs }.size >= 2 && near.any {
            it.source == TradeTape8100.SRC_HELIUS_8169 || it.source == com.lifecyclebot.network.HeliusCurveTape8354.SRC_HELIUS_CURVE_8354 }
    }
    private const val OWN_TRADE_MIN_SOL_9729 = 0.02

    /** Pure: the step from [oldPeakPct] to [newPeakPct] more than doubles the position's value multiple, past +100%. */
    fun jumpNeedsCorroboration8128(oldPeakPct: Double, newPeakPct: Double): Boolean =
        newPeakPct > 100.0 && (1.0 + newPeakPct / 100.0) > 2.0 * (1.0 + oldPeakPct.coerceAtLeast(0.0) / 100.0)

    /** Pure: [markUsd] sits within 25% of the corroborated price. */
    fun markAgrees8128(markUsd: Double, agreedUsd: Double?): Boolean =
        agreedUsd != null && agreedUsd > 0.0 && markUsd > 0.0 && kotlin.math.abs(markUsd / agreedUsd - 1.0) <= 0.25

    /**
     * V5.0.8133 — the 8128 rule for every other high/peak writer (position highestPrice, exit trackers, shadow and
     * forward-return labels, call sweeps): a step from [oldHighUsd] to [candidateUsd] that more than doubles the
     * multiple over [basisUsd] past +100% is accepted only when [candidateUsd] agrees with a two-feed price.
     * A refused step asks every feed once and the writer keeps its old high; a real run passes on the next agreeing mark.
     */
    fun highStepOk8133(mint: String, basisUsd: Double, oldHighUsd: Double, candidateUsd: Double, writer: String): Boolean {
        if (!(basisUsd > 0.0) || !candidateUsd.isFinite() || candidateUsd <= oldHighUsd) return true
        val oldPct = (maxOf(oldHighUsd, basisUsd) / basisUsd - 1.0) * 100.0
        val newPct = (candidateUsd / basisUsd - 1.0) * 100.0
        if (peakStepCorroborated8128(mint, oldPct, newPct, candidateUsd)) return true
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("PEAK_UNCORROBORATED_JUMP_REFUSED_8133_$writer") } catch (_: Throwable) {}
        requestCorroboration8128(mint)
        return false
    }

    /** V5.0.8133 — the high a writer may keep: [candidateUsd] when it is a corroborated (or ordinary) step, else [oldHighUsd]. */
    fun acceptedHigh8133(mint: String, basisUsd: Double, oldHighUsd: Double, candidateUsd: Double, writer: String): Double =
        if (highStepOk8133(mint, basisUsd, oldHighUsd, candidateUsd, writer)) maxOf(oldHighUsd, candidateUsd) else oldHighUsd

    private val corroborationAskedAt8128 =java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * 8791: a suspect high used to spawn an UNBOUNDED OS thread per mint. During
     * a broad shadow/label sweep this can queue hundreds of eight-source mark
     * passes at once, starving the same observation pool live marks need.
     * Protective inventory has its own small queue; speculative background
     * corroboration can never consume its workers. A full queue is a missing
     * observation, never permission to accept the disputed price.
     */
    internal fun newCorroborationPool8791(name: String, threads: Int, queue: Int): java.util.concurrent.ThreadPoolExecutor =
        java.util.concurrent.ThreadPoolExecutor(
            threads, threads, 30L, java.util.concurrent.TimeUnit.SECONDS,
            java.util.concurrent.ArrayBlockingQueue<Runnable>(queue),
            { r -> Thread(r, name).apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }

    private val heldCorroboration8791 = newCorroborationPool8791("peak-held-8791", 2, 8)
    private val backgroundCorroboration8791 = newCorroborationPool8791("peak-background-8791", 1, 12)

    /** Ask every feed for this mint once (at most every 20 s), off the caller's thread. */
    private fun requestCorroboration8128(mint: String) {
        val now = System.currentTimeMillis()
        var claimed8791 = false
        corroborationAskedAt8128.compute(mint) { _, prior ->
            if (prior == null || now - prior >= 20_000L) {
                claimed8791 = true
                now
            } else prior
        }
        if (!claimed8791) return
        if (corroborationAskedAt8128.size > 500) corroborationAskedAt8128.entries.removeIf { now - it.value > 600_000L }
        val held8791 = try { com.lifecyclebot.engine.HeldPositionSupervisor7246.isHeld(mint) } catch (_: Throwable) { false }
        val pool8791 = if (held8791) heldCorroboration8791 else backgroundCorroboration8791
        try {
            pool8791.execute {
                try { com.lifecyclebot.network.ParallelMarkFanout7088.resolve7088(listOf(mint)) } catch (_: Throwable) {}
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc(
                if (held8791) "PEAK_HELD_CORROBORATION_RETRYABLE_8791" else "PEAK_BACKGROUND_CORROBORATION_RETRYABLE_8791",
            ) } catch (_: Throwable) {}
        }
    }

    /** Net value of the actual quoted quantity, never a spot-price percentage applied to SOL basis. */
    internal fun executableNetPnl(costSol: Double, qty: Double, quoteUsd: Double, solUsd: Double, fixedFeeSol: Double): Double? {
        if (!costSol.isFinite() || costSol <= 0.0 || !qty.isFinite() || qty <= 0.0 ||
            !quoteUsd.isFinite() || quoteUsd <= 0.0 || !solUsd.isFinite() || solUsd <= 0.0 ||
            !fixedFeeSol.isFinite() || fixedFeeSol < 0.0) return null
        return (EconomicUnitInvariant7061.usdToSol(qty * quoteUsd, solUsd) - fixedFeeSol - costSol)
            .takeIf { it.isFinite() }
    }

    // A routed quote has no proven pool. A reserve estimate may name its own
    // pool only for the same remaining quantity, entry and case-sensitive address.
    // Never use the pool of an unrelated chart print to validate a sale quote.
    private fun quotePool9499(mint: String, quote: HeldExitQuote8189.Quote8189,
                               row: CanonicalPositionAuthority6441.Position?): String {
        if (row == null || quote.source != "VENUE_RESERVE_POOL" || quote.reservePool9499.isBlank() ||
            quote.reservePool9499 != row.entryPoolAddress || !HeldExitQuote8189.bound9496(quote, mint, row)) return ""
        return quote.reservePool9499
    }

    // A held estimate describes the quantity, not the pool. A missing identity must still
    // fail the extreme-ratio check, but it cannot establish contradictory provenance.
    // A named, different pool (including case changes) retains the normal quarantine.
    private fun basisSource9499(quote: HeldExitQuote8189.Quote8189?, entryPool: String, display: String): String {
        if (quote == null) return display
        return when (quote.source) {
            HeldExitQuote8189.SOURCE_8189, "VENUE_RESERVE_CURVE" ->
                if (quote.reservePool9499.isBlank()) "" else display
            "VENUE_RESERVE_POOL" ->
                if (!com.lifecyclebot.engine.OpenPnlSanity.hasConcretePool9499(quote.reservePool9499) ||
                    !com.lifecyclebot.engine.OpenPnlSanity.hasConcretePool9499(entryPool)) "" else display
            else -> display
        }
    }

    // The verified return deducts the estimated sale cost. The canonical buy books entry
    // fees separately from principal. Once any quantity is sold, feesSol can contain sale
    // costs as well, so the total can no longer establish the untouched lot's entry fee.
    internal fun runnerEntryFeePct(row: CanonicalPositionAuthority6441.Position?,
                                   quote: HeldExitQuote8189.Quote8189?): Double {
        if (row == null || quote == null || row.lifecycle != CanonicalPositionAuthority6441.Lifecycle.OPEN ||
            row.originalQtyRaw.signum() <= 0 || row.remainingQtyRaw != row.originalQtyRaw ||
            row.soldCostBasisSol != 0.0 || row.realizedProceedsSol != 0.0 || row.realizedPnlSol != 0.0 ||
            !row.feesSol.isFinite() || row.feesSol <= 0.0 || !row.entryCostSol.isFinite() || row.entryCostSol <= 0.0 ||
            !HeldExitQuote8189.bound9496(quote, row.mint, row)) return 0.0
        return (row.feesSol / row.entryCostSol * 100.0).takeIf { it.isFinite() } ?: 0.0
    }

    fun view(ts: TokenState, nowMs: Long = System.currentTimeMillis()): View {
        val pos = ts.position
        val mode = if (pos.isPaperPosition) "PAPER" else "LIVE"
        val canon = try {
            pos.positionId.takeIf { it.isNotBlank() }?.let { CanonicalPositionAuthority6441.getPosition(it) }
                ?.takeIf {
                    it.mode.equals(mode, true) && it.mint == ts.mint &&
                        (it.lifecycle == CanonicalPositionAuthority6441.Lifecycle.OPEN ||
                            it.lifecycle == CanonicalPositionAuthority6441.Lifecycle.PARTIALLY_CLOSED) &&
                        it.remainingQtyRaw.signum() > 0 && it.quantityScale in 0..18 && it.entryPriceUsd > 0.0
                }
        } catch (_: Throwable) { null }

        val entryUsd: Double
        val qty: Double
        val costSol: Double
        if (canon != null) {
            entryUsd = canon.entryPriceUsd
            qty = canon.remainingQtyRaw.toBigDecimal().movePointLeft(canon.quantityScale).toDouble()
            costSol = (canon.entryCostSol - canon.soldCostBasisSol).coerceAtLeast(0.0)
            noteDivergence(ts, pos.entryPrice, entryUsd, pos.qtyToken, qty)
        } else {
            entryUsd = pos.entryPrice
            qty = pos.qtyToken
            costSol = pos.costSol
        }

        val verified = try {
            CanonicalPriceMarkRegistry6522.get(ts.mint, CanonicalMarkPurpose6570.EXIT_ECONOMIC)
                ?.takeIf { nowMs - it.timestampMs in -5_000L..VERIFIED_MARK_MAX_AGE_MS }
                ?.let { m -> m.priceUsd.value.toDouble().takeIf { it.isFinite() && it > 0.0 }?.let { Triple(it, m.source, nowMs - m.timestampMs) } }
        } catch (_: Throwable) { null }
        // A spot/locked-pool mark remains useful context, but only a quantity-bound
        // sell estimate may be labelled executable or arm a profit peak.
        val solanaPosition = canon?.let { HeldHotMarkAuthority7419.solanaPricedClass7960(it.assetClass, it.mint) }
            ?: !ts.mint.contains('|')
        val exitQuote = canon?.takeIf { solanaPosition }?.let { HeldExitQuote8189.take8189(ts.mint, it.remainingQtyRaw, it.quantityScale, nowMs) }
            ?.takeIf {
                // A mint-only estimate may help mark repair, never proof of
                // proceeds on an equal-quantity re-entry.
                (it.positionId8521.isNotBlank() || it.lotId9496.isNotBlank()) &&
                    (it.positionId8521.isBlank() || it.positionId8521 == pos.positionId) &&
                    (it.lotId9496.isBlank() || it.lotId9496 == pos.positionId) && it.observedAtMs >= pos.entryTime
            }
        val exitPnl = exitQuote?.proceedsSol?.takeIf { it.isFinite() && it > 0.0 }?.let {
            it - com.lifecyclebot.engine.CostMeter8151.sellLegFixedSol8151() - costSol
        }
        val markUsd = exitQuote?.priceUsd ?: verified?.first ?: ts.ref
        val markSource = if (exitQuote != null) "HELD_QUANTITY_EXIT_ESTIMATE" else verified?.second ?: ts.lastPriceSource
        val markAge = exitQuote?.let { nowMs - it.observedAtMs } ?: verified?.third ?: if (ts.lastPriceUpdate > 0L) nowMs - ts.lastPriceUpdate else -1L

        val verdict = try {
            com.lifecyclebot.engine.OpenPnlSanity.inspect(
                entryPrice = entryUsd, currentPrice = markUsd,
                entrySource = canon?.entryPriceSource ?: pos.entryPriceSource,
                currentSource = basisSource9499(exitQuote, canon?.entryPoolAddress ?: pos.entryPoolAddress, markSource),
                entryPool = canon?.entryPoolAddress ?: pos.entryPoolAddress,
                currentPool = if (exitQuote == null) ts.lastPricePoolAddr else quotePool9499(ts.mint, exitQuote, canon),
                priceBasisRescaled = pos.priceBasisRescaled,
                context = "PositionDisplayTruth8078/${ts.symbol}/${ts.mint.take(8)}",
                emit = false, mint = ts.mint, tokenDecimals = ts.tokenMap.decimals ?: -1,
            )
        } catch (_: Throwable) { null }
        val ok = verdict?.ok == true && costSol > 0.0 && qty > 0.0
        val pct = if (ok) verdict!!.pnlPct else 0.0
        val pnlSol = if (ok) costSol * pct / 100.0 else 0.0
        return View(
            entryUsd = entryUsd, qty = qty, costSol = costSol,
            asOf9495 = nowMs, entryTime9495 = pos.entryTime, lot9495 = pos.positionId, mint9495 = ts.mint,
            heldQuote = exitQuote, runnerEntryFeePct = runnerEntryFeePct(canon, exitQuote),
            markUsd = markUsd, markSource = markSource, markAgeMs = markAge, markVerified = if (solanaPosition) exitPnl != null else verified != null,
            canonicalBasis = canon != null, basisOk = ok, basisReason = verdict?.reason.orEmpty(),
            pnlPct = if (ok && exitPnl != null) exitPnl / costSol * 100.0 else pct,
            pnlSol = if (ok) exitPnl ?: pnlSol else 0.0,
            valueSol = if (ok) costSol + (exitPnl ?: pnlSol) else costSol,
            solanaPosition = solanaPosition, executablePnlPct = exitPnl?.let { it / costSol * 100.0 }, executablePnlSol = exitPnl,
        )
    }

    /** The runtime position drifted from the canonical one: surfaced so the engine basis can be repaired at source. */
    private fun noteDivergence(ts: TokenState, runtimeEntry: Double, canonEntry: Double, runtimeQty: Double, canonQty: Double) {
        val entryOff = runtimeEntry > 0.0 && kotlin.math.abs(runtimeEntry / canonEntry - 1.0) > 0.02
        val qtyOff = runtimeQty > 0.0 && canonQty > 0.0 && kotlin.math.abs(runtimeQty / canonQty - 1.0) > 0.02
        if (!entryOff && !qtyOff) return
        val now = System.currentTimeMillis()
        val last = divergenceLoggedAt[ts.mint] ?: 0L
        if (now - last < 60_000L) return
        divergenceLoggedAt[ts.mint] = now
        if (divergenceLoggedAt.size > 500) divergenceLoggedAt.entries.removeIf { now - it.value > 600_000L }
        try {
            com.lifecyclebot.engine.PipelineHealthCollector.labelInc("DISPLAY_RUNTIME_BASIS_DIVERGES_8078")
            com.lifecyclebot.engine.ForensicLogger.lifecycle(
                "DISPLAY_RUNTIME_BASIS_DIVERGES_8078",
                "mint=${ts.mint.take(10)} sym=${ts.symbol} runtimeEntry=$runtimeEntry canonEntry=$canonEntry runtimeQty=$runtimeQty canonQty=$canonQty",
            )
        } catch (_: Throwable) {}
    }
}
