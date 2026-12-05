package com.lifecyclebot.engine

import java.math.BigInteger

/** Balance of the position after this sale. A missing legacy partial balance stays unknown. */
internal object JournalQuantity9279 {
    fun remainder(side: String, consumed: BigInteger, rawLeft: BigInteger, decimals: Int,
                  supplied: Double, before: Double?, sold: Double): Double? {
        if (consumed.signum() > 0 && rawLeft.signum() > 0 && decimals in 0..18)
            return rawLeft.toBigDecimal().movePointLeft(decimals).toDouble()
        if (side.equals("SELL", true)) return 0.0
        if (!side.equals("PARTIAL_SELL", true)) return null
        if (before != null && before.isFinite() && sold.isFinite() && sold > 0 && sold <= before)
            return (before - sold).coerceAtLeast(0.0)
        return supplied.takeIf { it.isFinite() && it > 0 }
    }
}
