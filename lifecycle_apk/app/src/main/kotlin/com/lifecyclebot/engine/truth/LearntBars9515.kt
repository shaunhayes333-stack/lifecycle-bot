package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9515 — two bars the owner says are meant to move, not sit fixed (14 Dec Brisbane: "the score is meant to be fluid
 * and learnt not locked"; "yes" to the exit-safety check scaling with the stake; "any locked rules that no longer make
 * sense modify").
 *
 * 1. §THE_CURVE_EXIT_BAR_FOLLOWS_THE_STAKE (R15, 8319). An active pump.fun curve counted as exit-safe from a fixed 0.5 real
 *    SOL whatever the stake. A position is sold back into the curve's real SOL, so what the exit needs is the stake times
 *    the move it sells at. The bar is [STAKE_MULT_9515] (the report's own runner line, 4x) times the stake the wallet last
 *    reserved for a live buy (WalletSpend9514), never below the fixed-cost wall (CostMeter8151 round trip / 5 %); before
 *    any live stake this session, the 0.5 SOL bar as before. A larger stake raises the bar above 0.5; a 0.02-0.05 SOL stake lowers it. The
 *    trading-now answer of R15 (OnChainDepth8038.amountAnswered9260), graduated and stale curves and every other safety
 *    check are unchanged.
 *
 * 2. §THE_SCORE_BAR_IS_THE_LEARNT_ONE (Moonshot). MoonshotTraderAI's bar is NativeScoreFloor8528 (learnt per score band
 *    from each closed trade's realised return) plus two nudges read from the lane's whole recent win rate (personality,
 *    MoonshotAdaptiveGate). On the 14 Dec reports those nudges lifted a learnt 32 to 38 and refused 6LfDEx (+5,644 %) at
 *    36 and 2uiRvp (+5,517 %) at 35. The learnt floor now binds; the win-rate nudges may lower it, never raise it.
 */
object LearntBars9515 {
    private const val STAKE_MULT_9515 = 4.0
    private const val WALL_SHARE_9515 = 0.05
    private val curveLowered = AtomicLong()
    private val curveRaised = AtomicLong()
    private val scoreLetThrough = AtomicLong()

    /** Pure: the real SOL a curve needs to be exit-safe for a [stakeSol] position (never under 4x [wallSol]); 0.5 when unread. */
    fun curveBar9515(stakeSol: Double, wallSol: Double): Double {
        val wall = if (wallSol.isFinite() && wallSol > 0.0) wallSol else 0.0
        if (!stakeSol.isFinite() || stakeSol <= 0.0) return OLD_CURVE_BAR_9515   // no live stake placed yet: the bar as before
        return STAKE_MULT_9515 * maxOf(stakeSol, wall)
    }

    /** The bar now: the last live stake the wallet reserved and the fixed-cost wall. */
    fun curveBarNow9515(): Double {
        val fixed = try { com.lifecyclebot.engine.CostMeter8151.roundTripFixedSol8151() } catch (_: Throwable) { Double.NaN }
        val wall = if (fixed.isFinite() && fixed > 0.0) fixed / WALL_SHARE_9515 else Double.NaN
        val stake = try { com.lifecyclebot.engine.WalletSpend9514.lastStake9515() } catch (_: Throwable) { Double.NaN }
        return curveBar9515(stake, wall)
    }

    /** The exit-safe amount test with the stake bar; counts a curve the old 0.5 bar would have judged differently. */
    fun curveOk9515(real: Double?, answered: Boolean): Boolean {
        val bar = curveBarNow9515()
        val ok = com.lifecyclebot.engine.truth.OnChainDepth8038.curveAmountOk9010(real, bar, answered)
        if (!answered && real != null && real.isFinite()) {
            val old = real >= OLD_CURVE_BAR_9515
            if (ok && !old) curveLowered.incrementAndGet() else if (!ok && old) curveRaised.incrementAndGet()
        }
        return ok
    }

    /** Pure: the Moonshot bar from the learnt floor and the win-rate nudges, which may lower it and never raise it. */
    fun scoreBar9515(learnt: Int, winRateNudge: Int): Int = (learnt + minOf(0, winRateNudge)).coerceAtLeast(0)

    /**
     * Pure (V5.0.9727, R194): the part of a score change read from OTHER coins' results (name theme, similar-setup graph) that
     * may touch this coin's score. A losing group takes nothing off it; a paying one may still add.
     */
    fun groupNudge9727(delta: Int): Int = maxOf(0, delta)

    /** MoonshotTraderAI: a score the old nudged bar refused and the learnt bar admits. */
    fun noteScore9515(score: Int, learntBar: Int, nudgedBar: Int) {
        if (score in learntBar until nudgedBar) scoreLetThrough.incrementAndGet()
    }

    const val OLD_CURVE_BAR_9515 = 0.5

    fun line9515(): String = "learntBars9515{curveBarSol=${"%.4f".format(java.util.Locale.US, curveBarNow9515())} " +
        "curvesBelowOldBarPassed=${curveLowered.get()} curvesAboveOldBarRefused=${curveRaised.get()} " +
        "moonshotScoresLetThroughByLearntBar=${scoreLetThrough.get()}}"
}
