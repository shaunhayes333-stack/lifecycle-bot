package com.lifecyclebot.engine

/**
 * V5.0.9618 — read off the owner's 18 Dec 13:46 live export (5.0.9617), trade by trade.
 *
 * THE SENDER TIP. Every Helius Sender send goes to `/fast?swqos_only=true` (HeliusSender.URL). Helius documents that
 *    endpoint's minimum tip as 0.000005 SOL and states that any tip from 0.000005 to 0.001 SOL "stays on the single SWQOS
 *    path" (docs: sending-transactions/sender-swqos-only); landing priority there is the compute-unit price, which every
 *    envelope already carries. The legacy floor still put 200,000 lamports (0.0002 SOL) on both legs: SB's buy
 *    3Pf8uymg… and stop sale 679WB6cb… each carried a 0.0002 SOL Sender tip on a 0.0103 SOL swap, and the phone reported
 *    lastTip=200000lam, fixedRoundTrip=0.000440 SOL = 4.19 % of the 0.0105 SOL ticket. A tip above [SENDER_TIP_CAP_9618]
 *    (five times the documented minimum, the ordinary tip CostTrim8151 already uses) buys no other path, so it is capped
 *    there: up to 0.000175 SOL back per leg, ~3.3 % of a 0.0105 SOL round trip. The minimum is never undercut.
 *    Rollback: a Sender leg's land rate (landing8169) under its 5.0.9617 level, or send->confirmed p50 above 2.5 s.
 *
 * V5.0.9620 — 5.0.9618 also raised a riding lane's armed green floor under +20 % to half the peak. CI's retained regression
 * case Aate9499LiveProfitTest.manualWinnerPathsCannotBecomeAutomaticFullExits (an owner's manual MOONSHOT winner: -11.6,
 * +12.5, +1.6, +15.1, ... +80.8) would have been sold whole at +1.6 under it, so it is withdrawn; the floor is 5.0.9617's again.
 */
object TradeCost9618 {
    /** Documented SWQOS-only minimum (Helius) — the envelope refuses less. */
    const val SENDER_MIN_TIP_9618 = 5_000L
    /** The ordinary tip (CostTrim8151.ORDINARY_SENDER_TIP_LAMPORTS_8151): five times the minimum, the most the path takes. */
    const val SENDER_TIP_CAP_9618 = 25_000L

    /** Pure: the tip a swqos_only Sender envelope carries for a requested [requestedLamports]. */
    fun senderTip9618(requestedLamports: Long): Long =
        requestedLamports.coerceIn(SENDER_MIN_TIP_9618, SENDER_TIP_CAP_9618)
}
