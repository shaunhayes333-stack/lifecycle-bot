package com.lifecyclebot.engine

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as Positions
import com.lifecyclebot.engine.truth.ExitReturnBasis9465
import com.lifecyclebot.engine.truth.PositionDisplayTruth8078 as Truth
import com.lifecyclebot.v3.scoring.FluidLearningAI
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong

/** One early bank on a runner. The wider remainder stop and the regular rungs stay independent.
 * A request cannot spend the bank. The canonical original/remaining quantities and realised basis
 * survive a restart and disqualify a position that has already sold a slice. */
internal object RunnerBank9499 {
    const val ARM = 25.0
    const val FRACTION = 0.25
    internal const val PREFIX = "COINEXIT_9452_RUNNER_BANK_TAKE_PROFIT_9499_"
    private val book = ProfitFloorBook9499()
    private val changes = ExitAudit9497.Events(24)
    private val requests = AtomicLong()
    private val invalidated = AtomicLong()
    private val applied = AtomicLong()
    private val refused = AtomicLong()

    fun bank(reason: String) = reason.contains(PREFIX)

    private fun untouched(ts: TokenState): Positions.Position? {
        val lot = ts.position
        if (!lot.isOpen || lot.isPaperPosition || lot.pendingVerify || lot.positionId.isBlank() ||
            lot.partialSoldPct != 0.0 || lot.capitalRecovered || lot.profitLocked) return null
        val row = Positions.getPosition(lot.positionId) ?: return null
        return row.takeIf { it.mode.equals("live", true) && it.mint == ts.mint &&
            it.positionId == lot.positionId && it.lifecycle == Positions.Lifecycle.OPEN && it.quarantineReason.isBlank() &&
            it.soldCostBasisSol == 0.0 && it.remainingQtyRaw == it.originalQtyRaw &&
            it.remainingQtyRaw >= BigInteger.valueOf(4) && ts.position === lot }
    }

    fun display(ts: TokenState, p: Truth.ProfitReturn9465, now: Long): Double? {
        if (p.peakPct < ARM || p.returnBasis != ExitReturnBasis9465.NET_SOL_ON_COST ||
            !ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) return null   // V5.0.9847 (R309)
        return book.saved(p.comparisonKey)?.takeIf { untouched(ts) != null }
    }

    fun offer(ts: TokenState, p: Truth.ProfitReturn9465, now: Long, wholeFloor: Double,
              sell: (TokenState, Double, String) -> Unit) {
        if (p.peakPct < ARM || !p.peakPct.isFinite() || p.returnBasis != ExitReturnBasis9465.NET_SOL_ON_COST ||
            !ProfitFloorBook9499.markFresh9843(p.markAtMs, now)) return   // V5.0.9847 (R309)
        val lot = ts.position
        val lane = RunnerDoctrine8584.entryLane8630(ts)
        if (!RunnerDoctrine8584.rides8584(lane) || untouched(ts) == null) return
        val key = p.comparisonKey
        if (!key.startsWith("${ts.mint}|${lot.positionId}|${lot.entryTime}|") ||
            p.markAtMs < lot.entryTime || !p.pnlPct.isFinite() || p.pnlPct > p.peakPct ||
            !wholeFloor.isFinite() || (p.heldQuote?.observedAtMs != p.markAtMs &&
                !ProfitFloorBook9499.fresh(p.markAtMs, now))) return
        val before = book.saved(key)
        val candidate = if (book.seen(key, p.markAtMs)) Double.NaN else
            FluidLearningAI.fluidProfitFloor(p.peakPct, ts.volatility ?: 50.0,
                (p.markAtMs - lot.entryTime).coerceAtLeast(0L) / 1000.0, lane, unclamped9175 = true)
        if (ts.position !== lot) return
        val trigger = book.observe(key, p.markAtMs, now, p.pnlPct, p.peakPct, candidate, CoinExit9452.SELL_RETRY_MS_9452,
            heldQuote = p.heldQuote?.observedAtMs == p.markAtMs)
        val floor = book.saved(key) ?: return
        if (floor != before || trigger != null) changes.add(
            "key=$key mark=${p.markAtMs} peak=${p.peakPct} net=${p.pnlPct} bankFloor=$floor wholeFloor=$wholeFloor")
        if (trigger == null) {
            // V5.0.9648 — taught by the operator's graded sales (ExitRegret7752.operatorTakeFor9648): the quarter is banked
            // while the coin is up at the level those sales took, not only after it has fallen back to the bank floor.
            // V5.0.9786 (R250) — with no taught level the quarter is banked on the climb at ARM (climbTake9786).
            val take = climbTake9786(lane)
            if (p.pnlPct < take || p.pnlPct <= wholeFloor || ts.position !== lot) return
            // The next price is only a proposal. The ticket for the preceding price may
            // already be queued, or its worker may be building the signed transaction.
            val next = PREFIX + p.markAtMs + "_" + key.substringAfterLast('|')
            val offered = taught9648.reserve(key, p.markAtMs, now) {
                ts.position !== lot || ExitTruthArbiterLive8144.ticketHeldByOther8144(ts, next, now) ||
                    com.lifecyclebot.engine.sell.SellExecutionLocks.isLocked(ts.mint)
            }
            if (!offered) return
            requests.incrementAndGet(); taughtRequests9648.incrementAndGet()
            noteOffer(ts.mint, lot.positionId, lot.entryTime, p.markAtMs, key, now)
            sell(ts, FRACTION, PREFIX + p.markAtMs + "_" + key.substringAfterLast('|'))
            return
        }
        if (p.pnlPct <= 0.0 || p.pnlPct <= wholeFloor || ts.position !== lot) return
        requests.incrementAndGet()
        // Retrying a breach on a later quote must not start a new decision clock.
        if (trigger == p.markAtMs) noteOffer(ts.mint, lot.positionId, lot.entryTime, trigger, key, now)
        sell(ts, FRACTION, PREFIX + trigger + "_" + key.substringAfterLast('|'))
    }

