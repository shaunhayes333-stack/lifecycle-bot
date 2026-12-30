package com.lifecyclebot.engine

import com.lifecyclebot.data.Trade
import com.lifecyclebot.engine.truth.RunCapture9513

/**
 * V5.0.4024 — close-outcome label sanitizer.
 *
 * Journal/accounting must preserve realized PnL, but close labels must not teach
 * the learning stack the opposite of what happened. A row like
 * MOONSHOT_TAKE_PROFIT at -95% is a LOSS, not a profitable exit. A row like
 * partial_15pct at -93% is a failed/invalid partial, not profit distribution.
 *
 * This object corrects derived return percentages and reason labels. It never changes realized SOL, side,
 * proof state, or mode/lane attribution.
 */
object CloseOutcomeLabelSanitizer {
    const val VERSION = "V5.0.4024_CLOSE_OUTCOME_LABEL_SANITIZER"
    const val PARTIAL_PROFIT_FLOOR_PCT = 8.0

    data class LabelVerdict(
        val dirty: Boolean,
        val canonicalReason: String,
        val dirtyReason: String = "",
    )

    fun canonicalize(t: Trade, emit: Boolean = true): Trade {
        val side = t.side.uppercase()
        val pct = if (side == "SELL" || side == "PARTIAL_SELL")
            RealizedReturn8163.percent(t.pnlSol, t.soldCostBasisSol, t.entryCostSol, t.pnlPct) else null
        val row = if (pct != null && pct != t.pnlPct) t.copy(pnlPct = pct) else t
        // V5.0.9304 — labels no longer rewrite the trigger below. A silent
        // canonical read needs the corrected return, not a discarded label verdict.
        if (!emit) return row
        verifiedGreenFloorNetPct9562(row)?.let { net ->
            val bucket = if (net < -0.5) "LOSS" else if (net > 0.5) "WIN" else "SCRATCH"
            try { PipelineHealthCollector.labelInc("SIGNED_GREEN_FLOOR_REALIZED_9562_$bucket") } catch (_: Throwable) {}
        }
        val v = inspect(row)
        if (!v.dirty || v.canonicalReason == row.reason) return row
        if (emit) emitRewrite(row, v)
        // The exit reason stays the trigger that fired (owner: "exit reasons must match the trigger"). The outcome label used
        // to replace it (pipeline report: CLOSE_OUTCOME_LABEL_REWRITTEN=28); learners already exclude the row through
        // [inspect] / [isDirtyForTraining], so the rewrite only hid which trigger sold at the wrong side of the entry.
        return row
    }

    private const val EXACT_GREEN_FLOOR_9562 = "COINEXIT_9452_PROFIT_LOCK_GREEN_FLOOR_8363_9499_"

    /**
     * Green is the armed floor, not the realized payout. Only a complete signed terminal
     * witness may turn an apparent label conflict into a measured protective outcome.
     * Trigger order binds the same lot but elapsed time is not a sell veto or a freshness proof.
     */
    internal fun verifiedGreenFloorNetPct9562(t: Trade): Double? {
        if (t.mint.isBlank() || !t.reason.startsWith(EXACT_GREEN_FLOOR_9562) ||
            !LiveTerminalJournal9325.hasAppliedTerminalWitness(t) ||
            t.economicEventId != "CHAIN_SELL_8422|${t.mint}|${t.sig}" ||
            t.entryTsMs <= 0L || !t.entryPriceSnapshot.isFinite() || t.entryPriceSnapshot <= 0.0) return null
        // A red trigger describes the observed mark. The signed receipt still determines the return.
        val proof = t.reason.substring(EXACT_GREEN_FLOOR_9562.length).removeSuffix(RunCapture9513.RED_9513)
        val split = proof.indexOf('_')
        if (split <= 0) return null
        val trigger = proof.substring(0, split).toLongOrNull() ?: return null
        val epoch = proof.substring(split + 1).toLongOrNull() ?: return null
        if (epoch <= 0L || trigger !in t.entryTsMs..t.ts || !t.grossProceedsSol.isFinite() ||
            t.grossProceedsSol < 0.0 || !t.feeSol.isFinite() || t.feeSol < 0.0 ||
            !t.netPnlSol.isFinite()) return null
        val netFromReceipt = t.grossProceedsSol - t.soldCostBasisSol - t.feeSol
        if (kotlin.math.abs(netFromReceipt - t.netPnlSol) > 1e-9) return null
        return (t.netPnlSol / t.soldCostBasisSol * 100.0).takeIf { it.isFinite() }
    }

