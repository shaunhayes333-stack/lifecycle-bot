package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9851 §NO_BUY_ON_A_DISTRIBUTED_LEG (R310) — the cheat sheet's tactic 1 (relayed 29 Dec), its second half: "Never. No buy
 * on the same leg after that window (NORA, FLOWER, 8LfGm2V7, 2027)". 2027 (2Ntc3gWK) peaked x9.39 at 13 min, its 20 min
 * bucket 109 SOL bought against 111 sold, and paper bought it at x5.87 after the peak and lost 12.5 %; 3fgkgq (18 Dec) was
 * re-bought at a $189k cap after its run and lost 35 %. R291 (DistributionExit9835) sells into that window; nothing kept a
 * later decision from buying the leg it sold.
 *
 * On the coin's own executed trades, in the same closed 30 s windows R291 reads ([DistributionExit9835.windows9835]): the leg
 * has distributed when any window, read with only the windows before it, is R291's distribution window (a 3x run from the
 * tape low, then the coin's heaviest window with SOL sold at least 90 % of SOL bought). A buy on that leg is refused, paper and
 * live. A new leg starts from a new base: after the distribution window the coin pulled back below that window's close, made
 * its low, and held above it for [BASE_WINDOWS_9847] closed windows. On a new base the buy also needs the coin's own buyers
 * arriving now (ChartDirection9607.runNow9840, R276). A tape that no longer holds the window decides nothing here.
 */
object SameLeg9847 {
    const val REASON_SAME_LEG_9847 = "SAME_LEG_AFTER_DISTRIBUTION_9847"
    const val REASON_NO_BUYERS_9847 = "NEW_BASE_WAITS_FOR_BUYERS_9847"
    internal const val BASE_WINDOWS_9847 = 4

    enum class Leg9847 { NO_DISTRIBUTION, SAME_LEG, NEW_BASE }

    private val refusedSame = AtomicLong(0L)
    private val refusedNoBuyers = AtomicLong(0L)
    private val newBase = AtomicLong(0L)

    /** Pure: the leg state of a coin's closed windows, oldest first. */
    fun leg9847(w: List<DistributionExit9835.Window9835>): Leg9847 {
        val d = lastDistribution9847(w)
        if (d < 0) return Leg9847.NO_DISTRIBUTION
        val dist = w[d]
        val after = w.subList(d + 1, w.size)
        if (after.isEmpty()) return Leg9847.SAME_LEG
        var lowAt = -1
        var low = Double.POSITIVE_INFINITY
        for (i in after.indices) if (after[i].lowPx.isFinite() && after[i].lowPx < low) { low = after[i].lowPx; lowAt = i }
        if (lowAt < 0 || !(low < dist.closePx)) return Leg9847.SAME_LEG
        return if (after.size - 1 - lowAt >= BASE_WINDOWS_9847) Leg9847.NEW_BASE else Leg9847.SAME_LEG
    }

    /**
     * Pure: the index of the last window that is R291's distribution window read with only the windows before it, or -1.
     * One pass with running prior maximum volume, prior lowest low and running highest high; the same test as
     * [DistributionExit9835.distribution9835] on each prefix (Aate9847SameLegTest checks the two agree).
     */
    fun lastDistribution9847(w: List<DistributionExit9835.Window9835>): Int {
        if (w.size < 2) return -1
        var found = -1
        var priorMaxVol = w[0].volume
        var priorLow = w[0].lowPx
        var peak = w[0].highPx
        for (i in 1 until w.size) {
            val x = w[i]
            peak = maxOf(peak, x.highPx)
            if (x.volume > 0.0 && x.closePx.isFinite() && x.volume > priorMaxVol &&
                priorLow > 0.0 && priorLow.isFinite() && peak / priorLow >= DistributionExit9835.RUN_X_9835 &&
                (x.sellSol > x.buySol || x.sellSol >= DistributionExit9835.EVEN_9835 * x.buySol)) found = i
            priorMaxVol = maxOf(priorMaxVol, x.volume)
            priorLow = minOf(priorLow, x.lowPx)
        }
        return found
    }