    private fun noteOffer(mint: String, pid: String, opened: Long, mark: Long, key: String, evaluated: Long) {
        try {
            com.lifecyclebot.engine.truth.ExecTrace9087.bankOffer(mint, pid, opened,
                PREFIX + mark + "_" + key.substringAfterLast('|'), evaluated)
        } catch (_: Exception) { /* A timing failure cannot prevent a sale. */ }
    }

    /** Verify the same crossing and remaining quantity again under the sell lock and before signing. */
    fun valid(ts: TokenState, reason: String, fraction: Double, raw: Long? = null): Boolean {
        if (!bank(reason)) return true
        val ok = try { validate(ts, reason, fraction, raw) } catch (_: Exception) { false }
        if (!ok) invalidated.incrementAndGet()
        return ok
    }

    private fun validate(ts: TokenState, reason: String, fraction: Double, raw: Long?): Boolean {
        if (!reason.startsWith(PREFIX) || fraction != FRACTION) return false
        val lot = ts.position
        val row = untouched(ts) ?: return false
        if (raw != null && !quarter(row.remainingQtyRaw, raw)) return false
        val now = System.currentTimeMillis()
        val p = Truth.recheckLock9499(ts, now) ?: return false
        val trigger = reason.removePrefix(PREFIX).substringBefore('_').toLongOrNull() ?: return false
        val whole = LiveProfitLock9499.saved(p, now) ?: return false
        return ts.position === lot && p.peakPct >= ARM && p.pnlPct > maxOf(0.0, whole) &&
            reason == PREFIX + trigger + "_" + p.comparisonKey.substringAfterLast('|') &&
            (book.stillDue(p.comparisonKey, trigger, p.markAtMs, now, p.pnlPct,
                    heldQuote = p.heldQuote?.observedAtMs == p.markAtMs) || taughtDue9648(ts, p, trigger, now))
    }

    /** Keep one climb proof per lot and return-basis epoch. A losing proposal must
     * not supersede an in-flight proof or erase another lot under capacity pressure. */
    internal class ClimbOffers(private val capacity: Int = 500) {
        private val marks = HashMap<String, Long>()

