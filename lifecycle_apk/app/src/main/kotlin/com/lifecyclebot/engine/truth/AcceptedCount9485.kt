package com.lifecyclebot.engine.truth

import org.json.JSONObject

/** The pending record already owns its full mint and price clock. Match the
 * nested accepted mark to that record before recovering its path coverage. */
internal object AcceptedCount9485 {
    fun write(out: ObservationCheckpointWriter9325, unknown: Boolean, count: Int, lane: String, at: Long) {
        if (unknown || count < 0) return
        out.put("acceptedCount9485", count).put("acceptedLane9485", lane).put("acceptedAt9485", at)
    }

    fun read(state: JSONObject, mint: String, lane: String, at: Long, lastPxAt: Long, now: Long,
             accepted: LabelMark8386?): Int? {
        val n = state.opt("acceptedCount9485") as? Int ?: return null
        if (n < 0 || n == Int.MAX_VALUE || mint.isBlank() || lane.isBlank() || at !in 1L..now ||
            lane != state.optString("acceptedLane9485") || at != state.optLong("acceptedAt9485")) return null
        if (n == 0) return 0.takeIf { accepted == null && lastPxAt <= at }
        if (accepted == null || !state.has("accepted8395") || !accepted.known() || accepted.mint != mint ||
            accepted.observedAtMs != lastPxAt || lastPxAt !in at..now || accepted.readAtMs > now) return null
        return n
    }
}