    /** Pure: the refusal reason for [leg] given the coin's own buyers now, or null. */
    fun refusal9847(leg: Leg9847, ownBuyersNow: Boolean): String? = when (leg) {
        Leg9847.NO_DISTRIBUTION -> null
        Leg9847.SAME_LEG -> REASON_SAME_LEG_9847
        Leg9847.NEW_BASE -> if (ownBuyersNow) null else REASON_NO_BUYERS_9847
    }

    private fun windowsOf(mint: String, nowMs: Long): List<DistributionExit9835.Window9835>? =
        TradeTape8100.onTape9737(mint) { q -> windowsAt9878(q, nowMs) }

    internal fun windowsAt9878(q: TradeTape8100.TapeBuf9652, nowMs: Long): List<DistributionExit9835.Window9835> {
        val n = q.size
        val at = LongArray(n); val sol = DoubleArray(n); val buy = BooleanArray(n); val px = DoubleArray(n)
        var m = 0
        for (i in 0 until n) {
            if (q.isPriceOnlyAt(i) || q.recvMsAt(i) > nowMs || q.atMsAt(i) !in 1L..nowMs) continue
            at[m] = q.atMsAt(i); sol[m] = q.solAt(i); buy[m] = q.isBuyAt(i); px[m] = q.priceSolAt(i); m++
        }
        return DistributionExit9835.windows9835(at, sol, buy, px, m, nowMs)
    }

