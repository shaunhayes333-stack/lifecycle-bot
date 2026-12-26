package com.lifecyclebot.engine.truth

import java.math.BigInteger

/** Evidence used by the exit learner only. Execution and stop corroboration keep their own classifications. */
internal object ExitEvidence9483 {
    enum class Kind { LOSS_STOP, PROFIT, SAFETY, OTHER }
    fun kind(family: String): Kind = when {
        ExitRegret7752.isCatastrophicFamily7948(family) -> Kind.SAFETY
        family.contains("PROFIT") || family.contains("TRAIL") || family.contains("TAKE") ||
            family.startsWith("TP") || family.contains("PEAK") || family.contains("BANK") ||
            family.contains("GIVEBACK") || family.contains("TARGET") ||
            family.endsWith("GREEN_FLOOR") -> Kind.PROFIT
        family.contains("TIME_STOP") || family.contains("TIME_EXIT") -> Kind.OTHER
        ExitRegret7752.isStopFamily7925(family) -> Kind.LOSS_STOP
        else -> Kind.OTHER
    }

    fun manual(reason: String): Boolean = reason.contains("MANUAL", true) ||
        reason.trimStart().startsWith("OPERATOR_", true) || reason.trimStart().startsWith("USER_", true)

    // ReceiptBooking8418 proves a settlement. It cannot identify who initiated the order.
    fun unknownControl(reason: String): Boolean = reason.trim().let {
        it.isEmpty() || it.equals("UNKNOWN", true) || it.equals("RECOVERED_RECEIPT_8418", true)
    }

    fun eligibleOutcome(reason: String, sol: Double, pct: Double): Boolean =
        !unknownControl(reason) && !manual(reason) && sol.isFinite() && pct.isFinite() &&
            ((sol > 0 && pct > 0) || (sol < 0 && pct < 0) || (sol == 0.0 && pct == 0.0))

    /** V5.0.9648 — the operator's own sale of a position the bot opened, with settled economics: a demonstration, not a bot exit. */
    fun operatorOutcome9648(reason: String, entrySource: String, sol: Double, pct: Double): Boolean =
        manual(reason) && !manual(entrySource) && sol.isFinite() && pct.isFinite() &&
            ((sol > 0 && pct > 0) || (sol < 0 && pct < 0) || (sol == 0.0 && pct == 0.0))

    fun inWindow(now: Long, due: Long, grace: Long) = due > 0L && now >= due && now - due <= grace

    fun fresh(now: Long, stamp: Long, maxAge: Long) = stamp > 0L && now >= stamp && now - stamp <= maxAge

    /** A receipt covers one position. Entry principal excludes entry fees. */
    class Cash9493(val principal: Double, val net: Double, val lastGross: Double, val finalShare: Double, val soldAt: Long)

    // One lamport plus floating-point noise, including near zero. No percentage-based amnesty.
    private fun agrees(a: Double, b: Double) = a.isFinite() && b.isFinite() &&
        kotlin.math.abs(a - b) <= 1e-9 + 1e-13 * maxOf(kotlin.math.abs(a), kotlin.math.abs(b))

    fun matchesReturn9493(principal: Double, net: Double, pct: Double) =
        principal.isFinite() && principal > 0.0 && pct.isFinite() && agrees(net, principal * (pct / 100.0))

    fun finalShare(position: String, mint: String, events: List<EconomicEventSchema6464.Event>): Double? =
        cash9493(position, mint, events)?.finalShare