        @Synchronized fun reserve(key: String, mark: Long, now: Long, busy: () -> Boolean): Boolean {
            if (key.isBlank() || mark <= 0L || now - mark !in 0L..TAUGHT_MAX_AGE_MS_9648) return false
            val last = marks[key]
            if (last != null && mark - last < CoinExit9452.SELL_RETRY_MS_9452) return false
            if (last == null && marks.size >= capacity) {
                marks.entries.removeIf { now - it.value > TAUGHT_MAX_AGE_MS_9648 }
                if (marks.size >= capacity) return false
            }
            if (busy()) return false
            marks[key] = mark
            return true
        }

        @Synchronized fun due(key: String, trigger: Long, observed: Long, now: Long, pnl: Double, take: Double): Boolean =
            observed in trigger..now && taughtStillDue9648(marks[key], trigger, now, pnl, take)
    }

    private val taught9648 = ClimbOffers()
    private val taughtRequests9648 = AtomicLong()
    internal const val TAUGHT_MAX_AGE_MS_9648 = 15_000L
    /** Pure: a taught bank request made on the mark of [offeredAt] is still the one being sent, on a level still met. */
    internal fun taughtStillDue9648(offeredAt: Long?, trigger: Long, now: Long, pnlPct: Double, take: Double?): Boolean =
        offeredAt == trigger && now - trigger in 0L..TAUGHT_MAX_AGE_MS_9648 && take != null && pnlPct >= take
    private fun taughtDue9648(ts: TokenState, p: Truth.ProfitReturn9465, trigger: Long, now: Long): Boolean =
        taught9648.due(p.comparisonKey, trigger, p.markAtMs, now, p.pnlPct, climbTake9786(RunnerDoctrine8584.entryLane8630(ts)))

    /**
     * V5.0.9786 §THE_BANK_SELLS_ON_THE_CLIMB (R250) — owner, 28 Dec: "Build 9785" (approved as 5.0.9786). XPAY (EXPRESS, 5.0.9781
     * journal): net +25 % from about 5,900 s, +41.2 % at 14,902 s, then -95.3 % on the next mark 19 s later and sold at -94.4 %.
     * The bank sold only on a pullback to its floor, and with no taught level (operatorTakeFor9648 unproven) it never sold on the
     * climb; XPAY never pulled back. The quarter is now banked at the taught level when one is proven, else at [ARM].
     */
    // V5.0.9799 (R261) — the taught level was one number pooled over every graded operator sale (ExitRegret7752.operatorTakeFor9648):
    // an average, banned (owner, 28 Dec: "0 averages should have influence"). The quarter banks on the climb at [ARM]; the coin's own
    // taught sale still decides its own bank (taughtDue9648, keyed by the coin).
    @Suppress("UNUSED_PARAMETER")
    internal fun climbTake9786(lane: String?): Double = climbTakeOf9786(null)

    /** Pure: the net level (%) at which the quarter is banked on the climb. */
    internal fun climbTakeOf9786(taught: Double?): Double = taught?.takeIf { it.isFinite() && it > 0.0 } ?: ARM

    internal fun quarter(total: BigInteger, raw: Long): Boolean =
        raw > 0 && total.shiftRight(2) == BigInteger.valueOf(raw)

    fun beforeSend(ts: TokenState, reason: String, fraction: Double, acquiredAt: Long?, raw: Long? = null): Boolean {
        if (acquiredAt != null && com.lifecyclebot.engine.sell.SellExecutionLocks.acquiredAtMs(ts.mint) == acquiredAt &&
            valid(ts, reason, fraction, raw)) return true
        cancelBeforeSend(ts.mint, acquiredAt)
        return false
    }

    fun cancelBeforeSend(mint: String, acquiredAt: Long?) {
        if (acquiredAt != null && TradeVerifier.activeSellSig(mint) == null)
            com.lifecyclebot.engine.sell.SellExecutionLocks.releaseOwned7835(mint, acquiredAt)
    }

    fun result(reason: String, confirmed: Boolean) {
        if (bank(reason)) (if (confirmed) applied else refused).incrementAndGet()
    }

    fun report() = "runnerBank9499[armNet=25% fraction=25% requests=${requests.get()} " +
        "applied=${applied.get()} unapplied=${refused.get()} invalidated=${invalidated.get()} taughtRequests9648=${taughtRequests9648.get()} " +
        com.lifecyclebot.engine.truth.ExitRegret7752.operatorLine9648() + " ${changes.report()}]"
}
