package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.truth.EconomicScorecard9037.Row9037

/** Whole positions with chain finality and consistent SOL and return signs. This does not steer a trade. */
class Payoff9483 {
    var wins = 0; private set
    var losses = 0; private set
    var flats = 0; private set
    var unresolved = 0; private set
    var below25 = 0; private set
    var target = 0; private set
    var above200 = 0; private set
    private var winSum = 0.0
    private var lossSum = 0.0
    val meanWin get() = if (wins == 0) Double.NaN else winSum / wins
    val meanLoss get() = if (losses == 0) Double.NaN else lossSum / losses

    internal fun add(r: Row9037) {
        when {
            !r.sol.isFinite() || !r.pct.isFinite() -> unresolved++
            r.sol > 0.0 && r.pct > 0.0 -> {
                wins++
                winSum += r.pct
                when {
                    r.pct < 25.0 -> below25++
                    r.pct <= 200.0 -> target++
                    else -> above200++
                }
            }
            r.sol < 0.0 && r.pct < 0.0 -> { losses++; lossSum += r.pct }
            r.sol == 0.0 && r.pct == 0.0 -> flats++
            else -> unresolved++
        }
    }
    private fun pct(v: Double) = if (v.isFinite()) "%+.2f%%".format(java.util.Locale.US, v) else "NA"
    fun line() = "finalized9483{wins=$wins avgWin=${pct(meanWin)} losses=$losses avgLoss=${pct(meanLoss)} " +
        "flat=$flats unresolved=$unresolved winsBelow25=$below25 wins25to200Inclusive=$target winsAbove200=$above200}"
}