    /** CandidateAdmission8136's chain, paper and live: an admitted buy on a distributed leg is refused. */
    fun gate9847(ts: TokenState, c: CandidateAdmission8136.Candidate8136, d: CandidateAdmission8136.Decision8136,
                 nowMs: Long): CandidateAdmission8136.Decision8136 {
        if (!d.admitted) return d
        val w = try { windowsOf(ts.mint, nowMs) } catch (_: Throwable) { null } ?: return d
        val leg = leg9847(w)
        if (leg == Leg9847.NO_DISTRIBUTION) return d
        // V5.0.9896 — live and paper read the same own-buyers run (R276/R310): buyers lead, no fresh selling, AND not stalled at
        // the top of its own wave. 9878/9882 gave live a buyers-only read, so live bought a new leg at its wave top while paper waited.
        val own = leg == Leg9847.NEW_BASE && (try { ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false })
        val why = refusal9847(leg, own)
        if (why == null) { newBase.incrementAndGet(); return d.copy(trace = d.trace + "sameLeg9847=NEW_BASE_WITH_BUYERS") }
        (if (why == REASON_SAME_LEG_9847) refusedSame else refusedNoBuyers).incrementAndGet()
        try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("${why}_${c.lane}") } catch (_: Throwable) {}
        return d.copy(terminal = CandidateAdmission8136.Terminal8136.REFUSE, reason = why, specific = true,
            trace = d.trace + "sameLeg9847=$leg")
    }

    /**
     * V5.0.9862 §A_COIN_PAST_ITS_PEAK_THAT_BUILT_A_NEW_BASE_IS_A_NEW_LEG (R403, amends R174) — his 29 Dec 04:46 report (5.0.9842):
     * 6n4ev4Eu (+2,459 % from first sight) was refused LIFE_SPENT_9603: it peaked x37.8 in its first 10 minutes, sat at x9 to
     * x13 from 4 to 8 h with 113.5 SOL bought against 93.0 sold in its 8 h bucket, then ran to x187 at 16 h 30 min. R174 reads
     * only where the price sits under its old peak, so a coin that built a new base after its top was refused for the rest of
     * its life. On the coin's own trades in R291's closed 30 s windows: after the highest price its tape holds, it pulled back
     * below that window's close, made its low and held above it for [BASE_WINDOWS_9847] closed windows (the same base R310
     * reads), and closes above that low now.
     */
    fun baseAfterHigh9862(w: List<DistributionExit9835.Window9835>): Boolean {
        if (w.size < 2) return false
        var h = 0
        for (i in w.indices) if (w[i].highPx.isFinite() && w[i].highPx > w[h].highPx) h = i
        val top = w[h]
        val after = w.subList(h + 1, w.size)
        if (after.isEmpty()) return false
        var lowAt = -1
        var low = Double.POSITIVE_INFINITY
        for (i in after.indices) if (after[i].lowPx.isFinite() && after[i].lowPx < low) { low = after[i].lowPx; lowAt = i }
        if (lowAt < 0 || !(low < top.closePx)) return false
        val last = after.last()
        return after.size - 1 - lowAt >= BASE_WINDOWS_9847 && last.closePx.isFinite() && last.closePx > low
    }

    /**
     * V5.0.9897 §THE_NEW_BASE_IS_READ_FROM_THE_COINS_OWN_LOW_SINCE_ITS_LIFE_PEAK (R174/R403, owner 30 Dec "fix it all") —
     * [baseAfterHigh9862] anchors the base on the highest price the TAPE holds. R174 refuses against the coin's LIFE peak. An
     * older coin whose tape starts after that life peak and turns straight up has no "tape high, then base": the tape's high is
     * its newest window, so it stayed LIFE_SPENT_9603 while it ran. 29 Dec 04:46 report (5.0.9842), refused LIFE_SPENT_9603
     * while running: 67Wboo +1,252 % (429 h old), 2TLmZs +917 % (2.6 h), PERC 2egvfk +810 % (3.6 h), 8swZnH +497 %, dINU 45A4Vf
     * +383 % (75 min). Here, on whatever tape exists since [lifePeakAtMs] (the coin's own corroborated life peak time,
     * CoinLife9603), its lowest low is followed by [BASE_WINDOWS_9847] closed windows and the last close is above it. Times only:
     * the life peak's price unit is never compared with the tape's.
     */
    fun baseSinceLifePeak9897(w: List<DistributionExit9835.Window9835>, lifePeakAtMs: Long): Boolean {
        if (lifePeakAtMs <= 0L) return false
        val since = w.filter { it.startMs >= lifePeakAtMs }
        if (since.size < BASE_WINDOWS_9847 + 1) return false
        var lowAt = -1
        var low = Double.POSITIVE_INFINITY
        for (i in since.indices) if (since[i].lowPx.isFinite() && since[i].lowPx > 0.0 && since[i].lowPx < low) { low = since[i].lowPx; lowAt = i }
        if (lowAt < 0) return false
        val last = since.last()
        return since.size - 1 - lowAt >= BASE_WINDOWS_9847 && last.closePx.isFinite() && last.closePx > low
    }

    /**
     * V5.0.9862 (R403): this coin, past its own peak, built a new base and its own buyers are arriving now (R276's read).
     * V5.0.9897: the base is the one after the tape's high (9862) or the one from the coin's own low since its life peak.
     */
    fun newLegNow9862(ts: TokenState, nowMs: Long): Boolean {
        val w = try { windowsOf(ts.mint, nowMs) } catch (_: Throwable) { null } ?: return false
        val lifePeakAt = try { CoinLife9603.peakAt9897(ts.mint) } catch (_: Throwable) { 0L }
        val tapeHigh9862 = baseAfterHigh9862(w)
        val since9897 = !tapeHigh9862 && baseSinceLifePeak9897(w, lifePeakAt)
        if (!tapeHigh9862 && !since9897) return false
        val own = try { ChartDirection9607.runNow9840(ts, nowMs) } catch (_: Throwable) { false }   // V5.0.9896 — R403's own read (9862), not 9882's buyers-only read
        if (own) { newLegs9862.incrementAndGet(); if (since9897) sinceLifePeak9897.incrementAndGet() }
        return own
    }
    private val newLegs9862 = AtomicLong(0L)
    private val sinceLifePeak9897 = AtomicLong(0L)

    fun line9847(): String = "sameLeg9847[sameLeg=${refusedSame.get()} newBaseNoBuyers=${refusedNoBuyers.get()} newBasePassed=${newBase.get()} pastPeakNewLegs9862=${newLegs9862.get()} fromLifePeakLow9897=${sinceLifePeak9897.get()}]"
}
