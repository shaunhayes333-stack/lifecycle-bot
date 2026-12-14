package com.lifecyclebot.engine.truth

/** Cost test and shadow projection. Neither can increase the live expected move. */
internal object SpentMoveDecision9527 {
    fun cutDecides9527(read: StrategyMove8153.Move8153, costPct: Double, margin: Double, positionKnown: Boolean): Boolean =
        positionKnown && SpentMove9526.cutDecides9526(read.basis, read.uncutGrossPct, read.expectedGrossPct,
            NetEdge8030.entryClears8030(read.uncutGrossPct, costPct, margin),
            NetEdge8030.entryClears8030(read.expectedGrossPct, costPct, margin))

    // Only for the historical comparison. A missing refusal record has no positive price information.
    fun shadowGross9529(read: StrategyMove8153.Move8153, proof: SpentMove9526.Proof9527): Double =
        if (proof.binds) read.expectedGrossPct else read.uncutGrossPct
}
