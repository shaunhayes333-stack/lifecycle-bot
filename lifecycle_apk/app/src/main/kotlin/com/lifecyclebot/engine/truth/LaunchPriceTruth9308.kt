package com.lifecyclebot.engine.truth

/** Price-derived launch facts. An absent observation is not a flat change or a price at the high. */
internal object LaunchPriceTruth9308 {
    fun peakRatio(current: Double?, peak: Double?): Double? {
        if (current == null || peak == null || !current.isFinite() || !peak.isFinite() ||
            current <= 0.0 || peak <= 0.0) return null
        return (current / peak).takeIf { it.isFinite() }?.coerceIn(0.0, 2.0)
    }

    fun finiteChange(value: Double): Double? = value.takeIf { it.isFinite() }

    fun acuteCascade(change5m: Double?): Boolean =
        change5m != null && change5m.isFinite() && change5m <= -18.0

    fun pumpedThenReversed(change1h: Double?, change5m: Double?): Boolean =
        change1h != null && change5m != null && change1h.isFinite() && change5m.isFinite() &&
            change1h >= 80.0 && change5m <= -8.0
}
