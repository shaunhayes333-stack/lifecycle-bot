package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9145 §A_BUY_LANDS_ON_ITS_DECISION — owner, 1 Dec: "a buy must land within 5 seconds of a decision at the same price
 * or within 2%". Live 1 Dec: buy decision -> confirmed p50 14.8 s / p90 123 s; LMSM sent 520 s after its decision; fills
 * ran -15.3 % to +11.65 % against the decision price; CZK6hER6 bought 172 s late, -70.7 % five minutes later. The final
 * pre-send check (EntryContinuity8418, both the Jupiter and the PumpPortal route) refused only a price more than 15 %
 * ABOVE the approved mark, with no lower bound and no clock.
 *
 * V5.0.9158 §THE_PRICE_IS_THE_RULE_THE_CLOCK_IS_ITS_CEILING — owner, 1 Dec 20:57 on 5.0.9157: "still stupidly choked to the
 * point of 0 buys at all". decisionWindow9145[sent=1 late=4 moved=2]: with call->send at p50 12.6 s, a 5 s clock refused
 * buys whose price had not moved (late 6.6 / 12.7 / 21.1 s), and the band read the quote's own price impact and pool fee
 * (a $3 buy on a thin pool starts 1-2 % above the mid-price mark) as the market moving. Now:
 *   - the price band binds every buy: the execution price, net of the quote's own reported impact, within
 *     [BAND_FRAC_9145] of the decision price, above or below;
 *   - inside the band a buy is sent up to [MAX_AGE_MS_9158] after its sealed decision ("at the same price or within 2 %");
 *     past [WINDOW_MS_9145] it is counted as lateInBand, so the speed work stays measured;
 *   - past [MAX_AGE_MS_9158] it is never sent (the 520 s / 172 s buys stay impossible).
 * The swap's own slippage is still capped at the band ([MAX_BUY_SLIPPAGE_BPS_9145] / [MAX_BUY_SLIP_PCT_9145]).
 */
object DecisionWindow9145 {
    const val WINDOW_MS_9145 = 5_000L
    const val MAX_AGE_MS_9158 = 30_000L
    const val BAND_FRAC_9145 = 0.02
    /** The most of a quote's own reported impact the band nets out (beyond it the order itself is too large for the pool). */
    const val MAX_IMPACT_NETTED_PCT_9158 = 3.0
    const val MAX_BUY_SLIPPAGE_BPS_9145 = 200
    const val MAX_BUY_SLIP_PCT_9145 = 2
    /**
     * V5.0.9983 §A_CURVE_BUY_DOES_NOT_CHASE_THE_BUYER_AHEAD_OF_IT (R956) — the pump.fun curve buy's own slippage (whole %).
     * Fill against the pre-send quote, coin by coin, on the live reports of 31 Dec / 1 Jan: every buy that filled more than
     * 1 % above its own quote lost — Gowohm +2.03 % (CORE, -4.4 %, 5.0.9973), Ricky 6QQwDT +1.06 % (CORE, -21.6 %), DCuxZQ
     * +1.39 % (SHITCOIN, -5.0 %); every winner filled within +0.09 % of it — JDwf31 +0.09 % (+85.5 %), Ho6Q8Q +0.06 %
     * (+14.3 %), GSdYrk -0.09 % (+4.5 %), 3d2rAL -1.35 % (+105.7 %). A fill that far over the quote is another buyer landing
     * in front of ours; at 1 % that buy fails on chain (fee only) instead of paying up. Jupiter's own bps cap is unchanged.
     */
    const val MAX_CURVE_BUY_SLIP_PCT_9983 = 1
    const val LATE_9145 = "DECISION_OLDER_THAN_30S_9158"
    const val MOVED_9145 = "PRICE_OUTSIDE_2PCT_9145"

    private val passed = AtomicLong(0L)
    private val lateInBand = AtomicLong(0L)
    private val late = AtomicLong(0L)
    private val moved = AtomicLong(0L)
    private val expiredBeforeRoute9562 = AtomicLong(0L)
    private val lateMs = ConcurrentHashMap<String, Long>()

    internal fun timeRefusal9562(createdAtMs: Long, nowMs: Long): String? =
        if (createdAtMs <= 0L || nowMs < createdAtMs || nowMs - createdAtMs > MAX_AGE_MS_9158) LATE_9145 else null

