package com.lifecyclebot.engine

/** Classifies a prequote cost estimate only; never validates a route or confers order authority. */
internal object PrequoteCostObservation9555 {
    enum class Action { NO_HIGH_ESTIMATE, LIVE_ADVISORY, KEEP_PAPER_REFUSAL }

    fun classify(sealedMode: String, expectedExtraSlipPct: Double): Action = when {
        !(expectedExtraSlipPct >= 18.0) -> Action.NO_HIGH_ESTIMATE
        sealedMode.equals("LIVE", ignoreCase = true) -> Action.LIVE_ADVISORY
        else -> Action.KEEP_PAPER_REFUSAL
    }
}
