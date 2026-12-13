package com.lifecyclebot.engine.truth

import org.json.JSONObject

/** Observed order of the frozen 9043 *signals*. Never an execution, quote or replacement net. */
internal class OrderedEdge9472(private val start: Long, private val end: Long, private val entry: Double) {
    private var last = 0L
    private var previous = 0.0
    private var high = 1.0
    private var highAt = 0L
    private var highFrom = 0L
    private var breachFrom = 0L
    private var trigger = 0L
    private var triggerPx = 0.0
    private var line = 0.0
    private var delayed = 0L
    private var delayedPx = 0.0
    private var incomplete = false
    var signal = "NONE"
        private set

    @Synchronized fun observe(at: Long, px: Double, recipe: ForwardLabelRecipe9043, comparable: Boolean) {
        if (at <= start || at > end || at == last || delayed != 0L) return
        if (at < last || !comparable || !px.isFinite() || px <= 0 || !(px / entry).isFinite()) {
            incomplete = true
            return
        }
        if (trigger != 0L) {
            if (at - trigger >= recipe.sellLatencyMs) { delayed = at; delayedPx = px }
            return
        }
        val ratio = px / entry
        val pair = last > start && at - last in 1L..30_000L
        if (pair && minOf(previous, ratio) > high) {
            high = minOf(previous, ratio)
            highFrom = last
            highAt = at
        }
        val stop = 1.0 - recipe.edgeStopPct / 100.0
        val floor = if (high >= 1.1) recipe.orderedLine9472(high) else 0.0
        // Same mark crossing both thresholds does not prove trail priority.
        if (ratio <= stop) {
            signal = "STOP"
            line = stop
        } else if (pair && previous <= floor && ratio <= floor) {
            signal = "TRAIL"
            breachFrom = last
            line = floor
        }
        if (signal != "NONE") { trigger = at; triggerPx = px }
        previous = ratio
        last = at
    }

    @Synchronized fun state(): JSONObject = JSONObject().put("v", 9472).put("start", start).put("end", end)
        .put("entry", entry).put("last", last).put("priorRatio", previous).put("high", high)
        .put("highAt", highAt).put("highFrom", highFrom).put("breachFrom", breachFrom)
        .put("signal", signal).put("trigger", trigger).put("triggerPx", triggerPx).put("line", line)
        .put("delayedMark", delayed).put("delayedPx", delayedPx).put("incomplete", incomplete)

    companion object {
        /** No prefix reconstruction from an old whole-window high and low. */
        fun restore(row: JSONObject?, start: Long, end: Long, entry: Double): OrderedEdge9472? {
            if (row == null) return null
            return try {
                require(row.getInt("v") == 9472 && row.getLong("start") == start &&
                    row.getLong("end") == end && row.getDouble("entry") == entry)
                OrderedEdge9472(start, end, entry).apply {
                    last = row.getLong("last")
                    previous = row.getDouble("priorRatio")
                    high = row.getDouble("high")
                    highAt = row.getLong("highAt")
                    highFrom = row.getLong("highFrom")
                    breachFrom = row.getLong("breachFrom")
                    signal = row.getString("signal")
                    trigger = row.getLong("trigger")
                    triggerPx = row.getDouble("triggerPx")
                    line = row.getDouble("line")
                    delayed = row.getLong("delayedMark")
                    delayedPx = row.getDouble("delayedPx")
                    incomplete = row.getBoolean("incomplete")
                    require(signal in setOf("STOP", "TRAIL", "NONE") && high >= 1.0 && high.isFinite())
                    require(last in (start + 1)..end && previous.isFinite() && previous > 0)
                    require(if (signal == "NONE") trigger == 0L && delayed == 0L else
                        trigger == last && triggerPx > 0 && line > 0 && (delayed == 0L || delayed in (trigger + 1)..end && delayedPx > 0))
                    if (high >= 1.1) require(highFrom > start && highAt - highFrom in 1L..30_000L && highAt <= last)
                    if (signal == "TRAIL") require(high >= 1.1 && breachFrom >= highAt && trigger - breachFrom in 1L..30_000L)
                }
            } catch (_: Exception) { null }
        }

        // Admit the old stopped-first control. A conflict never becomes an estimated profit.
        fun conflict(path: JSONObject?, stopSeen: Boolean, highSeen: Boolean): Boolean {
            val signal = path?.optString("signal")
            return signal == "TRAIL" || (stopSeen && highSeen &&
                (signal != "STOP" || path.optBoolean("incomplete", true)))
        }
    }
}