    /** One ordered pass over actual legs. Check every allocation and fee against its own event. */
    fun cash9493(position: String, mint: String, events: List<EconomicEventSchema6464.Event>,
                 operatorTerminal: Boolean = false, requireConfirmedLegs: Boolean = false): Cash9493? {
        var principal = 0.0
        var unallocated = 0.0
        var entryFees = 0.0
        if (position.isBlank() || mint.isBlank()) return null
        var bought = BigInteger.ZERO
        var sold = BigInteger.ZERO
        var proceeds = 0.0
        var terminal: EconomicEventSchema6464.Sell? = null
        var previous = 0L
        val ids = HashSet<String>()
        val signatures = HashSet<String>()
        val legs = events.filter { it.positionId == position && it.mode.equals("live", true) }.sortedBy { it.atMs }
        for (e in legs) {
            // Tied clocks have no ordering proof. Never spend a later top-up retroactively.
            if (terminal != null || e.atMs <= previous) return null
            previous = e.atMs
            if (e.mint != mint || e.idempotencyKey.isBlank() || !ids.add(e.idempotencyKey) || e.atMs <= 0L) return null
            when (e) {
                is EconomicEventSchema6464.Buy -> {
                    if (e.idempotencyKey.startsWith("buy_live_tx_")) {
                        val sig = e.idempotencyKey.removePrefix("buy_live_tx_")
                        if (sig.isBlank() || sig != sig.trim() || !signatures.add(sig)) return null
                    } else if (requireConfirmedLegs) return null
                    if (e.filledQty.signum() <= 0) return null
                    if (!e.executedCostSol.isFinite() || e.executedCostSol <= 0.0 ||
                        !e.entryFeesSol.isFinite() || e.entryFeesSol < 0.0) return null
                    principal += e.executedCostSol
                    unallocated += e.executedCostSol
                    entryFees += e.entryFeesSol
                    bought += e.filledQty
                }
                is EconomicEventSchema6464.Sell -> {
                    val sig = e.confirmedSignature8422
                    if (sig.isNotEmpty() && (sig != sig.trim() || !signatures.add(sig))) return null
                    // Preserve historical unsigned arithmetic for finalShare. Do not train on it.
                    if (requireConfirmedLegs && sig.isBlank()) return null
                    if ((requireConfirmedLegs || e.exitReason8422.isNotBlank()) && unknownControl(e.exitReason8422)) return null
                    if (e.soldQty.signum() <= 0 || !e.netProceedsSol.isFinite() || e.netProceedsSol < 0.0) return null
                    // Manual partials mix owners. Only the operator book may price a manual terminal.
                    if (manual(e.exitReason8422) != (operatorTerminal && !e.partial)) return null
                    if (operatorTerminal && !e.partial && e.confirmedSignature8422.isBlank()) return null
                    if (bought - sold - e.soldQty != e.remainingQty) return null
                    if (sold >= bought || e.soldQty > bought - sold || e.basisDerived8418 ||
                        !e.grossProceedsSol.isFinite() || e.grossProceedsSol < 0.0 ||
                        !e.exitFeesSol.isFinite() || e.exitFeesSol < 0.0 ||
                        !e.performanceFeeSol8391.isFinite() || e.performanceFeeSol8391 < 0.0 ||
                        e.performanceFeeSol8391 > e.exitFeesSol + 1e-9 ||
                        !agrees(e.grossProceedsSol - e.exitFeesSol, e.netProceedsSol)) return null
                    val allocated = unallocated * (e.soldQty.toDouble() / (bought - sold).toDouble())
                    if (e.allocatedCostBasisSol <= 0.0 || !agrees(allocated, e.allocatedCostBasisSol)) return null
                    unallocated -= e.allocatedCostBasisSol
                    if (!agrees(unallocated, e.remainingCostBasisSol)) return null
                    if (e.partial) {
                        if (e.remainingQty.signum() <= 0) return null
                    } else {
                        if (e.remainingQty.signum() != 0) return null
                        terminal = e
                    }
                    proceeds += e.netProceedsSol
                    sold += e.soldQty
                }
            }
        }
        val last = terminal ?: return null
        if (bought != sold ||
            proceeds <= 0.0 || !proceeds.isFinite()) return null
        val net = proceeds - principal - entryFees
        if (!net.isFinite() || !agrees(unallocated, 0.0)) return null
        return Cash9493(principal, net, last.grossProceedsSol, last.netProceedsSol / proceeds, last.atMs)
    }

    /** Hold only the final quantity. Fixed fees and SOL/USD. No claim of a tradable quote. */
    fun markedHold9493(cash: Cash9493, realizedSol: Double, realizedPct: Double, afterPct: Double, closedMs: Long): Double? {
        if (cash.soldAt > closedMs || !agrees(cash.net, realizedSol) ||
            !matchesReturn9493(cash.principal, realizedSol, realizedPct) || realizedPct < -100.0 ||
            !afterPct.isFinite() || afterPct <= -100.0) return null
        return (realizedPct + cash.lastGross / cash.principal * afterPct).takeIf { it.isFinite() }
    }
}
