package com.lifecyclebot.engine

import com.lifecyclebot.engine.market.BuyerFlow8666

/**
 * V5.0.9787 §NO_AVERAGE_DECIDES (R251) — owner, 28 Dec 2026: "0 averages should have influence. aggregate data and scoring is
 * banned"; "it cant go backwards the longer it runs. that makes no fucking sense at all. its a self improving trading engine".
 *
 * superseded by V5.0.9787 — V5.9.437 read the mean of this lane's past closes at the same hold time (HoldDurationTracker) and
 * at the same exit reason (ExitReasonTracker): a flat coin was cut because other coins held as long had lost, and a winner's
 * time cap was stretched because other coins' time exits had lost. That book fills as the bot trades, so the same coin was
 * treated differently the longer the bot ran; MoonshotTraderAI's own note (5.0.7693, Janes) found the loop: "The bucket bleeds
 * BECAUSE every position in it was cut at 3-4 min; reading that back as a reason to cut at 3-4 min is the loop." 2egvfkeD
 * (SHITCOIN, 5.0.9781, 28 Dec) was sold on a TIME_EXIT whose only sources at 6 min were this gate and the AI suggestion.
 *
 * Both answers now come from this coin's own trades in the last 60 s (BuyerFlow8666.read), and nothing else. The trackers
 * still record; they decide nothing. No fresh trade read: no early cut and no extension, so the lane's own clock stands.
 */
object OutcomeGates {
    /** The flat band: below it a stop owns the coin, above it a take does (V5.9.441). */
    private const val FLAT_LO = -1.0
    private const val FLAT_HI = 1.0
    /** Extend a winner's time cap by this factor while its own buyers are still in. */
    private const val WINNER_EXTENSION_MULT = 1.5
    /** A coin's own demand: at least this many distinct buyers in its last 60 s. */
    private const val DEMAND_BUYERS_9787 = 2
    private const val DEMAND_BUY_SHARE_9787 = 50.0

    /** Pure: the coin's own last 60 s show no buyer and money leaving. */
    internal fun deserted9787(v: BuyerFlow8666.View): Boolean = v.distinctBuyers60s == 0 && v.netSol60s < 0.0

    /** Pure: the coin's own last 60 s show buyers still coming in, buying more than selling. */
    internal fun demand9787(v: BuyerFlow8666.View): Boolean =
        v.netSol60s > 0.0 && v.distinctBuyers60s >= DEMAND_BUYERS_9787 && v.buySharePct > DEMAND_BUY_SHARE_9787

    /** Pure: the early cut for a flat position from its own view (null = no fresh trade read). */
    internal fun earlyCut9787(pnlPct: Double, v: BuyerFlow8666.View?): Boolean =
        pnlPct.isFinite() && pnlPct > FLAT_LO && pnlPct < FLAT_HI && v != null && deserted9787(v)

    /** Pure: the time-cap multiplier for a position from its own view. */
    internal fun extension9787(pnlPct: Double, v: BuyerFlow8666.View?): Double =
        if (pnlPct.isFinite() && pnlPct > 0.0 && v != null && demand9787(v)) WINNER_EXTENSION_MULT else 1.0

    /** Cut a flat position now when its own last 60 s show no buyer and money leaving. */
    fun earlyExitOnOwnTape(mint: String, pnlPct: Double, nowMs: Long = System.currentTimeMillis()): Boolean =
        earlyCut9787(pnlPct, try { BuyerFlow8666.read(mint, nowMs) } catch (_: Throwable) { null })

    /** A winner's time cap, x1.5 while its own buyers are still coming in, else x1. */
    fun timeExitExtensionMult(mint: String, pnlPct: Double, nowMs: Long = System.currentTimeMillis()): Double =
        extension9787(pnlPct, try { BuyerFlow8666.read(mint, nowMs) } catch (_: Throwable) { null })
}
