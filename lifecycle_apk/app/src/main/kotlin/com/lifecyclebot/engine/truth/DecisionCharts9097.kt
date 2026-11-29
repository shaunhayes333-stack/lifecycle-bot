package com.lifecyclebot.engine.truth

import com.lifecyclebot.engine.LifecycleStrategy.ChartFrame8521
import com.lifecyclebot.engine.truth.MultiTimeframeCharts8521.Frame8521
import org.json.JSONObject

/** Reuse the chart read that was already available when this mint was evaluated. */
class DecisionCharts9097(
    private val mint: String,
    private val readAt: Long,
    private val publishedAt: Long,
    private val frames: Map<Frame8521, ChartFrame8521>,
) {
    fun atDecision(asset: String, at: Long): JSONObject? {
        if (asset != mint || at - readAt !in 0L..60_000L || publishedAt !in readAt..at) return null
        val observed = JSONObject()
        for (frame in entryFrames) {
            val bar = frames[frame]?.takeIf { current(it, frame, readAt) && current(it, frame, at) } ?: continue
            val row = JSONObject().put("closedAt", bar.observedThroughMs).put("bars", bar.bars)
                .put("lastClose", bar.lastClose).put("lows", org.json.JSONArray(bar.lastThreeLows))
            if (bar.pool.isNotEmpty()) row.put("pool", bar.pool)
            bar.pattern?.let { row.put("pattern", it.pattern.name).put("confidence", it.confidence) }
            observed.put(frame.label, row)
        }
        if (observed.length() == 0) return null
        return observed.put("readAt", readAt).put("publishedAt", publishedAt)
    }

    companion object {
        private val entryFrames = listOf(Frame8521.M1, Frame8521.M5, Frame8521.M15)

        private fun current(bar: ChartFrame8521, frame: Frame8521, at: Long): Boolean =
            bar.bars >= 3 && bar.lastThreeLows.size == 3 && at - bar.observedThroughMs in 0L until frame.intervalMs

        /** Each interval contributes only when its last three closed bars can be compared at the same venue. */
        internal fun alignedFrames(frames: Map<Frame8521, ChartFrame8521>, at: Long): Int? {
            val bars = entryFrames.map { frame -> frames[frame]?.takeIf { current(it, frame, at) } ?: return null }
            val pool = bars.first().pool
            if (pool.isBlank() || bars.any { it.pool != pool }) return null
            return bars.count { (it.lastThreeLows[0] < it.lastThreeLows[1]) && (it.lastThreeLows[1] < it.lastThreeLows[2]) }
        }
    }
}
