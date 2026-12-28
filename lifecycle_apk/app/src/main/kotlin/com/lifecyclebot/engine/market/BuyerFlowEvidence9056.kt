package com.lifecyclebot.engine.market

/** Research-only coverage of delivered swaps, not proof of complete market coverage. */
object BuyerFlowEvidence9056 {
    data class Snapshot(val cutoffMs: Long, val lastEventMs: Long, val receiptMs: Long,
                        val n60: Int, val buy60: Int, val id60: Int, val buy15: Int, val id15: Int,
                        val signed60: Int, val spanMs: Long, val buy5: Int,
                        val net5: Double, val net15: Double, val netPrev15: Double,
                        val undated60: Int = 0, val undatedBuy60: Int = 0, val publicationClock9058: Boolean = false) {
        fun validFor(decision: Long, asOf: Long): Boolean = decision > 0L && cutoffMs == decision &&
            lastEventMs == asOf && asOf > 0L && asOf <= receiptMs && receiptMs <= decision &&
            decision-asOf in 0L..20_000L && n60 in 1..256 && buy60 in 0..n60 && id60 in 0..buy60 &&
            buy15 in 0..buy60 && id15 in 0..buy15 && id15 <= id60 && id60-id15 <= buy60-buy15 &&
            signed60 in 0..n60 && spanMs in (decision-asOf)..60_000L && buy5 in 0..buy15 &&
            net5.isFinite() && net15.isFinite() && netPrev15.isFinite() &&
            undated60 in 0..(256-n60) && undatedBuy60 in 0..undated60
        // This is identity coverage among delivered buys, not completeness of the exchange feed.
        val identities60: Boolean get() = id60 == buy60 && undatedBuy60 == 0
        val identities15: Boolean get() = id15 == buy15 && undatedBuy60 == 0
        val coverage60: Double get() = if (buy60+undatedBuy60 > 0) id60.toDouble()/(buy60+undatedBuy60) else Double.NaN
        val coverage15: Double get() = if (undatedBuy60==0 && buy15>0) id15.toDouble()/buy15 else Double.NaN
    }

    // V5.0.9822 — the Builder that summed these rows is gone: BuyerFlow8666.readForLearning9056 takes them from the native read
    // (flow.rs evidence), in the same pass as the view and in the same order of operations.
}
