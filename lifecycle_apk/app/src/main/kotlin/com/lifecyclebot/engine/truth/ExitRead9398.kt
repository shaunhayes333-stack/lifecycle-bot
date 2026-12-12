package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9398 §THE_PROFIT_LOCK_READS_THE_PRICE_ITS_PEAK_WAS_READ_ON — owner 11 Dec 02:11: "most of these coins were up at
 * some point but sold into a loss. the sliding profit locks are totally off". OPSEC (11 Dec 01:12): the 1 Hz tick lock
 * sold on TICK_PROFIT_LOCK_peak16_now7 while the runner floor read the same position at RUNNER_GREEN_FLOOR_8363_12PK_-4PCT
 * and the sell's own call mark stood at -4.9 % (fill -7.8 %, net -6.9 %): one position, one moment, readings 12 points
 * apart. The lock's peak is ratcheted only from the verified view (PositionDisplayTruth8078: canonical cost basis + the
 * EXIT_ECONOMIC mark under 30 s), but its "now" came from the tick price against the position's entry price, a
 * different basis and a different price (8769 recorded the same split the other way: lock "-5 %", fill +11 %). A floor
 * compared across two readings fires late, or on a number the sell cannot get. The lock now reads its "now" on the
 * verified view whenever that view is verified, and falls back to the tick reading only when it is not. Stops are not
 * touched. The report counts the two readings: lockRead9398{verified fallback disagree3 maxGap}.
 */
object ExitRead9398 {
    private const val DISAGREE_PTS_9398 = 3.0
    private val verified = AtomicLong(0)
    private val fallback = AtomicLong(0)
    private val disagree = AtomicLong(0)
    private val unproved9465 = AtomicLong(0)
    @Volatile private var maxGap = 0.0

    /** Pure: the lock's reading — the verified view's when it is verified, else the tick's. */
    fun pick9398(tickPnl: Double, viewPnl: Double, viewVerified: Boolean): Double =
        if (viewVerified && viewPnl.isFinite()) viewPnl else tickPnl

    fun lockNow9398(ts: TokenState, tickPnl: Double, nowMs: Long = System.currentTimeMillis()): Double {
        val v = try { PositionDisplayTruth8078.view(ts, nowMs) } catch (_: Throwable) { null }
        val ok = v != null && v.markVerified && v.basisOk && v.pnlPct.isFinite()
        val out = pick9398(tickPnl, v?.pnlPct ?: Double.NaN, ok)
        if (ok) {
            verified.incrementAndGet()
            if (tickPnl.isFinite()) {
                val gap = kotlin.math.abs(tickPnl - out)
                if (gap >= DISAGREE_PTS_9398) disagree.incrementAndGet()
                if (gap > maxGap) maxGap = gap
            }
        } else fallback.incrementAndGet()
        return out
    }

    /** V5.0.9465 — live lock consumers require the peak and current from one witnessed denominator window.
     * Supersedes the raw fallback for that decision; legacy pick9398/lockNow9398 remain explicit compatibility APIs. */
    fun lockProfit9465(ts: TokenState, tickPnl: Double, nowMs: Long = System.currentTimeMillis()): PositionDisplayTruth8078.ProfitReturn9465? {
        val out = PositionDisplayTruth8078.profitReturn9465(ts, nowMs)
        if (out == null) unproved9465.incrementAndGet() else {
            verified.incrementAndGet()
            if (tickPnl.isFinite()) {
                val gap = kotlin.math.abs(tickPnl - out.pnlPct)
                if (gap >= DISAGREE_PTS_9398) disagree.incrementAndGet()
                if (gap > maxGap) maxGap = gap
            }
        }
        return out
    }

    fun statusLine9398(): String =
        "lockRead9398{verified=${verified.get()} fallback=${fallback.get()} disagree3=${disagree.get()} maxGap=${"%.1f".format(java.util.Locale.US, maxGap)} unproved9465=${unproved9465.get()}}"
}
