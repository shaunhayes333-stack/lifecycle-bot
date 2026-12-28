package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap

/** R250's one-quarter climb bank for the actual PAPER canonical ledger too.
 * A price mark can OFFER a quarter; only the exact slice's route quote and recorded fees can authorize it.
 * The remaining runner still owns its existing rungs/trail. No partial result is inferred from a request. */
internal object PaperRunnerBank9864 {
    const val PREFIX = "COINEXIT_9452_PAPER_RUNNER_BANK_TAKE_PROFIT_9864_"
    private const val ARM = RunnerBank9499.ARM
    private const val FRACTION = RunnerBank9499.FRACTION
    private const val MAX_PENDING = 500
    private const val RETRY_MS = 5_000L
    private const val QUOTE_AGE_MS = 5_000L

    private data class Offer(val mark: Long, val at: Long, val opened: Long, val raw: BigInteger)
    private val offers = ConcurrentHashMap<String, Offer>()

    fun bank(reason: String): Boolean = reason.startsWith(PREFIX)

    private fun untouched(ts: TokenState): Positions.Position? {
        val lot = ts.position
        if (!lot.isOpen || !lot.isPaperPosition || lot.pendingVerify || lot.positionId.isBlank() ||
            lot.partialSoldPct != 0.0 || lot.capitalRecovered || lot.profitLocked) return null
        val row = Positions.getPosition(lot.positionId) ?: return null
        return row.takeIf { it.mode == "paper" && it.mint == ts.mint && it.positionId == lot.positionId &&
            it.lifecycle == Positions.Lifecycle.OPEN && it.quarantineReason.isBlank() &&
            it.soldCostBasisSol == 0.0 && it.remainingQtyRaw == it.originalQtyRaw &&
            it.remainingQtyRaw >= BigInteger.valueOf(4) && ts.position === lot }
    }

    private fun offerReason(o: Offer) = PREFIX + o.mark + "_" + o.opened

    /** A stale, paper-unquoted or unconfirmed position cannot consume the bank. */
    fun offer(ts: TokenState, px: Double?, now: Long, sell: (TokenState, Double, String) -> Unit) {
        val lot = ts.position
        if (!lot.isPaperPosition || !RunnerGrab7967.currentAcceptedMark9863(ts, px, ts.lastPriceUpdate, now) ||
            px == null || !lot.entryPrice.isFinite() || lot.entryPrice <= 0.0 ||
            (px / lot.entryPrice - 1.0) * 100.0 < ARM) return
        if (!RunnerDoctrine8584.rides8584(RunnerDoctrine8584.entryLane8630(ts))) return
        val row = untouched(ts) ?: return
        if (offers.size >= MAX_PENDING && !offers.containsKey(lot.positionId))
            offers.entries.removeIf { now - it.value.at > 60_000L }
        if (offers.size >= MAX_PENDING && !offers.containsKey(lot.positionId)) return
        val offer = Offer(ts.lastPriceUpdate, now, lot.entryTime, row.remainingQtyRaw)
        var accepted = false
        offers.compute(lot.positionId) { _, prior ->
            if (prior != null && (prior.mark >= offer.mark || now - prior.at < RETRY_MS)) prior
            else { accepted = true; offer }
        }
        if (accepted && ts.position === lot) sell(ts, FRACTION, offerReason(offer))
    }

    fun valid(ts: TokenState, reason: String, fraction: Double, now: Long = System.currentTimeMillis()): Boolean {
        if (!bank(reason) || fraction != FRACTION) return false
        val lot = ts.position
        val row = untouched(ts) ?: return false
        val o = offers[lot.positionId] ?: return false
        return reason == offerReason(o) && o.opened == lot.entryTime && o.raw == row.remainingQtyRaw &&
            now - o.at in 0L..15_000L
    }

    /** Pure: use actual quoted slice proceeds, exit fee and the slice's share of already paid entry fees.
     * This is net SOL on allocated actual cash, NOT the mark's USD percentage. */
    internal fun netMeetsArm9864(proceeds: Double, basis: Double, entryFeeShare: Double, exitFee: Double): Boolean {
        if (!(proceeds.isFinite() && proceeds > 0.0 && basis.isFinite() && basis > 0.0 &&
            entryFeeShare.isFinite() && entryFeeShare >= 0.0 && exitFee.isFinite() && exitFee >= 0.0)) return false
        val cashIn = basis + entryFeeShare
        return proceeds - exitFee >= cashIn * (1.0 + ARM / 100.0)
    }

    /** The exact quote was sized against this still-untouched lot and cannot use the paper model as a fill.
     * Canonical reducer independently checks expectedPreRaw at the atomic commit boundary. */
    fun validateQuote(ts: TokenState, reason: String, fraction: Double, preRaw: BigInteger, soldRaw: BigInteger,
                      basis: Double, proceeds: Double, exitFee: Double, quotedAt: Long,
                      now: Long = System.currentTimeMillis()): Boolean {
        if (!valid(ts, reason, fraction, now) || quotedAt <= 0L || now - quotedAt !in 0L..QUOTE_AGE_MS) return false
        val row = untouched(ts) ?: return false
        if (row.remainingQtyRaw != preRaw || soldRaw.signum() <= 0 || soldRaw >= preRaw) return false
        val expectedRaw = com.lifecyclebot.engine.truth.PaperPartialQuoteLot9863.slice(
            row.remainingQtyRaw, row.quantityScale, row.entryCostSol, FRACTION)?.raw ?: return false
        if (soldRaw != expectedRaw) return false
        // All fees on this unpartially-sold lot predate the sale; allocate to the actual rounded slice.
        return netMeetsArm9864(proceeds, basis, row.feesSol * (soldRaw.toDouble() / preRaw.toDouble()), exitFee)
    }
}
