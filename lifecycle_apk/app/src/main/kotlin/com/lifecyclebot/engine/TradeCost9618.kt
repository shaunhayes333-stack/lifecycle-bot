package com.lifecyclebot.engine

/**
 * V5.0.9618 — two fixes read off the owner's 18 Dec 13:46 live export (5.0.9617), trade by trade.
 *
 * 1. THE SENDER TIP. Every Helius Sender send goes to `/fast?swqos_only=true` (HeliusSender.URL). Helius documents that
 *    endpoint's minimum tip as 0.000005 SOL and states that any tip from 0.000005 to 0.001 SOL "stays on the single SWQOS
 *    path" (docs: sending-transactions/sender-swqos-only); landing priority there is the compute-unit price, which every
 *    envelope already carries. The legacy floor still put 200,000 lamports (0.0002 SOL) on both legs: SB's buy
 *    3Pf8uymg… and stop sale 679WB6cb… each carried a 0.0002 SOL Sender tip on a 0.0103 SOL swap, and the phone reported
 *    lastTip=200000lam, fixedRoundTrip=0.000440 SOL = 4.19 % of the 0.0105 SOL ticket. A tip above [SENDER_TIP_CAP_9618]
 *    (five times the documented minimum, the ordinary tip CostTrim8151 already uses) buys no other path, so it is capped
 *    there: up to 0.000175 SOL back per leg, ~3.3 % of a 0.0105 SOL round trip. The minimum is never undercut.
 *    Rollback: a Sender leg's land rate (landing8169) under its 5.0.9617 level, or send->confirmed p50 above 2.5 s.
 *
 * 2. THE GREEN FLOOR UNDER +20 %. A riding-lane position (EXPRESS, MOONSHOT, SHITCOIN, CORE, …) armed a floor at net
 *    break-even + 0.5 % once its peak cleared +6.5 %, and kept it there until +20 %. ByMS9y2n (EXPRESS, IGNITION_5M)
 *    armed at +6.6 %, ran to +16.7 % and was sold at +0.0 %; under this floor (half the peak once armed) its own hold path
 *    sells at the +8.3 % mark (87 s). Replayed on every riding-lane trade's own hold path in the same export, that is the
 *    only exit that changes for the better and no exit changes for the worse (13pNZ8cq sells at its own +3.0 % mark either
 *    way; 6DHFFGa2's +8.8 % dip at 116 s stays above its +7.95 % floor and it still runs to +52 %). +20 % and above is
 *    unchanged (the 8337 rule and the 8114 trail).
 */
object TradeCost9618 {
    /** Documented SWQOS-only minimum (Helius) — the envelope refuses less. */
    const val SENDER_MIN_TIP_9618 = 5_000L
    /** The ordinary tip (CostTrim8151.ORDINARY_SENDER_TIP_LAMPORTS_8151): five times the minimum, the most the path takes. */
    const val SENDER_TIP_CAP_9618 = 25_000L

    /** Pure: the tip a swqos_only Sender envelope carries for a requested [requestedLamports]. */
    fun senderTip9618(requestedLamports: Long): Long =
        requestedLamports.coerceIn(SENDER_MIN_TIP_9618, SENDER_TIP_CAP_9618)

    /** Under this peak the 8337 rule did not apply; the green floor keeps a share of the peak instead of break-even. */
    private const val HALF_PEAK_BAND_TOP_9618 = 20.0
    private const val HALF_PEAK_KEEP_9618 = 0.5

    /**
     * Pure: the riding lane's armed floor under a +20 % peak. [armedFloor] is the existing floor (net break-even + 0.5,
     * NaN while unarmed). Armed: the higher of it and half the peak. Unarmed or +20 % and above: unchanged.
     */
    fun halfPeakFloor9618(peakPct: Double, armedFloor: Double): Double {
        if (!armedFloor.isFinite() || !peakPct.isFinite() || peakPct >= HALF_PEAK_BAND_TOP_9618) return armedFloor
        return maxOf(armedFloor, peakPct * HALF_PEAK_KEEP_9618)
    }
}
