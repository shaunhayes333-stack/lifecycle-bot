package com.lifecyclebot.engine.truth

/**
 * Percent units. The internal spot simulator clips the final net loss to principal.
 * A research follow mark is a separate gross-minus-cost observation. Neither is a wallet receipt.
 */
internal object ForwardLabelCost {
    fun simulated(grossPct: Double, costPct: Double): Double {
        if (!grossPct.isFinite() || grossPct < -100.0 || !costPct.isFinite() || costPct < 0.0) return Double.NaN
        return (grossPct - costPct).coerceAtLeast(-100.0)
    }

    fun follow(entryUsd: Double, usd: Double, cost: Double): Pair<Double, Double>? {
        if (!entryUsd.isFinite() || entryUsd <= 0.0 || !usd.isFinite() || usd <= 0.0 ||
            !cost.isFinite() || cost < 0.0) return null
        val gross = (usd / entryUsd - 1.0) * 100.0
        val net = gross - cost
        if (!gross.isFinite() || !net.isFinite()) return null
        return net to gross
    }

    // The export writes each number independently at six significant digits.
    fun consistent(gross: Double, cost: Double, net: Double): Boolean {
        val expected = simulated(gross, cost)
        if (!expected.isFinite() || !net.isFinite() || net < -100.0) return false
        val rounding = 5.1e-6 * (kotlin.math.abs(gross) + cost + kotlin.math.abs(net)) + 1e-7
        return kotlin.math.abs(expected - net) <= rounding
    }
}
