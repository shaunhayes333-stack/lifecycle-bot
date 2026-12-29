package com.lifecyclebot.engine

/** One local fold per window. Never turn an unproven terminal into a zero or a sale slice. */
internal class WholeGovernor9879 {
    private val positions = HashSet<String>()
    private val events = HashSet<String>()

    fun accept(side: String, pid: String, mint: String, settledPid: String, settledMint: String,
               mode: String, proof: String, event: String, settledAt: Long, start: Long,
               lane: String, net: Double): Pair<String, Double>? {
        if (!side.equals("SELL", true) || !mode.equals("live", true) || proof != "LIVE_FINALIZED" ||
            pid.isBlank() || pid != settledPid || mint.isBlank() || mint != settledMint ||
            event.isBlank() || settledAt <= 0L || settledAt < start || !net.isFinite() ||
            pid in positions || event in events) return null
        positions.add(pid)
        events.add(event)
        return lane.trim().uppercase().ifBlank { "UNKNOWN" } to net
    }
}
