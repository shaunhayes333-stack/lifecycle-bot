package com.lifecyclebot.engine.truth

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** One exact canonical quantity slice, before the quote and the atomic reducer. No entry USD ratio is cash authority. */
internal object PaperPartialQuoteLot9863 {
    data class Slice(val raw: BigInteger, val qty: Double, val basisSol: Double)

    fun slice(preRaw: BigInteger, scale: Int, preCost: Double, fraction: Double): Slice? {
        if (preRaw.signum() <= 0 || scale !in 0..18 || !preCost.isFinite() || preCost <= 0.0 ||
            !fraction.isFinite() || fraction <= 0.0 || fraction > 1.0) return null
        val raw = preRaw.toBigDecimal().multiply(BigDecimal.valueOf(fraction))
            .setScale(0, RoundingMode.HALF_UP).toBigInteger().coerceIn(BigInteger.ONE, preRaw)
        val basis = (preCost * raw.toBigDecimal().divide(preRaw.toBigDecimal(), 18, RoundingMode.HALF_UP).toDouble())
            .coerceIn(0.0, preCost)
        val qty = raw.toBigDecimal().movePointLeft(scale).toDouble()
        return if (qty.isFinite() && qty > 0.0 && basis.isFinite() && basis > 0.0) Slice(raw, qty, basis) else null
    }

    /** Exactly the conversion independently reconstructed by the reducer. */
    fun modelProceeds(slice: Slice, priceUsd: Double, solUsd: Double): Double? {
        if (!priceUsd.isFinite() || priceUsd <= 0.0 || !solUsd.isFinite() || solUsd < 50.0) return null
        val gross = EconomicUnitInvariant7061.usdToSol(EconomicUnitInvariant7061.proceedsUsd(slice.qty, priceUsd), solUsd)
        return gross.takeIf { it.isFinite() && it > 0.0 }
    }
}
