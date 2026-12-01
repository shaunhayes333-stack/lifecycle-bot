package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9145 §A_BUY_LANDS_ON_ITS_DECISION — owner, 1 Dec: "a buy must land within 5 seconds of a decision at the same price
 * or within 2%". Live 1 Dec: buy decision -> confirmed p50 14.8 s / p90 123 s; LMSM sent 520 s after its decision; fills
 * ran -15.3 % to +11.65 % against the decision price; CZK6hER6 bought 172 s late, -70.7 % five minutes later. The final
 * pre-send check (EntryContinuity8418, both the Jupiter and the PumpPortal route) refused only a price more than 15 %
 * ABOVE the approved mark, with no lower bound and no clock, and a held ticket resumed while the price was within +5 %.
 *
 * Rule, at the final pre-send check of every live buy (one rule, both routes):
 *   - the sealed ticket (the final gate's allow, ExecutionIntent.createdAt) is at most [WINDOW_MS_9145] old, and
 *   - the execution price (the route's own quote, or the curve mark on the PumpPortal route) is within [BAND_FRAC_9145]
 *     of the decision price (EntryEconomics8329.approvedPrice9067), above or below.
 * Otherwise the buy is not sent: the ticket ends and the coin is decided afresh on its next cycle. The swap's own slippage
 * is capped at the same band ([MAX_BUY_SLIPPAGE_BPS_9145] / [MAX_BUY_SLIP_PCT_9145]) so a sent buy cannot land outside it.
 */
object DecisionWindow9145 {
    const val WINDOW_MS_9145 = 5_000L
    const val BAND_FRAC_9145 = 0.02
    const val MAX_BUY_SLIPPAGE_BPS_9145 = 200
    const val MAX_BUY_SLIP_PCT_9145 = 2
    const val LATE_9145 = "DECISION_OLDER_THAN_5S_9145"
    const val MOVED_9145 = "PRICE_OUTSIDE_2PCT_9145"

    private val passed = AtomicLong(0L)
    private val late = AtomicLong(0L)
    private val moved = AtomicLong(0L)
    private val lateMs = ConcurrentHashMap<String, Long>()

    /** Pure: why a buy sealed at [createdAtMs] at decision price [decisionPx] may not be sent at [nowMs] at [execPx], or null. */
    fun refusal9145(createdAtMs: Long, nowMs: Long, execPx: Double, decisionPx: Double): String? {
        if (createdAtMs <= 0L || nowMs - createdAtMs > WINDOW_MS_9145) return LATE_9145
        if (!(execPx.isFinite() && execPx > 0.0 && decisionPx.isFinite() && decisionPx > 0.0)) return MOVED_9145
        if (kotlin.math.abs(execPx / decisionPx - 1.0) > BAND_FRAC_9145) return MOVED_9145
        return null
    }

    /** Pure: the Jupiter buy's slippage (bps): the configured value, never above the decision band. */
    fun buySlippageBps9145(configuredBps: Int): Int = configuredBps.coerceIn(50, MAX_BUY_SLIPPAGE_BPS_9145)

    /** Pure: the Jupiter buy's quote ladder: the one capped slippage (wider rungs would land outside the band). */
    fun buyLadder9145(baseBps: Int): List<Int> = listOf(buySlippageBps9145(baseBps))

    /** EntryContinuity8418.check8418: counted. */
    fun check9145(mint: String, createdAtMs: Long, nowMs: Long, execPx: Double, decisionPx: Double): String? {
        val r = refusal9145(createdAtMs, nowMs, execPx, decisionPx)
        when (r) {
            null -> passed.incrementAndGet()
            LATE_9145 -> { late.incrementAndGet(); if (lateMs.size < 200) lateMs[mint.take(8)] = nowMs - createdAtMs }
            else -> moved.incrementAndGet()
        }
        if (r != null) try { PipelineHealthCollector.labelInc("BUY_NOT_SENT_$r") } catch (_: Throwable) {}
        return r
    }

    fun line9145(): String =
        "decisionWindow9145[sent=${passed.get()} late=${late.get()} moved=${moved.get()} lastLateMs{" +
            lateMs.entries.toList().takeLast(6).joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" } +
            "} rule=a live buy is sent only within ${WINDOW_MS_9145 / 1000}s of its sealed decision and within ${(BAND_FRAC_9145 * 100).toInt()}% of the decision price; buy slippage capped at ${MAX_BUY_SLIPPAGE_BPS_9145}bps / ${MAX_BUY_SLIP_PCT_9145}%]"
}
