package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464 as Bus
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import java.math.BigDecimal
import java.math.RoundingMode

/** Retained terminal cash for diagnostics only. Never enters sizing, quotas or the lane's daily stop. */
internal object BlueChipRealizedCashA17 {
    private const val MAX_OWNED_TERMINALS = 1_024
    private fun owns(lane: String) = CanonicalLaneIdentity6506.sameLane(lane, "BLUECHIP")
    private fun lamports(value: Double): Long? = if (!value.isFinite()) null else runCatching {
        BigDecimal.valueOf(value).movePointRight(9).setScale(0, RoundingMode.HALF_EVEN).longValueExact()
    }.getOrNull()

    data class Cash(val matched: Int = 0, val unresolved: Int = 0, val netLamports: Long? = null,
                    val wins: Int = 0, val losses: Int = 0, val scratches: Int = 0,
                    val status: String = "NO_MATCHED_TERMINAL") {
        fun line() = "matched=$matched unresolved=$unresolved netSol=" +
            (netLamports?.let { BigDecimal.valueOf(it, 9).toPlainString() } ?: "UNAVAILABLE") +
            " cashW/L/S=$wins/$losses/$scratches status=$status"
    }

    fun summarize(mode: String, from: Long, now: Long, rows: Iterable<Bus.Envelope>,
                  readPosition: (String) -> Positions.Position?): Cash {
        if (mode !in setOf("live", "paper") || from <= 0L || now < from) return Cash(status = "INVALID_SCOPE")
        var sum = 0L
        var unknown = 0
        var wins = 0
        var losses = 0
        var scratches = 0
        val seen = HashSet<String>()
        var rowsInScope = 0
        for (e in rows) {
            if (!e.mode.equals(mode, true) || !e.terminal || !owns(e.lane) || e.atMs !in from..now) continue
            if (++rowsInScope > MAX_OWNED_TERMINALS) return Cash(status = "COVERAGE_LIMIT")
            if (e.positionId.isBlank()) { unknown++; continue }
            if (!seen.add(e.positionId)) return Cash(status = "DUPLICATE_LOT_SCOPE")
            val proven = if (mode == "live") CanonicalTradeFinalizedBus6450.chainFinalized8419(e.proofState)
                         else e.proofState == "PAPER_SIMULATED"
            if (!proven || e.economicEventId.isBlank() || e.mint.isBlank() ||
                e.assetClassTag != AssetClass.SOLANA_TOKEN.tag ||
                e.learningEligibilityReason.startsWith("ECONOMICS_QUARANTINED") ||
                e.learningEligibilityReason.startsWith("INFERRED_BASIS")) {
                unknown++; continue
            }
            val position = readPosition(e.positionId)?.takeIf {
                it.positionId == e.positionId && it.mode.equals(mode, true) && owns(it.lane) &&
                    it.mint == e.mint && it.assetClass == AssetClass.SOLANA_TOKEN &&
                    it.quarantineReason.isBlank() && it.openedAtMs in 1L..e.atMs
            }
            val settled = position?.let { runCatching { WholePositionEconomics7835.from(it) }.getOrNull() }
            val amount = settled?.let { lamports(it.netSol) }
            // A recently sold slice or a last-price projection may not impersonate after-cost whole-lot cash.
            if (amount == null || amount != lamports(e.realizedPnlSol)) { unknown++; continue }
            sum = try { Math.addExact(sum, amount) } catch (_: ArithmeticException) { return Cash(status = "AMOUNT_OVERFLOW") }
            if (amount > 0L) wins++ else if (amount < 0L) losses++ else scratches++
        }
        val matched = wins + losses + scratches
        return Cash(matched, unknown, sum.takeIf { matched > 0 }, wins, losses, scratches,
            if (matched == 0) "NO_MATCHED_TERMINAL" else "MATCHED_RETAINED_ONLY")
    }

    /** Called only in the pipeline diagnostic dump, never by a trading or redraw path. */
    fun report(now: Long = System.currentTimeMillis()): String {
        val from = EconomicScorecard9037.utcDayStartMs9037(now)
        val live = summarize("live", from, now, Bus.reportTerminalCensus9330("live", from), Positions::getPosition)
        val paper = summarize("paper", from, now, Bus.reportTerminalCensus9330("paper", from), Positions::getPosition)
        return "BLUECHIP exact whole-lot cash UTC retained-only live{${live.line()}} paper_simulated{${paper.line()}}"
    }
}
