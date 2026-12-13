package com.lifecyclebot.engine.truth

import java.math.BigInteger

/** A journal projection of the settled leg. No requested percent or mutable token state. */
internal object LiveSliceJournal9491 {
    data class Row(val positionId: String, val side: String, val label: String, val proof: String,
                   val remainingUi: Double, val legPct: Double)

    fun from(mint: String, id: String, decimals: Int, sold: BigInteger, left: BigInteger,
             receipt: CanonicalPartialReceipt8527?): Row {
        val matching = receipt?.takeIf {
            it.positionId.isNotBlank() && (id.isBlank() || id == it.positionId) &&
                it.mode.equals("live", true) && mint.isNotBlank() && it.mint == mint &&
                it.quantityScale == decimals && it.consumedRaw == sold && it.remainingRaw == left
        }
        return project(id.ifBlank { matching?.positionId.orEmpty() }, decimals, sold, left, matching?.originalRaw)
    }

    internal fun project(id: String, decimals: Int, sold: BigInteger, left: BigInteger, original: BigInteger?): Row {
        val pre = sold + left
        val valid = sold.signum() > 0 && left.signum() >= 0 && decimals in 0..255
        val matched = valid && id.isNotBlank() && original != null && original >= pre
        val terminal = valid && left.signum() == 0
        val label = when {
            terminal -> "FULL_EXIT_100PCT"
            !matched || original == null -> "PARTIAL_SELL"
            else -> {
                // Cumulative integer percent of the ORIGINAL lot. A tiny remainder stays visible.
                val pct = (original - left) * BigInteger.valueOf(100L) / original
                "partial_${pct}pct"
            }
        }
        val leg = when {
            !valid -> Double.NaN
            terminal -> 100.0
            else -> ((sold * BigInteger.valueOf(10000L)) / pre).toDouble() / 100.0
        }
        return Row(id, if (terminal) "SELL" else "PARTIAL_SELL", label,
            if (matched) "LIVE_FINALIZED" else "LIVE_SIG_CONFIRMED",
            if (valid) left.toBigDecimal().movePointLeft(decimals).toDouble() else Double.NaN, leg)
    }

    // The finalizer already subtracts the terminal fee on both live slice paths.
    // Other journal producers continue to supply pre-fee values.
    fun journalNet(input: Double, fee: Double, alreadyNet: Boolean): Double =
        if (alreadyNet) input else input - fee
}
