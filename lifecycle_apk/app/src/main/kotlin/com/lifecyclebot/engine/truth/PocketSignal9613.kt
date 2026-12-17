package com.lifecyclebot.engine.truth

/**
 * V5.0.9613 (R180) — one clean, per-coin pocket signal for the admission and the final decision gate.
 *
 * It is a pure read of the coin's own readings: which pocket the coin sits in, and whether its own timing guards (chart wait,
 * past-peak, fresh-top fade) let it be entered now. It adds no veto: a coin outside every pocket reads `pocket = null` and every
 * existing path is unchanged. The one pocket carried is the off-pump pocket (R179).
 */
object PocketSignal9613 {
    const val OFF_PUMP_POCKET = "OFF_PUMP_CAP10_30K_LIQ15_50K"
    const val TIMING_OK = "TIMING_OK"

    data class Signal9613(val pocket: String?, val timing: String, val ready: Boolean, val reasons: List<String>) {
        /** The line the final decision gate prints and counts before a buy. */
        fun fdgLine9613(): String = "pocket9613=${pocket ?: "NONE"} timing=$timing ready=$ready" +
            if (reasons.isEmpty()) "" else " why=${reasons.joinToString(",")}"
    }

    fun read9613(mint: String, capUsd: Double, liqUsd: Double, chartWait: String?, pastPeak: String?,
                 freshTopFading: String?, priceFresh: Boolean, factsRead: Boolean): Signal9613 {
        val pocket = if (CandidateAdmission8136.inPocket9612(mint, capUsd, liqUsd)) OFF_PUMP_POCKET else null
        if (pocket == null) return Signal9613(null, "NO_POCKET", false, emptyList())
        val why = ArrayList<String>()
        if (chartWait != null) why += "chart:$chartWait"
        if (pastPeak != null) why += "pastPeak:$pastPeak"
        if (freshTopFading != null) why += "fade:$freshTopFading"
        if (!priceFresh) why += "priceStale"
        if (!factsRead) why += "factsUnread"
        val timing = if (chartWait == null && pastPeak == null && freshTopFading == null) TIMING_OK else "TIMING_GUARD"
        return Signal9613(pocket, timing, why.isEmpty(), why)
    }
}
