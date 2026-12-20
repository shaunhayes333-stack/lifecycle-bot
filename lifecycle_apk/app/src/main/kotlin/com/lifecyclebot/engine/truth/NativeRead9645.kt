package com.lifecyclebot.engine.truth

/** Price and depth at native evaluation. A later route or a refreshed price cannot repair this observation. */
data class NativeRead9645(
    val mint: String, val at: Long, val mode: String, val version: Long,
    val price: Double, val written: Long, val liquidity: Double, val cap: Double,
    val curve: Boolean, val pool: Boolean, val reserveAt: Long?,
    val earlyUntil: Long = 0L, val generation: Long = 0L,
) {
    fun matches(asset: String, time: Long) = asset == mint && time == at && at > 0L
    fun sameWindow(mark: Double, stamp: Long, depth: Double, currentCurve: Boolean, currentPool: Boolean): Boolean =
        price.isFinite() && price > 0 && written in 1L..at && mark == price && written == stamp &&
            liquidity == depth && currentCurve == curve && currentPool == pool

    fun reserveAgeMs(): Long? = reserveAt?.takeIf { it in 1L..at }?.let { at - it }

    companion object {
        /** Explain a failed ensemble only. The live policy separately evaluates fallback, chart and safety. */
        fun ensembleReason(qualified: Int, top: Double, next: Double): String = when {
            qualified == 0 -> "NO_VOTERS"
            qualified == 1 -> "ONE_VOTER"
            !top.isFinite() || !next.isFinite() -> "UNOBSERVED"
            top >= 75.0 -> "SPECIALIST_PRIORITY"
            top >= 65.0 && top - next > 10.0 -> "RANK_GAP"
            else -> "ENSEMBLE_ELIGIBLE"
        }

        fun firedAt(setup: String?, signal: Long, time: Long): String =
            setup?.takeIf { signal == time && time > 0L && it.isNotBlank() }.orEmpty()
    }
}
