package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import kotlin.math.abs
import kotlin.math.max

/**
 * V5.0.4066 — canonical trainable-PnL contract.
 *
 * Accounting/journal storage may retain very loose historical runner bounds, but
 * adaptive learning must never train from fabricated percentage math. This helper
 * is deliberately soft at runtime: it does not block execution or journal writes;
 * it only decides whether an outcome is safe for learning/hive/expectancy views.
 *
 * V5.0.4066 — REAL WINS TRAIN AT REAL VALUES.
 * Previous MAX_TRAINABLE_PNL_PCT = 5_000.0 hard-rejected real moonshot outcomes
 * like +207,248% as "fabricated." That silently discarded the exact compounding
 * wins the bot is built to capture — they never trained TokenWinMemory,
 * StrategyTelemetry, PatternClassifier, CanonicalOutcomeBus, or WR/expectancy.
 *
 * Fix: raise MAX_TRAINABLE_PNL_PCT to 100_000.0 (same order as the accounting
 * validity gate). NO CLAMP. A real +207,248% live win trains at +207,248%.
 * The fabrication guard is the SOL-basis mismatch check below: if pnlPct doesn't
 * match (pnlSol / sol) * 100 within tolerance, it's rejected as fabricated.
 * Real on-chain live sells have real pnlSol and real sol, so they pass. Fake rows
 * (USDC → +8722 SOL) don't, because the math doesn't reconcile.
 *
 * The accounting validity gate in TradeHistoryStore and the SOL notional cap
 * (5,000 SOL proceeds) are unchanged — those catch fabricated rows at storage.
 */
object LearningPnlSanitizer {
    const val MIN_TRAINABLE_PNL_PCT = -100.0001
    // V5.0.4066: raised from 5_000 to 100_000. Real meme runners can hit 200k%+.
    // The SOL-basis mismatch check is the fabrication guard, not this ceiling.
    const val MAX_TRAINABLE_PNL_PCT = 100_000.0
    private const val ABS_PCT_MISMATCH_TOLERANCE = 50.0
    private const val REL_PCT_MISMATCH_TOLERANCE = 0.35

    data class Verdict(
        val ok: Boolean,
        val pnlPct: Double = 0.0,
        val reason: String = "",
    )

    fun inspectPct(pnlPct: Double, context: String = "", sol: Double? = null, pnlSol: Double? = null, emit: Boolean = true): Verdict {
        if (!pnlPct.isFinite()) return reject("PNL_PCT_NOT_FINITE", pnlPct, context, emit = emit)
        if (pnlPct < MIN_TRAINABLE_PNL_PCT) return reject("PNL_PCT_BELOW_TOTAL_LOSS", pnlPct, context, emit = emit)
        if (pnlPct > MAX_TRAINABLE_PNL_PCT) return reject("PNL_PCT_ABOVE_TRAINABLE_MAX", pnlPct, context, emit = emit)
        val s = sol?.takeIf { it.isFinite() && it > 0.0 }
        val p = pnlSol?.takeIf { it.isFinite() }
        if (s != null && p != null) {
            val implied = (p / s) * 100.0
            val tolerance = max(ABS_PCT_MISMATCH_TOLERANCE, abs(pnlPct) * REL_PCT_MISMATCH_TOLERANCE)
            if (abs(implied - pnlPct) > tolerance) {
                // Silent validators need the verdict, not discarded diagnostic formatting.
                val extra9304 = if (emit) "implied=${"%.2f".format(implied)} tol=${"%.2f".format(tolerance)}" else ""
                return reject("PNL_PCT_SOL_BASIS_MISMATCH", pnlPct, context, extra9304, emit = emit)
            }
        }
        return Verdict(true, pnlPct)
    }

    // V5.0.8041 — owner: "all trades are blockchain verifiable so nothing should be excluded from the live journal".
    // A LIVE row with chain proof (a confirmed / finalized / reconciled / balance-confirmed proof state, or — on rows
    // written before proof states — a transaction signature) is an on-chain fact: no % ceiling, no %-vs-SOL basis
    // check and no clamp excludes or reshapes it. Live partial sells (the moonbag set-aside, milestones) failed the
    // basis check because a slice's SOL is measured against the whole position's cost. Only a non-number cannot be
    // shown. A LIVE_BROADCAST row (sent, not yet confirmed) is still pending, not proven.
    private val CHAIN_PROOF_STATES_8041 = setOf("LIVE_FINALIZED", "LIVE_RECONCILED", "LIVE_BALANCE_CONFIRMED", "LIVE_SIG_CONFIRMED")
    private val SOLANA_SIG_8041 = Regex("^[1-9A-HJ-NP-Za-km-z]{64,90}$")
    private val chainProvenPassed8041 = java.util.concurrent.atomic.AtomicLong(0)

    /** Pure: is [t] a LIVE row the chain proves (proof state, or a signature on a pre-proof-state row)? */
    fun liveChainProven8041(mode: String, proofState: String, sig: String): Boolean {
        if (!mode.trim().equals("live", ignoreCase = true)) return false
        val ps = proofState.trim().uppercase()
        if (ps in CHAIN_PROOF_STATES_8041) return true
        if (ps == "LIVE_BROADCAST" || ps == "PAPER_SIMULATED") return false
        return SOLANA_SIG_8041.matches(sig.trim())
    }

    fun liveChainProven8041(t: Trade): Boolean = liveChainProven8041(t.mode, t.proofState, t.sig)

    fun chainProvenPassed8041(): Long = chainProvenPassed8041.get()

    /** V5.0.8929 — the reason a journal row rebuilt from the ledger's sale receipts carries. */
    internal const val REBUILT_REASON_8929 = "JOURNAL_REBUILT_FROM_RECEIPT_7360"