    /** A decision already beyond its send ceiling must never occupy the wallet route. */
    internal fun checkBeforeRoute9562(mint: String, createdAtMs: Long, nowMs: Long): String? {
        val reason = timeRefusal9562(createdAtMs, nowMs) ?: return null
        late.incrementAndGet()
        expiredBeforeRoute9562.incrementAndGet()
        noteLate(mint, nowMs - createdAtMs)
        try { PipelineHealthCollector.labelInc("BUY_DECISION_EXPIRED_BEFORE_ROUTE_9562") } catch (_: Throwable) {}
        return reason
    }

    /**
     * Pure: why a buy sealed at [createdAtMs] at decision price [decisionPx] may not be sent at [nowMs] at [execPx], or null.
     * [impactPct] is the quote's own reported price impact (NaN / unknown = none netted).
     */
    fun refusal9145(createdAtMs: Long, nowMs: Long, execPx: Double, decisionPx: Double, impactPct: Double = Double.NaN): String? {
        timeRefusal9562(createdAtMs, nowMs)?.let { return it }
        if (!(execPx.isFinite() && execPx > 0.0 && decisionPx.isFinite() && decisionPx > 0.0)) return MOVED_9145
        val impact = if (impactPct.isFinite()) impactPct.coerceIn(0.0, MAX_IMPACT_NETTED_PCT_9158) / 100.0 else 0.0
        // V5.0.9758 — impact explains a price ABOVE the decision, up to that rise. Netted from a price that never rose it turned a
        // quote 0.2 % under the decision into a fall past the band (Hu7o93, 27 Dec 18:26: approved 2.0174E-4, route 2.0130E-4).
        val raw = execPx / decisionPx - 1.0
        val move = if (raw > 0.0) maxOf(0.0, execPx / (decisionPx * (1.0 + impact)) - 1.0) else raw
        if (kotlin.math.abs(move) > BAND_FRAC_9145) return MOVED_9145
        return null
    }

    /** Pure: the Jupiter buy's slippage (bps): the configured value, never above the decision band. */
    fun buySlippageBps9145(configuredBps: Int): Int = configuredBps.coerceIn(50, MAX_BUY_SLIPPAGE_BPS_9145)

    /** Pure: the Jupiter buy's quote ladder: the one capped slippage (wider rungs would land outside the band). */
    fun buyLadder9145(baseBps: Int): List<Int> = listOf(buySlippageBps9145(baseBps))

    /** EntryContinuity8418.check8418: counted. */
    fun check9145(mint: String, createdAtMs: Long, nowMs: Long, execPx: Double, decisionPx: Double, impactPct: Double = Double.NaN,
                  pick: com.lifecyclebot.engine.truth.RunnerHunter9230.EntryPick? = null): String? {
        // V5.0.9230 — a runner-hunter pick is judged on its own measured band (-10 % .. +40 % from its decision); the clock stands
        val band9230 = com.lifecyclebot.engine.truth.RunnerHunter9230.bandAnswer9230(pick, mint, execPx, nowMs)
        val r = if (band9230 == null) refusal9145(createdAtMs, nowMs, execPx, decisionPx, impactPct)
            else if (createdAtMs <= 0L || nowMs - createdAtMs !in 0L..MAX_AGE_MS_9158) LATE_9145 else if (band9230) null else MOVED_9145
        when (r) {
            null -> { passed.incrementAndGet(); if (nowMs - createdAtMs > WINDOW_MS_9145) { lateInBand.incrementAndGet(); noteLate(mint, nowMs - createdAtMs) } }
            LATE_9145 -> { late.incrementAndGet(); noteLate(mint, nowMs - createdAtMs) }
            else -> moved.incrementAndGet()
        }
        if (r != null) try { PipelineHealthCollector.labelInc("BUY_NOT_SENT_$r") } catch (_: Throwable) {}
        return r
    }

    private fun noteLate(mint: String, ageMs: Long) { if (lateMs.size < 200) lateMs[mint.take(8)] = ageMs }

    fun line9145(): String =
        "decisionWindow9145[sent=${passed.get()} lateInBand=${lateInBand.get()} tooOld=${late.get()} moved=${moved.get()} expiredBeforeRoute=${expiredBeforeRoute9562.get()} lastLateMs{" +
            lateMs.entries.toList().takeLast(6).joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" } +
            "} rule=a live buy is sent only within ${(BAND_FRAC_9145 * 100).toInt()}% of its decision price (net of the quote's own impact) and within ${MAX_AGE_MS_9158 / 1000}s of its sealed decision; target ${WINDOW_MS_9145 / 1000}s; buy slippage capped at ${MAX_BUY_SLIPPAGE_BPS_9145}bps / ${MAX_BUY_SLIP_PCT_9145}%]"
}
