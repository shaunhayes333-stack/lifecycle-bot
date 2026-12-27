package com.lifecyclebot.engine.truth

/** Attribution only. A native read, a blank refusal and a pre-gate ADMIT do not certify an FDG allow. */
internal object RunnerProof9498 {
    fun missing(earlyAdmission: String, fdgVerdict: String, downstream: String): String? {
        if (downstream.isNotBlank() || fdgVerdict == "ALLOW") return null
        return when {
            fdgVerdict.isNotBlank() -> "NO_CONFIRMED_ALLOW"
            earlyAdmission.startsWith("ADMIT:") -> "ADMISSION_ONLY_FDG_MISSING"
            else -> "ADMISSION_AND_FDG_MISSING"
        }
    }

    /** A later binding can name a different lane than the first admission or FDG verdict.
     * This only detects contradictions. Agreement does not establish an attempt identity. */
    fun splitLanes(lane: String, bindingLane: String, admission: String, fdgLane: String): Boolean {
        if (lane.isBlank() || lane == "-") return false
        fun other(value: String) = value.isNotBlank() && value != "-" && !value.equals(lane, ignoreCase = true)
        return other(bindingLane) || other(admission.substringAfterLast('@', "")) || other(fdgLane)
    }

    /** Keys filed by LpStateRecord8725, ExpertSetups8692 and TradePlan7739. */
    fun researchCohort(lane: String): Boolean =
        lane.startsWith("LPSTATE8725_") || lane.startsWith("SETUP8692_") ||
            lane.startsWith("PLANWAIT_") || lane.startsWith("PLANADMIT_")

    fun comparison(lane: String, setupLane: String, windowLane: String, nativeMs: Long, windowMs: Long,
                   priceMs: Long, detectedMs: Long): String = when {
        detectedMs <= 0L -> "NO_DETECTION_CLOCK"
        nativeMs > detectedMs || windowMs > detectedMs -> "AFTER_DETECTION"
        nativeMs <= 0L || windowMs <= 0L -> "MISSING_OBSERVATION"
        nativeMs != windowMs -> "DIFFERENT_READS"
        lane.isBlank() || setupLane.isBlank() || windowLane.isBlank() -> "LANE_UNKNOWN"
        !lane.equals(setupLane, true) || !lane.equals(windowLane, true) -> "DIFFERENT_LANES"
        priceMs <= 0L -> "PRICE_CLOCK_MISSING"
        priceMs > windowMs -> "PRICE_AFTER_READ"
        !RunnerWindow9479.fresh(priceMs, windowMs) -> "STALE_PRICE"
        else -> "TIME_AND_LANE_ONLY"
    }
}