    fun inspectTrade(t: Trade, context: String = "trade", emit: Boolean = true): Verdict =
        inspectTrade8167(t, context, emit, requireTrainableLabel = true)

    /** Accounting retains economically valid partials even when their label is unsuitable for training.
     * All entry-basis, finite-value and return-math checks still apply; learning uses inspectTrade unchanged.
     */
    fun inspectAccountingTrade8167(t: Trade, context: String = "accounting", emit: Boolean = true): Verdict =
        inspectTrade8167(t, context, emit, requireTrainableLabel = false)

    private fun inspectTrade8167(t: Trade, context: String, emit: Boolean, requireTrainableLabel: Boolean): Verdict {
        val side = t.side.uppercase()
        if (side != "SELL" && side != "PARTIAL_SELL") return Verdict(true, t.pnlPct)
        // V5.0.8929 — a receipt rebuild (JournalEconomicReplay6619) is a journal repair carrying no exit price, and before 8929
        // it could set a sale's proceeds against the wrong lot's basis: cash keeps it, no record or learner grades it.
        if (requireTrainableLabel && t.reason == REBUILT_REASON_8929) return reject("RECEIPT_REBUILD_NOT_EVIDENCE_8929", t.pnlPct, context, emit = emit)
        if (requireTrainableLabel && com.lifecyclebot.engine.truth.AccountingCorrection9865.isCorrection(t))
            return reject(com.lifecyclebot.engine.truth.AccountingCorrection9865.EXCLUDED, t.pnlPct, context, emit = emit)
        if (t.entryCostSol <= 0.0 || !t.entryCostSol.isFinite()) return reject("MISSING_ENTRY_COST_BASIS", t.pnlPct, context, emit = emit)
        if (t.entryPriceSnapshot <= 0.0 || !t.entryPriceSnapshot.isFinite()) return reject("MISSING_ENTRY_PRICE_BASIS", t.pnlPct, context, emit = emit)
        // V5.0.8042 — the chain exemption skips the % checks only; a missing entry basis is not a % rule.
        if (liveChainProven8041(t) && t.pnlPct.isFinite()) { chainProvenPassed8041.incrementAndGet(); return Verdict(true, t.pnlPct) }
        // V5.0.9304 — this pure label read only governs trainable partials.
        // Accounting and terminal reads previously allocated and discarded it.
        if (requireTrainableLabel && side == "PARTIAL_SELL") {
            val labelVerdict = try { CloseOutcomeLabelSanitizer.inspect(t) } catch (_: Throwable) { null }
            if (labelVerdict?.dirty == true) {
                return reject(labelVerdict.dirtyReason.ifBlank { "DIRTY_PARTIAL_LABEL" }, t.pnlPct, context, emit = emit)
            }
        }
        val realizedSol = t.netPnlSol.takeIf { it != 0.0 } ?: t.pnlSol
        // V5.0.6523 §WR_CRASH_REPAIR — SOL-basis mismatch must compare
        // realized PnL against the COST BASIS, not the gross proceeds.
        //
        // Operator report Feb 2026: WR crashed 75% → 4% while paper
        // unrealized runners sat at +5000%..+10000%. Root cause: this
        // sanitizer's mismatch check used `t.sol` — which was correct
        // pre-V5.9.1018c (when t.sol carried cost basis) but is now
        // gross proceeds after V5.9.1018c ("this was `sol = pos.costSol`,
        // …every other SELL constructor uses GROSS PROCEEDS. …the
        // journal SELL row's `sol` field"). With sol=proceeds, the
        // formula (pnlSol/sol)*100 collapses to percent-of-proceeds while
        // pnlPct is percent-of-cost. Any big winner ends up with a
        // 400%+ implied/pnlPct delta and is quarantined by
        // PNL_PCT_SOL_BASIS_MISMATCH → isValidAccountingTrade returns
        // false → the trade never enters WR stats. Small losses pass the
        // check → WR crashes to a phantom 4%.
        //
        // Fix: use `entryCostSol` (immutable cost basis on the row) as
        // the divisor. That restores the pre-V5.9.1018c semantic —
        // (realizedSol / entryCostSol) * 100 must equal pnlPct.
        return inspectPct(
            pnlPct = t.pnlPct,
            context = if (emit) "$context/${side}/${t.tradingMode}/${t.reason.take(32)}" else context,
            sol = t.entryCostSol,
            pnlSol = realizedSol,
            emit = emit,
        )
    }

    fun isTrainablePct(pnlPct: Double): Boolean = inspectPct(pnlPct, emit = false).ok
    fun isTrainableTrade(t: Trade): Boolean = inspectTrade(t, emit = false).ok

    fun emitReject(reason: String, context: String, pnlPct: Double) {
        try { PipelineHealthCollector.labelInc("LEARNING_PNL_QUARANTINED") } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("LEARNING_PNL_QUARANTINED_$reason") } catch (_: Throwable) {}
        try { ForensicLogger.lifecycle("LEARNING_PNL_QUARANTINED", "reason=$reason context=${context.take(96)} pnlPct=${"%.2f".format(pnlPct)}") } catch (_: Throwable) {}
    }

    fun emitReject(v: Verdict, context: String) {
        if (!v.ok) emitReject(v.reason, context, v.pnlPct)
    }

    private fun reject(reason: String, pnlPct: Double, context: String, extra: String = "", emit: Boolean = true): Verdict {
        if (emit) emitReject(reason, context, pnlPct)
        if (emit && extra.isNotBlank()) {
            try { ErrorLogger.warn("LearningPnlSanitizer", "Rejected trainable pnl reason=$reason context=${context.take(96)} pnlPct=$pnlPct $extra") } catch (_: Throwable) {}
        }
        return Verdict(false, pnlPct, reason)
    }
}