    fun inspect(t: Trade): LabelVerdict {
        val side = t.side.uppercase()
        if (side != "SELL" && side != "PARTIAL_SELL") return LabelVerdict(false, t.reason)
        val reason = t.reason.ifBlank { side }
        val r = reason.uppercase()
        val pnl = t.pnlPct
        if (!pnl.isFinite()) return LabelVerdict(true, "DIRTY_CLOSE_PNL_NOT_FINITE", "PNL_NOT_FINITE")

        // V5.0.7346 — the trailing Regex("PARTIAL_\\d+PCT") was compiled per row and
        // could never be true when reached: any match contains "PARTIAL", which
        // the preceding test already caught. Removing it changes no verdict.
        val isPartial = side == "PARTIAL_SELL" || r.contains("PARTIAL")
        val looksProfit = r.contains("TAKE_PROFIT") || r.contains("PROFIT_LOCK") ||
            r.contains("CAPITAL_RECOVERY") || r.contains("SWEEP_TAKE_PROFIT") ||
            r == "TP" || r.endsWith("_TP")
        val looksRisk = r.contains("STOP_LOSS") || r.contains("STRICT_SL") || r.contains("HARD_FLOOR") ||
            r.contains("CATASTROPHE") || r.contains("CATASTROPHIC") || r.contains("RUG") ||
            r.contains("CRASH") || r.contains("DRAIN") || r.contains("PANIC")

        if (isPartial && pnl < PARTIAL_PROFIT_FLOOR_PCT) {
            val bucket = when {
                pnl <= -2.0 -> "LOSS"
                pnl >= 0.5 -> "LOW_PROFIT"
                else -> "SCRATCH"
            }
            return LabelVerdict(true, "PARTIAL_BELOW_PROFIT_FLOOR_$bucket", "PARTIAL_BELOW_PROFIT_FLOOR")
        }

        if (r.startsWith(EXACT_GREEN_FLOOR_9562)) {
            return if (!isPartial && verifiedGreenFloorNetPct9562(t) != null) LabelVerdict(false, reason)
                else LabelVerdict(true, "UNVERIFIED_GREEN_FLOOR_OUTCOME_9562", "GREEN_FLOOR_SIGNED_WITNESS_MISSING_9562")
        }

        if (looksProfit && pnl <= -2.0) {
            return LabelVerdict(true, "REALIZED_LOSS_AFTER_PROFIT_SIGNAL", "PROFIT_LABEL_NEGATIVE_PNL")
        }
        if (looksProfit && pnl < 0.5) {
            return LabelVerdict(true, "REALIZED_SCRATCH_AFTER_PROFIT_SIGNAL", "PROFIT_LABEL_NOT_WIN")
        }

        if (looksRisk && pnl >= 0.5) {
            return LabelVerdict(true, "REALIZED_WIN_AFTER_RISK_EXIT_SIGNAL", "RISK_LABEL_POSITIVE_PNL")
        }
        if (looksRisk && pnl > -2.0) {
            return LabelVerdict(true, "REALIZED_SCRATCH_AFTER_RISK_EXIT_SIGNAL", "RISK_LABEL_SCRATCH_PNL")
        }

        return LabelVerdict(false, reason)
    }

    fun isDirtyForTraining(t: Trade): Boolean = inspect(t).dirty

    private fun emitRewrite(t: Trade, v: LabelVerdict) {
        try { PipelineHealthCollector.labelInc("TRAINING_ROW_EXCLUDED_REASON_${v.dirtyReason}") } catch (_: Throwable) {}
        try { PipelineHealthCollector.labelInc("CLOSE_OUTCOME_TRIGGER_MISMATCH_KEPT") } catch (_: Throwable) {}
        try {
            ForensicLogger.lifecycle(
                "CLOSE_OUTCOME_TRIGGER_MISMATCH_KEPT",
                "version=$VERSION mint=${t.mint.take(10)} side=${t.side} mode=${t.mode} lane=${t.tradingMode} pnl=${"%.2f".format(t.pnlPct)} trigger=${t.reason.take(64)} outcome=${v.canonicalReason} dirty=${v.dirtyReason} proof=${t.proofState}",
            )
        } catch (_: Throwable) {}
    }
}
