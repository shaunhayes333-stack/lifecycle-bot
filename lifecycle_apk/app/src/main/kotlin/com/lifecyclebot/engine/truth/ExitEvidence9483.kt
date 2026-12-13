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
        ExitRegret7752.isStopFamily7925(family) -> Kind.LOSS_STOP
        else -> Kind.OTHER
    }

    fun inWindow(now: Long, due: Long, grace: Long) = due > 0L && now >= due && now - due <= grace

    fun fresh(now: Long, stamp: Long, maxAge: Long) = stamp > 0L && now >= stamp && now - stamp <= maxAge

    /** Percentage of total net proceeds attributable to the last sale, expressed as a fraction.
     * An incomplete or ambiguous ledger is unusable. Never assume the terminal sold the whole lot.
     */
    fun finalShare(position: String, mint: String, events: List<EconomicEventSchema6464.Event>): Double? {
        if (position.isBlank() || mint.isBlank()) return null
        var bought = BigInteger.ZERO
        var sold = BigInteger.ZERO
        var proceeds = 0.0
        var terminal: EconomicEventSchema6464.Sell? = null
        var latestPartial = 0L
        var latestBuy = 0L
        val ids = HashSet<String>()
        for (e in events) {
            if (e.positionId != position || !e.mode.equals("live", true)) continue
            if (e.mint != mint || e.idempotencyKey.isBlank() || !ids.add(e.idempotencyKey) || e.atMs <= 0L) return null
            when (e) {
                is EconomicEventSchema6464.Buy -> {
                    if (e.filledQty.signum() <= 0) return null
                    bought += e.filledQty
                    latestBuy = maxOf(latestBuy, e.atMs)
                }
                is EconomicEventSchema6464.Sell -> {
                    if (e.soldQty.signum() <= 0 || !e.netProceedsSol.isFinite() || e.netProceedsSol < 0.0) return null
                    if (e.partial) {
                        if (e.remainingQty.signum() <= 0) return null
                        latestPartial = maxOf(latestPartial, e.atMs)
                    } else {
                        if (terminal != null || e.remainingQty.signum() != 0) return null
                        terminal = e
                    }
                    proceeds += e.netProceedsSol
                    sold += e.soldQty
                }
            }
        }
        val last = terminal ?: return null
        if (last.atMs < maxOf(latestPartial, latestBuy) || bought != sold ||
            proceeds <= 0.0 || !proceeds.isFinite()) return null
        return last.netProceedsSol / proceeds
    }

    /** Counterfactual mark only. Earlier fills stay fixed. Assumes unchanged costs and SOL/USD. */
    fun markedHold(realizedPct: Double, afterPct: Double, finalShare: Double): Double? {
        if (!realizedPct.isFinite() || realizedPct < -100.0 || !afterPct.isFinite() ||
            afterPct <= -100.0 || finalShare !in 0.0..1.0) return null
        return (realizedPct + (100.0 + realizedPct) * finalShare * (afterPct / 100.0)).takeIf { it.isFinite() }
    }
}
