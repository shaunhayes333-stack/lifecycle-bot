package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import com.lifecyclebot.engine.truth.HeldExitQuote8189
import com.lifecyclebot.engine.truth.HeldHotMarkAuthority7419 as Marks
import java.math.BigInteger

/**
 * Evidence at the discretionary quarter-sale door. Mark proceeds are the actual input
 * to the existing cost gate. A corresponding reserve estimate is diagnostic only; a
 * full-lot Jupiter answer cannot be scaled into a quarter-sale quote.
 */
internal object RunnerBankRefusals {
    private val recent = ExitAudit9497.Events(16)

    fun record(ts: TokenState, reason: String, fraction: Double, markSol: Double,
               modelBasis: Double, fixed: Double? = null, exitPct: Double? = null) {
        if (fraction != RunnerBank9499.FRACTION || !RunnerBank9499.bank(reason)) return
        val pos = ts.position
        val now = System.currentTimeMillis()
        val p = Positions.getPosition(pos.positionId) ?: return
        if (p.mint != ts.mint || !p.mode.equals("live", true) || p.lifecycle != Positions.Lifecycle.OPEN ||
            p.remainingQtyRaw != p.originalQtyRaw || p.soldCostBasisSol != 0.0 || p.remainingQtyRaw < BigInteger.valueOf(4) ||
            p.quantityScale !in 0..18 || pos.isPaperPosition || pos !== ts.position) return
        val raw = p.remainingQtyRaw.shiftRight(2)
        val basis = ProfitExitTruth8163.sliceCost(p.entryCostSol, p.remainingQtyRaw, raw)
        val held = HeldExitQuote8189.last8189(ts.mint)?.takeIf { PositionProof8189.freshForFloor(p, it, now) }
        val estimate = held?.takeIf { it.source == "VENUE_RESERVE_POOL" || it.source == "VENUE_RESERVE_CURVE" }?.let { witness ->
            Marks.venueReserveSellEstimate(p.mint, raw, p.quantityScale, WalletManager.lastKnownSolPrice, now,
                countMiss = false, refreshOnMiss = false)?.takeIf { q ->
                q.source == witness.source && q.observedAtMs == witness.observedAtMs &&
                    q.reservePool9499 == witness.reservePool9499 && q.proceedsSol.isFinite() && q.proceedsSol > 0.0
            }
        }
        if (ts.position !== pos || Positions.getPosition(p.positionId) != p) return
        recent.add("mint=${p.mint} pid=${p.positionId} opened=${p.openedAtMs} lane=${p.lane} reason=$reason at=$now " +
            "remainingRaw=${p.remainingQtyRaw} sliceRaw=$raw scale=${p.quantityScale} basisSol=$basis " +
            "gate=${if (fixed != null) "FIXED_SHARE" else "MODELED_NET"} markSol=$markSol modelBasis=$modelBasis " +
            "fixedSol=$fixed exitPct=$exitPct heldSource=${held?.source} observedAt=${held?.observedAtMs} " +
            "pool=${estimate?.reservePool9499} quarterEstimateSol=${estimate?.proceedsSol} routeQuote=UNOBSERVED")
    }

    fun report() = recent.report()
}
