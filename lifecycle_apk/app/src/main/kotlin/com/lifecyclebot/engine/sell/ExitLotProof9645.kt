package com.lifecyclebot.engine.sell

import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Authority
import java.math.BigInteger

/** One immutable lot witness through reservation, receipt verification and finalization. */
internal object ExitLotProof9645 {
    fun sameLiveLot(mint: String, runtimeId: String, runtimeEntryMs: Long,
                    candidate: Authority.Position): Boolean =
        mint.isNotBlank() && candidate.mint == mint && candidate.mode.equals("live", true) &&
            candidate.positionId.isNotBlank() && candidate.remainingQtyRaw.signum() > 0 &&
            if (runtimeId.isNotBlank()) candidate.positionId == runtimeId
            else runtimeEntryMs > 0L && candidate.openedAtMs == runtimeEntryMs

    /** V5.0.9729 — does the canonical book still hold tokens of [lot] now (its latest row, not the witness)? */
    fun lotHeld9729(lot: Authority.Position): Boolean = held9729(try { Authority.getPosition(lot.positionId) } catch (_: Throwable) { lot })

    /** Pure: an open or partly closed live row with tokens left. */
    internal fun held9729(row: Authority.Position?): Boolean = row != null && row.mode.equals("live", true) && row.remainingQtyRaw.signum() > 0 &&
        row.lifecycle in setOf(Authority.Lifecycle.OPEN, Authority.Lifecycle.PARTIALLY_CLOSED)

    /** A later wallet snapshot cannot increase the token quantity consumed by an older transaction. */
    fun matchesDelta(remaining: BigInteger, sold: BigInteger, postOwned: BigInteger, txConsumed: BigInteger): Boolean =
        remaining.signum() > 0 && sold.signum() > 0 && postOwned.signum() >= 0 &&
            sold == txConsumed && sold + postOwned == remaining

    fun current(expected: Authority.Position, mint: String, raw: BigInteger, decimals: Int,
                actual: Authority.Position?): Boolean =
        actual != null && sameLiveLot(mint, expected.positionId, expected.openedAtMs, actual) &&
            expected.positionId.isNotBlank() && expected.mint == mint && expected.mode.equals("live", true) &&
            expected.openedAtMs > 0L && expected.openedAtMs == actual.openedAtMs &&
            expected.originalQtyRaw == actual.originalQtyRaw && expected.remainingQtyRaw == raw &&
            raw == actual.remainingQtyRaw && actual.quantityScale == decimals && expected.quantityScale == decimals &&
            expected.entryCostSol == actual.entryCostSol && expected.soldCostBasisSol == actual.soldCostBasisSol &&
            expected.lifecycle == actual.lifecycle
}
