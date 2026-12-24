package com.lifecyclebot.engine

/** V5.0.9727 — whether a coin's own trade tape is its whole history, read from held fields only. */
internal object OwnTape9727 {
    private const val WITHIN_MS = 120_000L
    private const val PRICE_AGE_MS = 15_000L

    /** Pure: created in front of us at most two minutes ago, on its own curve, with a chain price at most 15 s old. */
    fun complete(bornAtMs: Long?, chainFed: Boolean, graduated: Boolean, priceUsd: Double, priceAtMs: Long, nowMs: Long): Boolean =
        bornAtMs != null && bornAtMs > 0L && nowMs - bornAtMs in 0L..WITHIN_MS && chainFed && !graduated &&
            priceUsd.isFinite() && priceUsd > 0.0 && priceAtMs > 0L && nowMs - priceAtMs in 0L..PRICE_AGE_MS

    fun fromBirth(ts: com.lifecyclebot.data.TokenState?, nowMs: Long): Boolean = try {
        ts != null && !ts.position.isOpen && com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) &&
            complete(FreshLaunchIntake8303.createBirthMs8303(ts.mint), ChainFedMarks8418.chainFed8418(ts.mint, nowMs),
                com.lifecyclebot.network.PumpCurveKeys7269.isGraduated7392(ts.mint), ts.lastPrice, ts.lastPriceUpdate, nowMs)
    } catch (_: Throwable) { false }
}
