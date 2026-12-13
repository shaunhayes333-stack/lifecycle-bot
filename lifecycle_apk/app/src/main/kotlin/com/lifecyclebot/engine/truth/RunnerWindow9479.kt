package com.lifecyclebot.engine.truth

/** Scope for runner diagnostics only. The price-write clock is a local observation, never a fill. */
internal object RunnerWindow9479 {
    fun fresh(written: Long, at: Long): Boolean = written > 0L && at >= written &&
        at - written <= CandidateMarkFresh8094.FRESH_MS_8094

    fun same(lane: String, setupLane: String, windowLane: String, setup: String, qualified: String,
             evidenceLane: String, nativeAt: Long, windowAt: Long, written: Long, detected: Long): Boolean {
        if (lane.isBlank() || !lane.equals(setupLane, true) || !lane.equals(windowLane, true)) return false
        if (evidenceLane.isNotBlank() && !lane.equals(evidenceLane, true)) return false
        if (nativeAt != windowAt || detected < windowAt || !fresh(written, windowAt)) return false
        if (setup.isBlank() || setup.trim().uppercase() in setOf("-", "NONE", "UNKNOWN", "NO_TRIGGER", "NO_MATCH")) return false
        return qualified.split(',').any { it.trim().equals(lane, true) }
    }
}
