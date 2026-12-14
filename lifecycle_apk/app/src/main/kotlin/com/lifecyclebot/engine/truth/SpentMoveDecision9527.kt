package com.lifecyclebot.engine.truth

/**
 * The production final move selection, independent of Android and proof-store reads. A restored lane mandate is an
 * ungraded prior, not a measured positive edge. The caller still applies admission, safety, sizing and execution checks.
 * Keeping this transformation executable lets tests cover the live ungraded branch as well as the no-app branch.
 */
internal object SpentMoveDecision9527 {
    fun cutDecides9527(read: StrategyMove8153.Move8153, costPct: Double, margin: Double, positionKnown: Boolean): Boolean =
        positionKnown && SpentMove9526.cutDecides9526(read.basis, read.uncutGrossPct, read.expectedGrossPct,
            NetEdge8030.entryClears8030(read.uncutGrossPct, costPct, margin),
            NetEdge8030.entryClears8030(read.expectedGrossPct, costPct, margin))

    fun select9527(read: StrategyMove8153.Move8153, costPct: Double, margin: Double, positionKnown: Boolean,
                   proof: SpentMove9526.Proof9527): StrategyMove8153.Move8153 {
        if (!cutDecides9527(read, costPct, margin, positionKnown) || proof.binds) return read
        return read.copy(expectedGrossPct = read.uncutGrossPct, basis = SpentMove9526.ADVISORY_BASIS_9526)
    }
}
